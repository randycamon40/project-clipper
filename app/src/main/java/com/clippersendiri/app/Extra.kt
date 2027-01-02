package com.clippersendiri.app
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.widget.VideoView
import android.media.MediaPlayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.Alignment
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
/** label, family name for the render, file in assets/fonts */
val fonts = listOf(Triple("Poppins", "Poppins", "Poppins-Bold.ttf"), Triple("Anton", "Anton", "Anton-Regular.ttf"), Triple("Komik", "Comic Relief", "ComicRelief-Bold.ttf"),
  Triple("Serif", "DejaVu Serif", "DejaVuSerif-Bold.ttf"), Triple("Tulisan", "TeX Gyre Chorus", "texgyrechorus-mediumitalic.otf"), Triple("Mono", "DejaVu Sans Mono", "DejaVuSansMono-Bold.ttf"),
  Triple("Montserrat", "Montserrat", "Montserrat-ExtraBold.ttf"), Triple("Barlow", "Barlow Condensed Black", "BarlowCondensed-Black.ttf"), Triple("Pixel", "Press Start 2P", "PressStart2P-Regular.ttf"))
fun fontDir(c: Context) = File(c.filesDir, "fonts").also { d -> d.mkdirs()
  fonts.forEach { f -> val out = File(d, f.third); if (!out.exists()) c.assets.open("fonts/${f.third}").use { i -> out.outputStream().use { i.copyTo(it) } } } }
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
      .setOnlyAlertOnce(true).setOngoing(true).setProgress(100, percent(t), false).setSubText("${percent(t)}%").build()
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

private val urls = mutableMapOf<String, Pair<Long, String>>()
private val lock = kotlinx.coroutines.sync.Mutex()
suspend fun streamUrl(c: Context, page: String): String {
  lock.lock()
  try {
    urls[page]?.let { if (System.currentTimeMillis() - it.first < 3_600_000) return it.second }
    return withContext(Dispatchers.IO) { Engine.stream(c, page) }.also { urls[page] = System.currentTimeMillis() to it }
  } finally { lock.unlock() }
}

@Composable fun Stream(p: Project, k: Clip) {
  val c = LocalContext.current
  var url by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  LaunchedEffect(p.url) { try { url = if (p.local) p.url else streamUrl(c, p.url) }
    catch (e: CancellationException) { throw e } catch (e: Exception) { error = friendly(e.message ?: "Gagal memutar") } }
  if (error.isNotEmpty()) Text(error)
  else if (url.isEmpty()) Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { CircularProgressIndicator() }
  else key(k.s, k.e) { Player(android.net.Uri.parse(url), k.s * 1000, k.e * 1000) }
}

/** Video with pause, buffering spinner and a seek bar limited to from..to (ms); to = 0 means the whole video. */
@Composable fun Player(uri: android.net.Uri, from: Int = 0, to: Int = 0, startAt: Int = 0, close: ((Int) -> Unit)? = null) {
  var mp by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
  var playing by remember { mutableStateOf(true) }
  var wait by remember { mutableStateOf(true) }
  var at by remember { mutableStateOf(startAt) }
  var full by remember { mutableStateOf(false) }
  var len by remember { mutableStateOf(1) }
  fun seek(ms: Int) { at = ms; mp?.seekTo((from + ms).toLong(), MediaPlayer.SEEK_CLOSEST) }
  if (full) FullScreen({ full = false }) { Player(uri, from, to, at) { pos -> seek(pos); full = false } }
  // full screen: keep the controls well above the bottom edge, where the dialog window can be cut off
  Column(if (close != null) Modifier.fillMaxSize().padding(bottom = 96.dp) else Modifier) {
    Box(if (close != null) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth().height(220.dp), Alignment.Center) {
      AndroidView({ ctx -> VideoView(ctx).apply {
        setOnPreparedListener { len = maxOf(1, (if (to > 0) to else it.duration) - from); mp = it; it.seekTo((from + at).toLong(), MediaPlayer.SEEK_CLOSEST); it.start() }
        setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) wait = true
          if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) wait = false; true }
        setOnCompletionListener { it.seekTo(from.toLong(), MediaPlayer.SEEK_CLOSEST); it.start() }
        setVideoURI(uri) } }, if (close != null) Modifier else Modifier.fillMaxSize(), onRelease = { mp = null; it.stopPlayback() })
      if (wait) CircularProgressIndicator()
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton({ mp?.let { if (playing) it.pause() else it.start(); playing = !playing } }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play") }
      Arrow("‹") { seek((at.toInt() - 100).coerceAtLeast(0)) }
      Slider(at.toFloat(), { seek(it.toInt()) }, Modifier.weight(1f), valueRange = 0f..len.toFloat())
      Arrow("›") { seek((at.toInt() + 100).coerceAtMost(len.toInt())) }
      Text(" %d:%02d / %d:%02d".format(at / 60000, at / 1000 % 60, len / 60000, len / 1000 % 60), style = MaterialTheme.typography.labelSmall)
      IconButton({ if (close != null) close(at) else { mp?.pause(); playing = false; full = true } }) { Icon(if (close != null) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Layar penuh") }
    }
  }
  LaunchedEffect(mp) { while (mp != null) { runCatching { val m = mp!!; at = (m.currentPosition - from).coerceIn(0, len); if (at >= len) seek(0) }; delay(200) } }
}

