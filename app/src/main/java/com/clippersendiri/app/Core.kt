package com.clippersendiri.app
import android.content.*
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import android.app.*
import android.content.pm.ServiceInfo
import androidx.work.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File

data class Panel(val z: Float = 1f, val x: Float = .5f, val y: Float = .5f, val flip: Boolean = false)
data class Clip(val s: Int, val e: Int, val hook: String, val score: Int, val on: Boolean = true)
data class Project(val url: String = "", val title: String = "", val thumb: String = "", val dur: Int = 0, val local: Boolean = false,
  val clips: List<Clip> = emptyList(), val ratio: Float = .45f, val top: Panel = Panel(3f, 1f, 1f), val bot: Panel = Panel(),
  val cam: Boolean = false, val q: Int = 1080, val subs: Boolean = true, val style: Int = 0, val full: Boolean = false) { val whole get() = local || full }

data class Found(val url: String, val title: String, val info: String, val thumb: String)

fun Panel.json() = JSONArray(listOf(z, x, y, flip))
fun panel(a: JSONArray) = Panel(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getBoolean(3))
fun Project.json() = JSONObject().put("url", url).put("title", title).put("thumb", thumb).put("dur", dur).put("local", local)
  .put("ratio", ratio).put("top", top.json()).put("bot", bot.json()).put("cam", cam).put("q", q).put("subs", subs).put("style", style).put("full", full)
  .put("clips", JSONArray(clips.map { JSONArray(listOf(it.s, it.e, it.hook, it.score, it.on)) })).toString()
fun project(t: String): Project = JSONObject(t).run {
  val c = getJSONArray("clips")
  Project(getString("url"), getString("title"), getString("thumb"), getInt("dur"), getBoolean("local"),
    List(c.length()) { c.getJSONArray(it).run { Clip(getInt(0), getInt(1), getString(2), getInt(3), getBoolean(4)) } },
    getDouble("ratio").toFloat(), panel(getJSONArray("top")), panel(getJSONArray("bot")), getBoolean("cam"), getInt("q"), getBoolean("subs"), optInt("style", 0), optBoolean("full"))
}

fun secs(t: String) = t.replace(" ", "").trim(':').split(":").fold(0) { a, b -> a * 60 + (b.toIntOrNull() ?: 0) }
fun friendly(m: String) = when {
  m.contains("403") || m.contains("ffmpeg exited") -> "YouTube blocked the section download (403)."
  m.contains("sign in", true) -> "YouTube refused this video. Tap Update yt-dlp, try mobile data or another video."
  m.contains("private", true) -> "This video is private."
  m.contains("resolve host", true) || m.contains("urlopen", true) -> "No internet connection."
  else -> (m.lines().lastOrNull { it.startsWith("ERROR") } ?: m).takeLast(200) }
fun hms(s: Int) = "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)

fun parse(text: String, dur: Int): List<Clip> {
  fun find(k: String, v: String, c: String) = Regex("$k[\"'\\s]*:\\s*[\"'“]?$v", RegexOption.IGNORE_CASE).find(c)?.groupValues?.get(1)
  val time = "([0-9][0-9: ]*)"
  var found = text.split("{").mapNotNull { c ->
    val s = find("start\\s*_?\\s*time", time, c); val e = find("end\\s*_?\\s*time", time, c)
    if (s == null || e == null) null else Clip(secs(s), secs(e), find("hook\\s*_?\\s*text", "([^\"”\\n}]*)", c) ?: "", find("score", "(\\d+)", c)?.toIntOrNull() ?: 0)
  }
  if (found.isEmpty()) found = Regex("(\\d+(?::\\d+)+)\\s*[-–]\\s*(\\d+(?::\\d+)+)").findAll(text)
    .map { Clip(secs(it.groupValues[1]), secs(it.groupValues[2]), "", 0) }.toList()
  val out = mutableListOf<Clip>()
  found.filter { it.s < it.e && (dur <= 0 || it.e <= dur) }.sortedByDescending { it.score }.forEach { c ->
    if (out.none { minOf(it.e, c.e) - maxOf(it.s, c.s) > (c.e - c.s) / 2 }) out += c
  }
  return out
}

/** left, top, width, height */
fun crop(w: Int, h: Int, aspect: Float, p: Panel): IntArray {
  var cw = minOf(w.toFloat(), h * aspect) / p.z
  var ch = cw / aspect
  val a = (cw.toInt() / 2 * 2).coerceAtLeast(2); val b = (ch.toInt() / 2 * 2).coerceAtLeast(2)
  return intArrayOf(((w - a) * p.x).toInt(), ((h - b) * p.y).toInt(), a, b)
}

