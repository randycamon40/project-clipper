package com.clippersendiri

import android.content.*
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF22FF9A), onPrimary = Color(0xFF04120D),
                background = Color(0xFF04120D), surface = Color(0xFF0A1F16),
                onBackground = Color(0xFFF0FDF4), onSurface = Color(0xFFF0FDF4))) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }

    @Composable fun App() {
        val scope = rememberCoroutineScope()
        val clip = LocalClipboardManager.current
        var url by remember { mutableStateOf("") }
        var video by remember { mutableStateOf<Video?>(null) }
        var answer by remember { mutableStateOf("") }
        var wish by remember { mutableStateOf("") }
        var picked by remember { mutableStateOf(setOf<Moment>()) }
        var split by remember { mutableStateOf(false) }
        var x by remember { mutableFloatStateOf(0f) }
        var y by remember { mutableFloatStateOf(0f) }
        var status by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var done by remember { mutableStateOf(listOf<Pair<String, Uri>>()) }

        fun work(block: suspend () -> Unit) {
            busy = true; Engine.cancelled = false
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        YoutubeDL.getInstance().init(applicationContext)
                        FFmpeg.getInstance().init(applicationContext)
                    }
                    block()
                } catch (e: Exception) {
                    status = if (Engine.cancelled) "Cancelled" else (e.message ?: "Failed").takeLast(300)
                }
                busy = false
            }
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Create clip", style = MaterialTheme.typography.headlineMedium)
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Video link") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ url = clip.getText()?.text ?: "" }, enabled = !busy) { Text("Paste link") }
                Button({
                    video = null; answer = ""; picked = emptySet(); status = "Reading video info"
                    work { video = withContext(Dispatchers.IO) { Engine.info(url.trim()) }; status = "" }
                }, enabled = !busy && url.startsWith("http")) { Text("Open link") }
                TextButton({
                    status = "Updating yt-dlp"
                    work {
                        withContext(Dispatchers.IO) { YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE) }
                        status = "yt-dlp updated"
                    }
                }, enabled = !busy) { Text("Update") }
            }
            video?.let { v ->
                Text("${v.title} (${clock(v.duration)})")
                OutlinedTextField(wish, { wish = it }, Modifier.fillMaxWidth(), label = { Text("AI instruction (optional)") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        clip.setText(AnnotatedString("Find the 3-5 best moments in this video for Shorts, each 20-120 seconds, non-overlapping, " +
                            "starting and ending on complete sentences or reactions. Only use 00:00:00 to ${clock(v.duration)}. " +
                            "Write hook_text in the video's language. $wish\nReply with ONLY one line of JSON, no explanation:\n" +
                            "{\"clips\":[{\"start_time\":\"00:01:05\",\"end_time\":\"00:01:48\",\"hook_text\":\"short title\",\"score\":90}]}"))
                        status = "Prompt copied"
                    }) { Text("Copy prompt") }
                    OutlinedButton({ startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.url))) }) { Text("Open in YouTube") }
                }
                OutlinedTextField(answer, { answer = it; picked = emptySet() }, Modifier.fillMaxWidth(),
                    label = { Text("Paste Gemini's answer") }, maxLines = 6)
                val moments = parseMoments(answer, v.duration)
                Text("${moments.size} clips detected")
                moments.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(m in picked, { picked = if (it) picked + m else picked - m })
                        Text("${m.hook}\n${clock(m.start)} - ${clock(m.end)} · score ${m.score}")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(split, { split = it })
                    Text(if (split) "  Split: facecam + gameplay" else "  Cam: center crop")
                }
                if (split) {
                    Text("Facecam left to right"); Slider(x, { x = it })
                    Text("Facecam top to bottom"); Slider(y, { y = it })
                }
                Button({
                    val jobs = picked.toList()
                    work {
                        jobs.forEachIndexed { i, m ->
                            val (uri, subbed) = withContext(Dispatchers.IO) {
                                Engine.make(applicationContext, v, m, split, x, y) { s -> runOnUiThread { status = "Clip ${i + 1}/${jobs.size}: $s" } }
                            }
                            done = done + ((m.hook + if (subbed) "" else " (no subtitles found)") to uri)
                        }
                        status = "Saved to Movies/ClipperSendiri"
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy && picked.isNotEmpty()) { Text("Take ${picked.size} clips") }
            }
            if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); TextButton({ Engine.cancel() }) { Text("Cancel") } }
            Text(status)
            done.forEach { (name, uri) ->
                OutlinedButton({
                    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Share"))
                }) { Text("Share: $name") }
            }
        }
    }
}
