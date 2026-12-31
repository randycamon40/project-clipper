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
    setContent { AppTheme { Surface(Modifier.fillMaxSize()) { App() } } }
  }
}

@Composable fun Big(t: String, on: Boolean = true, f: () -> Unit) = Button(f, Modifier.fillMaxWidth().height(52.dp), enabled = on) { Text(t) }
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
    fresh(); p = n.copy(ratio = p.ratio, top = p.top, bot = p.bot, style = p.style, cam = p.cam); screen = 1 }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) work {
    p = withContext(Dispatchers.IO) {
      val f = File(c.filesDir, "gallery_${System.currentTimeMillis()}.mp4"); c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
      val m = MediaMetadataRetriever().apply { setDataSource(f.path) }
      val d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000; m.release()
      Project(f.path, "Gallery video", "", d.toInt(), true) }
    fresh()
    screen = 1 } }

  Scaffold(bottomBar = { if (screen == 0) BottomBar(tab) { tab = it; msg = "" } }) { pad ->
  Column(Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(key(screen, tab) { rememberScrollState() }), Arrangement.spacedBy(12.dp)) {
    if (tab > 0 || screen != 3) Header(if (tab == 4) "Viral Radar" else if (tab == 1) "Drafts" else if (tab == 2) "History" else if (tab == 3) "Settings" else listOf("Clipper Sendiri", "Choose Video Section", "Review moments", "Editor")[screen],
      if (tab == 0 && screen > 0) { { screen--; msg = "" } } else null, if (tab == 0 && screen == 0) { { tab = 3 } } else null)
    if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFACC15))
    if (tab == 4) Radar { tab = 0; open(it) }
    else if (tab == 1) Drafts(store, { k, d -> id = k; p = d; tab = 0; screen = if (d.clips.isEmpty()) 1 else 2 }) { k ->
      if (k == id) { val t = store.getString(k, null); p = if (t == null) Project() else project(t); if (t == null) { store.edit().remove("p").remove("id").apply(); fresh() } } }
    else if (tab == 2) History()
    else if (tab == 3) SettingsScreen()
    else when (screen) {
      0 -> Home(p, busy, { open(it) },
        { q, done -> work { done(withContext(Dispatchers.IO) { Engine.search(c, q) }) } },
        { pick.launch("video/*") },
        { p = p.copy(cam = it) },
        { screen = if (p.clips.isEmpty()) 1 else 2 },
        { work { val v = withContext(Dispatchers.IO) { Engine.update(c) }; android.widget.Toast.makeText(c, "yt-dlp $v", android.widget.Toast.LENGTH_LONG).show() } })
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

@Composable fun Editor(p: Project, back: () -> Unit, set: (Project) -> Unit) {
  val c = LocalContext.current; val d = LocalDensity.current
  val now by rememberUpdatedState(p)
  var frame by remember { mutableStateOf<Bitmap?>(null) }
  var path by remember { mutableStateOf("") }
  var play by remember { mutableStateOf(false) }
  var state by remember { mutableStateOf("Downloading preview…") }
  var top by remember { mutableStateOf(true) }
  val first = p.clips.first { it.on }
  LaunchedEffect(p.url, first.s, p.q, p.full) {
    frame = null
    try { frame = withContext(Dispatchers.IO) {
      val f = Engine.section(c, p, first) { state = it }
      path = f.path
      val m = MediaMetadataRetriever().apply { setDataSource(f.path) }
      m.getFrameAtTime(((if (p.whole) first.s else 0) + (first.e - first.s) / 2) * 1_000_000L).also { m.release() } } }
    catch (e: Exception) { state = friendly(e.message ?: "Preview failed") }
  }
  val bmp = frame ?: return Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Header("Editor", back); Text(state)
    if (!p.whole && "403" in state) { Text("Download the full video, then cut it on the phone? This uses more data and storage.")
      Big("Download full video") { state = "Downloading full video…"; set(p.copy(full = true)) } }
  }
  val img = remember(bmp) { bmp.asImageBitmap() }
  val active = top || p.cam
  val cur = if (active) p.top else p.bot
  fun put(isTop: Boolean, v: Panel) = set(if (isTop) now.copy(top = v) else now.copy(bot = v))

  @Composable fun View(isTop: Boolean, h: Float) {
    val pn = if (isTop) p.top else p.bot
    Canvas(Modifier.size(270.dp, h.dp)
      .then(if (isTop == active) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)
      .pointerInput(bmp, isTop) { detectTapGestures { top = isTop } }
      .pointerInput(bmp, isTop) { detectTransformGestures { _, pan, zoom, _ ->
        top = isTop
        val o = if (isTop) now.top else now.bot
        val z = (o.z * zoom).coerceIn(1f, 8f)
        val r = crop(bmp.width, bmp.height, size.width.toFloat() / size.height, o.copy(z = z))
        val dx = pan.x * r[2] / size.width * (if (o.flip) -1 else 1); val dy = pan.y * r[3] / size.height
        put(isTop, o.copy(z = z, x = (o.x - dx / maxOf(1, bmp.width - r[2])).coerceIn(0f, 1f), y = (o.y - dy / maxOf(1, bmp.height - r[3])).coerceIn(0f, 1f)))
      } }) {
      val r = crop(bmp.width, bmp.height, size.width / size.height, pn)
      scale(if (pn.flip) -1f else 1f, 1f) { drawImage(img, IntOffset(r[0], r[1]), IntSize(r[2], r[3]), dstSize = IntSize(size.width.toInt(), size.height.toInt())) }
    }
  }
  val hist = remember { mutableListOf<Project>() }
  var pos by remember { mutableStateOf(-1) }
  var lock by remember { mutableStateOf(false) }
  val locked by rememberUpdatedState(lock)
  LaunchedEffect(p) { delay(400); if (p != hist.getOrNull(pos)) { while (hist.size > pos + 1) hist.removeAt(hist.lastIndex); hist.add(p); pos = hist.lastIndex } }
  val wm = remember { WorkManager.getInstance(c) }
  val jobs by remember { wm.getWorkInfosForUniqueWorkFlow("render") }.collectAsState(emptyList())
  val job = jobs.firstOrNull()
  val running = job != null && !job.state.isFinished
  var grid by remember { mutableStateOf(false) }
  var safe by remember { mutableStateOf(true) }
  EditorBar(if (p.cam) "Cam" else "Split", back, pos > 0, pos < hist.lastIndex, { pos--; set(hist[pos]) }, { pos++; set(hist[pos]) }, !running) {
    File(c.filesDir, "job.json").writeText(p.json())
    wm.enqueueUniqueWork("render", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RenderWorker>().build())
  }
  Box(Modifier.fillMaxWidth(), Alignment.TopCenter) { Box(Modifier.size(270.dp, 480.dp)) {
    if (p.cam) View(true, 480f) else Column { View(true, 480 * p.ratio); View(false, 480 * (1 - p.ratio)) }
    Guides(grid, safe)
    if (!p.cam) {
      Tag(if (top) "Facecam" else "Gameplay", Modifier.offset(8.dp, if (top) 8.dp else (480 * p.ratio + 18).dp))
      Box(Modifier.offset(y = (480 * p.ratio - 14).dp).size(270.dp, 28.dp).pointerInput(Unit) {
        detectVerticalDragGestures { _, dy -> if (!locked) set(now.copy(ratio = (now.ratio + dy / with(d) { 480.dp.toPx() }).coerceIn(.2f, .7f))) }
      }) { Tag("═", Modifier.align(Alignment.Center))
        Tag("${(p.ratio * 100).toInt()} / ${100 - (p.ratio * 100).toInt()}", Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)) }
    }
  } }
  Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
    Tool(if (lock) Icons.Filled.Lock else Icons.Filled.LockOpen, "Lock ratio", lock) { lock = !lock }
    Tool(Icons.Filled.SwapVert, "Swap", false) { set(p.copy(top = p.bot, bot = p.top)) }
    Tool(Icons.Filled.GridView, "Grid", grid) { grid = !grid }
    Tool(Icons.Filled.CropFree, "Safe area", safe) { safe = !safe }
  }
  Chips(listOf("Split" to false, "Cam" to true), p.cam) { set(p.copy(cam = it)) }
  Chips(listOf("Bottom-right" to (1f to 1f), "Bottom-left" to (0f to 1f), "Top-right" to (1f to 0f), "Top-left" to (0f to 0f), "Center" to (.5f to .5f)), cur.x to cur.y) {
    put(active, cur.copy(z = if (it.first == .5f) 1f else 3f, x = it.first, y = it.second)) }
  Knob("Zoom %.1f×".format(cur.z), cur.z, 1f..8f) { put(active, cur.copy(z = it)) }
  Knob("Position X", cur.x, 0f..1f) { put(active, cur.copy(x = it)) }
  Knob("Position Y", cur.y, 0f..1f) { put(active, cur.copy(y = it)) }
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton({ put(active, cur.copy(flip = !cur.flip)) }) { Text("Flip") }
    OutlinedButton({ put(active, Panel()) }) { Text("Reset") }
    OutlinedButton({ play = !play }) { Text(if (play) "Close player" else "Play source") }
  }
  if (play) androidx.compose.ui.viewinterop.AndroidView({ ctx -> android.widget.VideoView(ctx).apply {
    setVideoPath(path); setOnPreparedListener { if (p.whole) seekTo(first.s * 1000); start() } } }, Modifier.fillMaxWidth().height(220.dp))
  Row(verticalAlignment = Alignment.CenterVertically) { Switch(p.subs, { set(p.copy(subs = it)) }); Text("  Burn subtitles") }
  if (p.subs) Chips(listOf("Clean Creator" to 0, "TikTok Pop" to 1, "Neon Focus" to 2), p.style) { set(p.copy(style = it)) }
  if (running) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(job?.progress?.getString("m") ?: "Starting…"); TextButton({ wm.cancelUniqueWork("render") }) { Text("Cancel") } }
  else job?.let { j ->
    Text(j.outputData.getString("m") ?: "")
    j.outputData.getStringArray("uris")?.forEachIndexed { i, u -> OutlinedButton({
      c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
    }) { Text("Share clip ${i + 1}") } }
  }
}