object Engine {
  private var ready = false
  @Synchronized fun init(c: Context) { if (!ready) { YoutubeDL.getInstance().init(c); FFmpeg.getInstance().init(c); ready = true } }
  fun update(c: Context): String { init(c); YoutubeDL.getInstance().updateYoutubeDL(c, YoutubeDL.UpdateChannel.NIGHTLY); return YoutubeDL.getInstance().version(c) ?: "" }
  fun info(c: Context, url: String): Project = try { fetch(c, url) } catch (e: Exception) { runCatching { update(c) }; fetch(c, url) }
  private fun fetch(c: Context, url: String): Project { init(c); val i = YoutubeDL.getInstance().getInfo(YoutubeDLRequest(url))
    return Project(url, i.title ?: "Video", i.thumbnail ?: "", i.duration) }
  fun search(c: Context, q: String): List<Found> { init(c)
    val out = YoutubeDL.getInstance().execute(YoutubeDLRequest("ytsearch8:$q").addOption("--flat-playlist").addOption("--dump-json")).out
    return out.lines().filter { it.startsWith("{") }.map { val j = JSONObject(it); val id = j.getString("id")
      Found("https://youtu.be/$id", j.optString("title"), "${j.optString("channel")} · ${hms(j.optDouble("duration", 0.0).toInt())} · ${j.optLong("view_count")} views", "https://i.ytimg.com/vi/$id/mqdefault.jpg") }
  }
  fun section(c: Context, p: Project, k: Clip, say: (String) -> Unit): File {
    if (p.local) return File(p.url)
    init(c)
    val f = File(c.cacheDir, if (p.full) "full${p.url.hashCode()}_${p.q}.mp4" else "v${p.url.hashCode()}_${k.s}_${k.e}_${p.q}.mp4")
    if (f.length() > 0) return f
    fun get(client: String?) {
      val r = YoutubeDLRequest(p.url).addOption("-f", "bv*[height<=${p.q}][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=${p.q}]+ba/b[height<=${p.q}]/b")
        .addOption("--merge-output-format", "mp4").addOption("-o", f.absolutePath)
      if (!p.full) r.addOption("--download-sections", "*${k.s}-${k.e}").addOption("--force-keyframes-at-cuts")
      if (client != null) r.addOption("--extractor-args", "youtube:player_client=$client")
      YoutubeDL.getInstance().execute(r, "dl") { pc, _, _ -> say("Downloading ${pc.toInt().coerceAtLeast(0)}%") }
      check(f.length() > 0) { "Download failed." }
    }
    var error: Exception? = null
    val prefs = c.getSharedPreferences("ytdlp", 0)
    var stale = ""
    if (System.currentTimeMillis() - prefs.getLong("updated", 0) > 86_400_000) {
      say("Updating yt-dlp…")
      runCatching { update(c) }.onSuccess { prefs.edit().putLong("updated", System.currentTimeMillis()).apply() }
        .onFailure { stale = " yt-dlp update failed, check your connection." }
    }
    // Each client returns different stream URLs; the last try uses a fresh nightly yt-dlp.
    for ((n, client) in listOf(null, "web_safari", "android_vr").withIndex()) {
      try {
        say("Downloading (try ${n + 1}/3)"); get(client); return f
      } catch (e: YoutubeDL.CanceledException) { throw e }
      catch (e: Exception) { error = e; f.delete() }
    }
    throw Exception(friendly(error?.message ?: "Download failed") + " (yt-dlp ${YoutubeDL.getInstance().version(c)})" + stale)
  }
  /** YouTube captions (json3) as triples of start, end, text in seconds */
  fun captions(c: Context, p: Project): List<Triple<Double, Double, String>> = runCatching {
    val d = File(c.cacheDir, "s${p.url.hashCode()}").apply { mkdirs() }
    if (d.listFiles().isNullOrEmpty()) YoutubeDL.getInstance().execute(YoutubeDLRequest(p.url).addOption("--skip-download")
      .addOption("--write-subs").addOption("--write-auto-subs").addOption("--sub-langs", "id-orig,id,en-orig")
      .addOption("--sub-format", "json3").addOption("-o", "${d.absolutePath}/s"))
    val f = d.listFiles()!!.minByOrNull { if (".id" in it.name) 0 else 1 }!!
    val ev = JSONObject(f.readText()).getJSONArray("events")
    (0 until ev.length()).flatMap { i ->
      val e = ev.getJSONObject(i); val sg = e.optJSONArray("segs") ?: return@flatMap emptyList()
      val words = (0 until sg.length()).joinToString("") { sg.getJSONObject(it).optString("utf8") }.split(Regex("\\s+")).filter { it.isNotBlank() }
      val start = e.getLong("tStartMs") / 1000.0; val len = e.optLong("dDurationMs", 2000) / 1000.0
      val parts = words.chunked(4)
      parts.mapIndexed { n, w -> Triple(start + len * n / parts.size, start + len * (n + 1) / parts.size, w.joinToString(" ")) }
    }.sortedBy { it.first }
  }.getOrDefault(emptyList())
}

