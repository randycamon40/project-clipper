package com.clippersendiri.app
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.work.*
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import java.io.File
import androidx.compose.ui.platform.LocalContext

object Look { var light by mutableStateOf(false) }
/** label, font name for the render, Android family for the preview */
val fonts = listOf(Triple("Tebal", "Roboto", "sans-serif"), Triple("Serif", "Noto Serif", "serif"), Triple("Tulisan", "Dancing Script", "cursive"),
  Triple("Santai", "Coming Soon", "casual"), Triple("Kapital", "Carrois Gothic SC", "sans-serif-smallcaps"), Triple("Mono", "Cutive Mono", "serif-monospace"))
fun percent(t: String) = Regex("(\\d+)%").find(t)?.groupValues?.get(1)?.toInt() ?: 0

/** Sound notification, only when the app is not on screen. */
fun finished(c: Context, text: String) {
  val state = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
  if (state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
  val n = c.getSystemService(NotificationManager::class.java)
  n.createNotificationChannel(NotificationChannel("done", "Selesai", NotificationManager.IMPORTANCE_HIGH))
  val open = PendingIntent.getActivity(c, 0, c.packageManager.getLaunchIntentForPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE)
  n.notify(2, Notification.Builder(c, "done").setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("KlipKat").setContentText(text).setContentIntent(open).setAutoCancel(true).build())
}

fun download(c: Context, p: Project, k: Clip) {
  val name = Engine.target(c, p, k).name
  File(c.filesDir, "$name.json").writeText(p.copy(clips = listOf(k)).json())
  WorkManager.getInstance(c).enqueueUniqueWork(name, ExistingWorkPolicy.KEEP,
    OneTimeWorkRequestBuilder<DownloadWorker>().addTag("job").setInputData(workDataOf("job" to "$name.json")).build())
}

class DownloadWorker(private val c: Context, args: WorkerParameters) : CoroutineWorker(c, args) {
  private fun notice(t: String): ForegroundInfo {
    c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("r", "Render", NotificationManager.IMPORTANCE_LOW))
    val n = Notification.Builder(c, "r").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Mengunduh klip").setContentText(t.substringBefore('\n'))
      .setOnlyAlertOnce(true).setOngoing(true).setProgress(100, percent(t), percent(t) == 0).build()
    return ForegroundInfo(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }
  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    var shown = ""
    try {
      setForeground(notice("Menyiapkan…"))
      val p = project(File(c.filesDir, inputData.getString("job")!!).readText())
      Engine.section(c, p, p.clips[0]) { t -> if (t != shown) { shown = t; setProgressAsync(workDataOf("m" to t))
        c.getSystemService(NotificationManager::class.java).notify(3, notice(t).notification) } }
      finished(c, "Unduhan selesai, siap diedit"); Result.success()
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { Result.failure(workDataOf("m" to friendly(e.message ?: "Download failed"))) }
  }
}

/** Plays one moment straight from the network, without downloading it. */
@Composable fun Stream(p: Project, k: Clip) {
  val c = LocalContext.current
  var url by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  var view by remember { mutableStateOf<VideoView?>(null) }
  LaunchedEffect(p.url) { try { url = if (p.local) p.url else withContext(Dispatchers.IO) { Engine.stream(c, p.url) } }
    catch (e: Exception) { error = friendly(e.message ?: "Gagal memutar") } }
  if (error.isNotEmpty()) Text(error)
  else if (url.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
  else AndroidView({ ctx -> VideoView(ctx).apply {
    setOnPreparedListener { it.seekTo(k.s * 1000L, android.media.MediaPlayer.SEEK_CLOSEST); it.start() }
    setOnErrorListener { _, _, _ -> error = "Gagal memutar streaming"; true }
    setVideoPath(url); view = this } }, Modifier.fillMaxWidth().height(200.dp), onRelease = { it.stopPlayback() })
  LaunchedEffect(view, k.s, k.e) { view?.seekTo(k.s * 1000)
    while (true) { view?.let { if (it.currentPosition >= k.e * 1000) it.seekTo(k.s * 1000) }; delay(250) } }
}
