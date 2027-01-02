package com.clippersendiri.app
import android.content.*
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.*
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.work.*
import coil.compose.AsyncImage
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import java.io.File

class MainActivity : ComponentActivity() {
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
    Look.light = getSharedPreferences("draft", 0).getBoolean("light", false)
    setContent { AppTheme { androidx.compose.runtime.SideEffect { if (Build.VERSION.SDK_INT >= 30) window.insetsController?.setSystemBarsAppearance(if (Look.light) 24 else 0, 24) }
      Surface(Modifier.fillMaxSize()) { App() } } }
  }
}

@Composable fun <T> Chips(items: List<Pair<String, T>>, sel: T?, f: (T) -> Unit) =
  Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { items.forEach { (n, v) -> FilterChip(v == sel, { f(v) }, { Text(n) }) } }

@Composable fun App() {
  val c = LocalContext.current; val clip = LocalClipboardManager.current; val scope = rememberCoroutineScope()
  val store = remember { c.getSharedPreferences("draft", 0) }
  var p by remember { mutableStateOf(runCatching { project(store.getString("p", "")!!) }.getOrDefault(Project())) }
  var screen by remember { mutableStateOf(0) }
  var msg by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var tab by remember { mutableStateOf(0) }
  var id by remember { mutableStateOf(store.getString("id", null) ?: System.currentTimeMillis().toString()) }
  fun fresh() { id = System.currentTimeMillis().toString() }
  LaunchedEffect(p, id) { if (p.url.isNotEmpty()) store.edit().putString("id", id).putString(id, p.json()).putString("p", p.json()).apply() }
  BackHandler(screen > 0 || tab > 0) { if (tab > 0) tab = 0 else screen--; msg = "" }
  fun work(f: suspend () -> Unit) { scope.launch { busy = true; msg = "Please wait…"
    try { f(); msg = "" } catch (e: Exception) { msg = friendly(e.message ?: "Failed") }; busy = false } }
  fun open(link: String) = work { val n = withContext(Dispatchers.IO) { Engine.info(c, link.trim()) }
    fresh(); p = n.copy(ratio = p.ratio, top = p.top, bot = p.bot, style = p.style, cam = p.cam, fx = p.fx, q = store.getInt("q", 1080)); screen = 1 }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) work {
    p = withContext(Dispatchers.IO) {
      val f = File(c.filesDir, "gallery_${System.currentTimeMillis()}.mp4"); c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
      val m = MediaMetadataRetriever().apply { setDataSource(f.path) }
      val d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000; m.release()
      Project(f.path, "Gallery video", "", d.toInt(), true) }
    fresh()
    screen = 1 } }

  val works by remember { WorkManager.getInstance(c).getWorkInfosByTagFlow("job") }.collectAsState(emptyList())
  val renders by remember { WorkManager.getInstance(c).getWorkInfosForUniqueWorkFlow("render") }.collectAsState(emptyList())
  val active = (works + renders).firstOrNull { !it.state.isFinished }
  var was by remember { mutableStateOf<java.util.UUID?>(null) }
  var ready by remember { mutableStateOf(false) }
  LaunchedEffect(active?.id, works, renders) {
    if (active != null) { was = active.id; ready = false }
    else if (was != null) {
      if (renders.any { it.id == was && it.state == WorkInfo.State.SUCCEEDED }) { tab = 2; screen = 0 }
      else ready = works.any { it.id == was && it.state == WorkInfo.State.SUCCEEDED }
      was = null
    }
  }
  LaunchedEffect(screen, tab) { if (screen == 3 && tab == 0) ready = false }

  Scaffold(topBar = { Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
    Box(Modifier.padding(horizontal = 16.dp)) {
      if (tab > 0 || screen != 3) Header(if (tab == 4) "Viral Radar" else if (tab == 1) "Drafts" else if (tab == 2) "History" else if (tab == 3) "Settings" else listOf("KlipKat", "Choose Video Section", "Review moments", "Editor")[screen],
        if (tab == 0 && screen > 0) { { screen--; msg = "" } } else null, if (tab == 0 && screen == 0) { { Look.light = !Look.light; store.edit().putBoolean("light", Look.light).apply() } } else null)
    }
    val working = if (busy) msg.ifEmpty { "Please wait…" } else headerNote
    if (working.isNotEmpty()) BusyBar(working)
  } }, floatingActionButton = { if ((active != null || ready) && !(screen == 3 && tab == 0))
      FloatingActionButton({ tab = 0; screen = 3 }, shape = androidx.compose.foundation.shape.CircleShape) {
        if (ready) Text("✓ 100%") else { val n = percent(active?.progress?.getString("m") ?: "")
          CircularProgressIndicator({ n / 100f }, trackColor = Color(0x33888888))
          Text("$n%", style = MaterialTheme.typography.labelSmall) } } }, bottomBar = { if (screen == 0) BottomBar(tab) { tab = it; msg = "" } }) { pad ->
  Column(Modifier.fillMaxSize().padding(pad).padding(16.dp).then(if (tab == 0 && screen == 3) Modifier else Modifier.verticalScroll(key(screen, tab) { rememberScrollState() })), Arrangement.spacedBy(12.dp)) {
    if (!busy && msg.isNotEmpty()) Text(msg, color = if (Look.light) Color(0xFF8A6100) else Color(0xFFFACC15))
    if (tab == 4) Radar { tab = 0; open(it) }
    else if (tab == 1) Drafts(store, { k, d -> id = k; p = d; tab = 0; screen = if (d.clips.isEmpty()) 1 else 2 }) { k ->
      if (k == id) { val t = store.getString(k, null); p = if (t == null) Project() else project(t); if (t == null) { store.edit().remove("p").remove("id").apply(); fresh() } } }
    else if (tab == 2) History { k, d -> id = k; p = d; tab = 0; screen = if (d.clips.isEmpty()) 1 else 2 }
    else if (tab == 3) SettingsScreen()
    else when (screen) {
      0 -> Home(p, busy, { open(it) },
        { q, done -> work { done(withContext(Dispatchers.IO) { Engine.search(c, q) }) } },
        { pick.launch("video/*") },
        { p = p.copy(cam = it) },
        { screen = if (p.clips.isEmpty()) 1 else 2 },
        { work { val v = withContext(Dispatchers.IO) { Engine.update(c) }; android.widget.Toast.makeText(c, "yt-dlp $v", android.widget.Toast.LENGTH_LONG).show() } },
        { tab = it })
      1 -> Choose(p, busy, { ask -> work {
        val got = withContext(Dispatchers.IO) { findMoments(c, p, ask) }
        check(got.isNotEmpty()) { "No moments found. Try another model." }
        p = p.copy(clips = got); screen = 2 } }) { p = p.copy(clips = it); screen = 2 }
      2 -> Review(p, { p = it }, { screen = 1 }) { screen = 3 }
      3 -> Editor(p, { screen-- }) { p = it }
    }
  }
  }
}