class RenderWorker(private val c: Context, args: WorkerParameters) : CoroutineWorker(c, args) {
  private fun notice(t: String): ForegroundInfo {
    c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("r", "Render", NotificationManager.IMPORTANCE_LOW))
    val n = Notification.Builder(c, "r").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Clipper Sendiri").setContentText(t).build()
    return ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }
  private fun say(t: String) { setProgressAsync(workDataOf("m" to t)) }
  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    try {
      setForeground(notice("Rendering clips"))
      Engine.init(c)
      val p = project(File(c.filesDir, "job.json").readText())
      val subs = if (p.subs && !p.local) Engine.captions(c, p) else emptyList()
      val list = p.clips.filter { it.on }
      val uris = list.mapIndexed { i, k -> render(p, k, subs, "${i + 1}/${list.size}") }
      val note = if (p.subs && subs.isEmpty()) " (no captions available)" else ""
      Result.success(workDataOf("m" to "Saved to Movies/ClipperSendiri$note", "uris" to uris.toTypedArray()))
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { Result.failure(workDataOf("m" to (e.message ?: "Render failed").takeLast(400))) }
  }
  private fun ass(k: Clip, subs: List<Triple<Double, Double, String>>, style: Int): File {
    val look = listOf("72,&H00FFFFFF,&H00000000,1,1,6", "92,&H0015CCFA,&H00000000,1,1,9", "78,&H009AFF22,&H001D1204,1,1,7")[style.coerceIn(0, 2)]
    fun t(s: Double) = "%d:%02d:%05.2f".format(java.util.Locale.US, (s / 3600).toInt(), (s / 60).toInt() % 60, s % 60)
    fun clean(s: String) = s.replace("{", "(").replace("}", ")").replace("\n", " ")
    val b = StringBuilder("[Script Info]\nPlayResX: 1080\nPlayResY: 1920\nWrapStyle: 0\n[V4+ Styles]\n" +
      "Format: Name,Fontname,Fontsize,PrimaryColour,OutlineColour,Bold,BorderStyle,Outline,Alignment,MarginL,MarginR,MarginV\n" +
      "Style: C,Roboto,$look,2,60,60,300\nStyle: H,Roboto,64,&H0015CCFA,&H00000000,1,1,6,8,60,60,140\n" +
      "[Events]\nFormat: Layer,Start,End,Style,Text\n")
    if (k.hook.isNotBlank()) b.append("Dialogue: 0,${t(0.0)},${t(3.0)},H,${clean(k.hook)}\n")
    subs.forEachIndexed { i, (s, e, x) ->
      val end = minOf(e, subs.getOrNull(i + 1)?.first ?: e)
      if (end > k.s && s < k.e) b.append("Dialogue: 0,${t(maxOf(0.0, s - k.s))},${t(minOf(end, k.e.toDouble()) - k.s)},C,${clean(if (style == 1) x.uppercase() else x)}\n")
    }
    return File(c.cacheDir, "c.ass").apply { writeText(b.toString()) }
  }
  private fun render(p: Project, k: Clip, subs: List<Triple<Double, Double, String>>, n: String): String {
    val src = Engine.section(c, p, k) { say("Clip $n: $it") }
    val m = MediaMetadataRetriever().apply { setDataSource(src.path) }
    val f = m.getFrameAtTime(0)!!; m.release()
    fun part(pn: Panel, h: Int): String { val r = crop(f.width, f.height, 1080f / h, pn)
      return "crop=${r[2]}:${r[3]}:${r[0]}:${r[1]},scale=1080:$h,setsar=1" + if (pn.flip) ",hflip" else "" }
    val th = (1920 * p.ratio / 2).toInt() * 2
    val burn = "subtitles=${ass(k, subs, p.style).path}:fontsdir=/system/fonts"
    val graph = if (p.cam) "[0:v]${part(p.top, 1920)},$burn[v]"
      else "[0:v]split[a][b];[a]${part(p.top, th)}[t];[b]${part(p.bot, 1920 - th)}[u];[t][u]vstack,$burn[v]"
    val out = File(c.cacheDir, "out.mp4")
    val cmd = mutableListOf(c.applicationInfo.nativeLibraryDir + "/libffmpeg.so", "-y", "-nostdin")
    if (p.whole) cmd += listOf("-ss", "${k.s}", "-t", "${k.e - k.s}")
    cmd += listOf("-i", src.path, "-filter_complex", graph, "-map", "[v]", "-map", "0:a?", "-af", "loudnorm=I=-14:TP=-1.5",
      "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-fpsmax", "60",
      "-c:a", "aac", "-b:a", "160k", "-ar", "48000", "-movflags", "+faststart", out.path)
    val base = File(c.noBackupFilesDir, "youtubedl-android/packages")
    val proc = ProcessBuilder(cmd).redirectErrorStream(true)
      .apply { environment()["LD_LIBRARY_PATH"] = "$base/ffmpeg/usr/lib:$base/python/usr/lib" }.start()
    var last = ""
    try {
      proc.inputStream.bufferedReader().forEachLine { line -> last = line
        if (isStopped) proc.destroy()
        Regex("time=([\\d:]+)").find(line)?.let { say("Clip $n: rendering ${secs(it.groupValues[1]) * 100 / (k.e - k.s)}%") } }
      check(proc.waitFor() == 0) { "FFmpeg: $last" }
    } finally { proc.destroy() }
    val v = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, "clip_${System.currentTimeMillis()}.mp4")
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ClipperSendiri") }
    val uri = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
    c.contentResolver.openOutputStream(uri)!!.use { o -> out.inputStream().use { it.copyTo(o) } }
    out.delete()
    return uri.toString()
  }
}