fun age(time: Long): String {
  if (time <= 0) return ""
  val d = (System.currentTimeMillis() / 1000 - time) / 86400
  return when { d < 1 -> "hari ini"; d < 7 -> "$d hari lalu"; d < 30 -> "${d / 7} minggu lalu"; d < 365 -> "${d / 30} bulan lalu"; else -> "${d / 365} tahun lalu" }
}

/** Renders the current clip with every effect and plays it, without saving to History. */
@Composable fun ResultPreview(p: Project, k: Clip) {
  val c = LocalContext.current
  val wm = remember { WorkManager.getInstance(c) }
  val works by remember { wm.getWorkInfosForUniqueWorkFlow("preview") }.collectAsState(emptyList())
  var wanted by remember { mutableStateOf<java.util.UUID?>(null) }
  val info = works.firstOrNull { it.id == wanted }
  val busy = wanted != null && info?.state?.isFinished != true
  IconButton({
    File(c.filesDir, "preview.json").writeText(p.copy(clips = listOf(k.copy(on = true))).json())
    val work = OneTimeWorkRequestBuilder<RenderWorker>().setInputData(workDataOf("preview" to true)).build()
    wanted = work.id; wm.enqueueUniqueWork("preview", ExistingWorkPolicy.REPLACE, work)
  }, enabled = !busy) { if (busy) CircularProgressIndicator(Modifier.size(22.dp)) else Icon(Icons.Filled.Movie, "Pratinjau hasil (dengan semua efek)") }
  if (info?.state == WorkInfo.State.FAILED) Text(info?.outputData?.getString("m") ?: "Pratinjau gagal")
  if (info?.state == WorkInfo.State.SUCCEEDED) androidx.compose.ui.window.Dialog({ wanted = null }) {
    Card { Column(Modifier.padding(10.dp)) {
      Player(android.net.Uri.fromFile(File(c.cacheDir, "preview.mp4")))
      TextButton({ wanted = null }, Modifier.align(Alignment.End)) { Text("Tutup") }
    } }
  }
}

@Composable fun FullScreen(close: () -> Unit, body: @Composable () -> Unit) =
  androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { body() } } }

/** The person's own presets: everything in the Efek, Subs, Hook and Brand settings, under a name. */
@Composable fun MyPresets(p: Project, set: (Project) -> Unit) {
  val c = LocalContext.current
  val prefs = remember { c.getSharedPreferences("presets", 0) }
  var version by remember { mutableStateOf(0) }
  var editing by remember { mutableStateOf<String?>(null) }
  var name by remember { mutableStateOf("") }
  val all = remember(version) { prefs.all.keys.sorted() }
  fun save(n: String) { prefs.edit().putString(n, org.json.JSONObject().put("fx", p.fx.json()).put("style", p.style).put("subs", p.subs).put("cam", p.cam).toString()).apply(); version++ }
  Text("Preset saya")
  all.forEach { n -> Row(verticalAlignment = Alignment.CenterVertically) {
    OutlinedButton({ val j = org.json.JSONObject(prefs.getString(n, "{}")!!)
      set(p.copy(fx = fx(j.optJSONArray("fx")), style = j.optInt("style"), subs = j.optBoolean("subs", true), cam = j.optBoolean("cam"))) }, Modifier.weight(1f)) { Text(n) }
    IconButton({ save(n) }) { Icon(Icons.Filled.Save, "Timpa dengan setelan sekarang") }
    IconButton({ editing = n; name = n }) { Icon(Icons.Filled.Edit, "Ganti nama") }
    IconButton({ prefs.edit().remove(n).apply(); version++ }) { Icon(Icons.Filled.Delete, "Hapus") }
  } }
  Button({ editing = ""; name = "Preset ${all.size + 1}" }) { Text("Simpan setelan sekarang") }
  editing?.let { old ->
    val taken = name.trim() != old && name.trim() in all
    androidx.compose.material3.AlertDialog({ editing = null }, { TextButton({
        val n = name.trim()
        if (old.isEmpty()) save(n) else if (n != old) { prefs.edit().putString(n, prefs.getString(old, "{}")).remove(old).apply(); version++ }
        editing = null }, enabled = name.isNotBlank() && !taken) { Text("Simpan") } },
      dismissButton = { TextButton({ editing = null }) { Text("Batal") } }, title = { Text("Nama preset") },
      text = { Column { OutlinedTextField(name, { name = it }, singleLine = true); if (taken) Text("Nama sudah dipakai") } })
  }
}
