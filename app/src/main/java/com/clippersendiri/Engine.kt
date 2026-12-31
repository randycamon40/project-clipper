package com.clippersendiri

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

data class Video(val url: String, val title: String, val duration: Int)

object Engine {
    @Volatile private var ffmpeg: Process? = null
    @Volatile var cancelled = false

    fun cancel() { cancelled = true; ffmpeg?.destroy(); YoutubeDL.getInstance().destroyProcessById("job") }

    fun info(url: String): Video {
        val r = YoutubeDLRequest(url).apply { addOption("--dump-json"); addOption("--no-playlist") }
        val j = JSONObject(YoutubeDL.getInstance().execute(r).out)
        return Video(url, j.optString("title"), j.optDouble("duration", 0.0).toInt())
    }

    private fun download(dir: File, v: Video, m: Moment, progress: (String) -> Unit): File {
        val out = File(dir, "clip.mp4")
        if (out.exists()) return out
        val r = YoutubeDLRequest(v.url).apply {
            addOption("--no-playlist")
            addOption("--download-sections", "*${m.start}-${m.end}")
            addOption("--force-keyframes-at-cuts")
            addOption("-f", "bv*[height<=1080][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=1080]+ba/b[height<=1080]")
            addOption("--merge-output-format", "mp4")
            addOption("-o", out.absolutePath)
        }
        YoutubeDL.getInstance().execute(r, "job") { p, _, _ -> progress("Downloading ${p.toInt().coerceAtLeast(0)}%") }
        return out
    }

    // Existing YouTube subtitles, shifted so the clip starts at zero
    private fun subtitles(dir: File, v: Video, m: Moment): File? {
        val r = YoutubeDLRequest(v.url).apply {
            listOf("--skip-download", "--write-subs", "--write-auto-subs", "--no-playlist").forEach { addOption(it) }
            addOption("--sub-langs", "id,en")
            addOption("--convert-subs", "srt")
            addOption("-o", File(dir, "subs").absolutePath)
        }
        runCatching { YoutubeDL.getInstance().execute(r, "job") }
        val src = listOf("id", "en").map { File(dir, "subs.$it.srt") }.firstOrNull { it.exists() } ?: return null
        fun ms(t: String) = t.trim().split(":", ",").map { it.toLong() }.let { ((it[0] * 3600 + it[1] * 60 + it[2]) * 1000) + it[3] }
        fun stamp(x: Long) = "%02d:%02d:%02d,%03d".format(x / 3600000, x / 60000 % 60, x / 1000 % 60, x % 1000)
        val cues = src.readText().replace("\r", "").split("\n\n").mapNotNull { block ->
            val lines = block.trim().lines()
            val i = lines.indexOfFirst { "-->" in it }
            if (i < 0) return@mapNotNull null
            val text = lines.drop(i + 1).lastOrNull { it.isNotBlank() } ?: return@mapNotNull null
            val (a, b) = lines[i].split("-->")
            Triple(ms(a), ms(b), text)
        }
        val from = m.start * 1000L
        val to = m.end * 1000L
        val body = cues.mapIndexedNotNull { i, c ->
            val a = maxOf(c.first, from)
            val b = minOf(c.second, cues.getOrNull(i + 1)?.first ?: c.second, to)
            if (b <= a) null else "${stamp(a - from)} --> ${stamp(b - from)}\n${c.third}"
        }.mapIndexed { i, s -> "${i + 1}\n$s\n" }.joinToString("\n")
        if (body.isEmpty()) return null
        return File(dir, "burn.srt").apply { writeText(body) }
    }

    fun make(ctx: Context, v: Video, m: Moment, split: Boolean, camX: Float, camY: Float, progress: (String) -> Unit): Pair<Uri, Boolean> {
        val dir = File(ctx.cacheDir, "${v.url.hashCode()}_${m.start}_${m.end}").apply { mkdirs() }
        val input = download(dir, v, m, progress)
        check(!cancelled) { "Cancelled" }
        progress("Getting subtitles")
        val srt = subtitles(dir, v, m)
        check(!cancelled) { "Cancelled" }
        val hook = File(dir, "hook.txt").apply { writeText(m.hook.chunked(28).joinToString("\n")) }
        val base = if (split)
            "[0:v]split[a][b];[a]crop=iw*0.3:ih*0.3:(iw-ow)*$camX:(ih-oh)*$camY,scale=1080:864:force_original_aspect_ratio=increase,crop=1080:864[t];" +
            "[b]scale=1080:1056:force_original_aspect_ratio=increase,crop=1080:1056[g];[t][g]vstack"
        else "[0:v]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920"
        var filter = "$base,setsar=1,drawtext=fontfile=/system/fonts/Roboto-Regular.ttf:textfile=${hook.absolutePath}:expansion=none:" +
            "fontsize=58:fontcolor=white:box=1:boxcolor=black@0.6:boxborderw=18:x=(w-tw)/2:y=130:enable='lt(t,4)'"
        if (srt != null) filter += ",subtitles=${srt.absolutePath}:fontsdir=/system/fonts:force_style='FontName=Roboto,FontSize=14,Outline=2,MarginV=50'"
        val out = File(dir, "out.mp4")
        val lib = ctx.applicationInfo.nativeLibraryDir
        val pk = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val pb = ProcessBuilder("$lib/libffmpeg.so", "-y", "-i", input.absolutePath,
            "-filter_complex", "$filter[v]", "-map", "[v]", "-map", "0:a:0",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p",
            "-af", "loudnorm", "-c:a", "aac", "-b:a", "160k", "-ar", "48000",
            "-movflags", "+faststart", out.absolutePath).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = "$pk/ffmpeg/usr/lib:$pk/python/usr/lib:$lib"
        val p = pb.start().also { ffmpeg = it }
        var last = ""
        p.inputStream.bufferedReader().forEachLine { line ->
            last = line
            Regex("time=(\\d+:\\d+:\\d+)").find(line)?.let {
                progress("Rendering ${secs(it.groupValues[1]) * 100 / (m.end - m.start)}%")
            }
        }
        val code = p.waitFor()
        check(!cancelled) { "Cancelled" }
        check(code == 0 && out.length() > 0) { "Render failed: $last" }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${m.start}_${m.hook.replace(Regex("[^A-Za-z0-9 ]"), "").take(40)}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ClipperSendiri")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { o -> out.inputStream().use { it.copyTo(o) } }
        out.delete()
        return uri to (srt != null)
    }
}
