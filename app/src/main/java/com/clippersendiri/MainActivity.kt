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
    setContent { MaterialTheme(darkColorScheme(primary = Color(0xFF22FF9A), onPrimary = Color(0xFF04120D), background = Color(0xFF04120D),
      surface = Color(0xFF0A1F16), surfaceVariant = Color(0xFF0A1F16), onBackground = Color(0xFFF0FDF4), onSurface = Color(0xFFF0FDF4))) { Surface(Modifier.fillMaxSize()) { App() } } }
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
    try { f(); msg = "" } catch (e: Exception) { msg = (e.message ?: "Failed").takeLast(300) }; busy = false } }
  fun open(link: String) = work { val n = withContext(Dispatchers.IO) { Engine.info(c, link.trim()) }
    fresh(); p = n.copy(ratio = p.ratio, top = p.top, bot = p.bot, style = p.style); screen = 1 }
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
    Header(if (tab == 1) "Drafts" else if (tab == 2) "History" else listOf("Clipper Sendiri", "Choose Video Section", "Review moments", "Editor")[screen],
      if (screen > 0) { { screen--; msg = "" } } else null)
    if (msg.isNotEmpty()) Text(msg, color = Color(0xFFFACC15))
    if (tab == 1) Drafts(store, { k, d -> id = k; p = d; tab = 0; screen = if (d.clips.isEmpty()) 1 else 2 }) { k ->
      if (k == id) { val t = store.getString(k, null); p = if (t == null) Project() else project(t); if (t == null) { store.edit().remove("p").remove("id").apply(); fresh() } } }
    else if (tab == 2) History()
    else when (screen) {
      0 -> {
        var url by remember { mutableStateOf("") }
        Text("Create clip", style = MaterialTheme.typography.displayMedium); Text("YouTube, Kick VOD, or Google Drive")
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), placeholder = { Text("Link") }, singleLine = true)
        Big(if (url.startsWith("http") || "youtu" in url) "Open link" else "Paste link", !busy) {
          if (url.isBlank()) url = clip.getText()?.text ?: "" else open(url) }
        var q by remember { mutableStateOf("") }
        var results by remember { mutableStateOf(listOf<Found>()) }
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search YouTube") }, singleLine = true,
          trailingIcon = { TextButton({ work { results = withContext(Dispatchers.IO) { Engine.search(c, q) } } }, enabled = q.isNotBlank() && !busy) { Text("Go") } })
        results.forEach { v -> Card(onClick = { if (!busy) open(v.url) }, modifier = Modifier.fillMaxWidth()) {
          AsyncImage(v.thumb, null, Modifier.fillMaxWidth().height(150.dp))
          Text("${v.title}\n${v.info}", Modifier.padding(12.dp)) } }
        OutlinedButton({ pick.launch("video/*") }, Modifier.fillMaxWidth()) { Text("Import from gallery") }
        OutlinedButton({ work { withContext(Dispatchers.IO) { Engine.init(c); YoutubeDL.getInstance().updateYoutubeDL(c, YoutubeDL.UpdateChannel.STABLE) } } }, Modifier.fillMaxWidth()) { Text("Update yt-dlp") }
        if (p.url.isNotEmpty()) Card(onClick = { screen = if (p.clips.isEmpty()) 1 else 2 }, modifier = Modifier.fillMaxWidth()) {
          Text("Recent: ${p.title} · ${p.clips.size} clips", Modifier.padding(16.dp)) }
      }
      1 -> {
        var manual by remember { mutableStateOf(false) }
        var answer by remember { mutableStateOf("") }
        var len by remember { mutableStateOf("60-120") }
        var copied by remember { mutableStateOf(false) }
        var hint by remember { mutableStateOf("") }
        if (p.thumb.isNotEmpty()) AsyncImage(p.thumb, null, Modifier.fillMaxWidth().height(180.dp))
        Text("${p.title}\n${hms(p.dur)}")
        Chips(listOf("Manual time" to true, "Find moments" to false), manual) { manual = it }
        if (!manual) {
          Chips(listOf("Podcast 60-120s" to "60-120", "Gaming 20-45s" to "20-45"), len) { len = it; copied = false }
          OutlinedTextField(hint, { hint = it; copied = false }, Modifier.fillMaxWidth(), label = { Text("AI instruction (optional)") })
          Step(1, "Copy prompt")
          OutlinedButton({ clip.setText(AnnotatedString("Find the 3-5 best moments in this video for Shorts, each $len seconds, non-overlapping, starting and ending on complete sentences or reactions. Only use 00:00:00 to ${hms(p.dur)}. Hook text uses the video's language. $hint\nReply with ONLY one line of JSON, no explanation:\n{\"clips\":[{\"start_time\":\"00:01:05\",\"end_time\":\"00:01:48\",\"hook_text\":\"short title\",\"score\":90}]}")); copied = true }) { Text(if (copied) "Copied ✓" else "Copy prompt") }
          Step(2, "Ask Gemini in YouTube"); Text("Tap ⋮ or Ask, paste, send, then copy the answer.")
          if (!p.local) OutlinedButton({ runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url))) } }) { Text("Open in YouTube") }
          Step(3, "Paste the answer")
        }
        OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth().height(140.dp), placeholder = { Text(if (manual) "0:00-0:15, one per line" else "Paste Gemini's answer") })
        val found = parse(answer, p.dur)
        Text("${found.size} clips detected")
        Big(if (manual) "Take clips" else "Use AI result", found.isNotEmpty()) { p = p.copy(clips = found); screen = 2 }
      }
      2 -> {
        fun set(i: Int, k: Clip) { p = p.copy(clips = p.clips.toMutableList().also { it[i] = k }) }
        Text("${p.clips.size} moments · ${p.clips.count { it.on }} selected")
        p.clips.forEachIndexed { i, k -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(k.on, { set(i, k.copy(on = it)) })
            Text("${hms(k.s)} – ${hms(k.e)}", Modifier.weight(1f)); Text("${k.score}", color = Color(0xFFFACC15), style = MaterialTheme.typography.headlineMedium) }
          OutlinedTextField(k.hook, { set(i, k.copy(hook = it)) }, Modifier.fillMaxWidth(), label = { Text("Hook") })
          Row { listOf("Start −1" to k.copy(s = (k.s - 1).coerceAtLeast(0)), "Start +1" to k.copy(s = minOf(k.s + 1, k.e - 1)),
            "End −1" to k.copy(e = maxOf(k.e - 1, k.s + 1)), "End +1" to k.copy(e = if (p.dur > 0) minOf(k.e + 1, p.dur) else k.e + 1))
            .forEach { (n, v) -> TextButton({ set(i, v) }, contentPadding = PaddingValues(6.dp)) { Text(n) } } }
        } } }
        Chips(listOf("1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360), p.q) { p = p.copy(q = it) }
        Big("Take ${p.clips.count { it.on }} clips", p.clips.any { it.on }) { screen = 3 }
      }
      3 -> Editor(p) { p = it }
    }
  }
  }
}

@Composable fun Editor(p: Project, set: (Project) -> Unit) {
  val c = LocalContext.current; val d = LocalDensity.current
  val now by rememberUpdatedState(p)
  var frame by remember { mutableStateOf<Bitmap?>(null) }
  var state by remember { mutableStateOf("Downloading preview…") }
  var top by remember { mutableStateOf(true) }
  val first = p.clips.first { it.on }
  LaunchedEffect(p.url, first.s, p.q) {
    frame = null
    try { frame = withContext(Dispatchers.IO) {
      val f = Engine.section(c, p, first) { state = it }
      val m = MediaMetadataRetriever().apply { setDataSource(f.path) }
      m.getFrameAtTime(((if (p.local) first.s else 0) + (first.e - first.s) / 2) * 1_000_000L).also { m.release() } } }
    catch (e: Exception) { state = e.message ?: "Preview failed" }
  }
  val bmp = frame ?: return Text(state)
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
  Row {
    TextButton({ pos--; set(hist[pos]) }, enabled = pos > 0) { Text("↶ Undo") }
    TextButton({ pos++; set(hist[pos]) }, enabled = pos < hist.lastIndex) { Text("↷ Redo") }
    if (!p.cam) FilterChip(lock, { lock = !lock }, { Text("Lock ratio") })
  }
  Chips(listOf("Split" to false, "Cam" to true), p.cam) { set(p.copy(cam = it)) }
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    if (p.cam) View(true, 480f) else {
      View(true, 480 * p.ratio)
      // divider handle
      Box(Modifier.size(270.dp, 28.dp).background(MaterialTheme.colorScheme.primary).pointerInput(Unit) {
        detectVerticalDragGestures { _, dy -> if (!locked) set(now.copy(ratio = (now.ratio + dy / with(d) { 480.dp.toPx() }).coerceIn(.15f, .85f))) }
      }, Alignment.Center) { Text("═  ${(p.ratio * 100).toInt()} / ${100 - (p.ratio * 100).toInt()}", color = Color.Black) }
      View(false, 480 * (1 - p.ratio))
    }
  }
  if (!p.cam) {
    Chips(listOf("40/60" to .4f, "45/55" to .45f, "50/50" to .5f), p.ratio) { set(p.copy(ratio = it)) }
    Chips(listOf("Facecam" to true, "Gameplay" to false), top) { top = it }
    OutlinedButton({ set(p.copy(top = p.bot, bot = p.top)) }) { Text("⇅ Swap panels") }
  }
  Chips(listOf("Bottom-right" to (1f to 1f), "Bottom-left" to (0f to 1f), "Top-right" to (1f to 0f), "Top-left" to (0f to 0f), "Center" to (.5f to .5f)), cur.x to cur.y) {
    put(active, cur.copy(z = if (it.first == .5f) 1f else 3f, x = it.first, y = it.second)) }
  Text("Zoom %.1f×".format(cur.z)); Slider(cur.z, { put(active, cur.copy(z = it)) }, valueRange = 1f..8f)
  Text("Position X"); Slider(cur.x, { put(active, cur.copy(x = it)) })
  Text("Position Y"); Slider(cur.y, { put(active, cur.copy(y = it)) })
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton({ put(active, cur.copy(flip = !cur.flip)) }) { Text("Flip") }
    OutlinedButton({ put(active, Panel()) }) { Text("Reset") }
  }
  Row(verticalAlignment = Alignment.CenterVertically) { Switch(p.subs, { set(p.copy(subs = it)) }); Text("  Burn subtitles") }
  if (p.subs) Chips(listOf("Clean Creator" to 0, "TikTok Pop" to 1, "Neon Focus" to 2), p.style) { set(p.copy(style = it)) }
  val wm = remember { WorkManager.getInstance(c) }
  val jobs by remember { wm.getWorkInfosForUniqueWorkFlow("render") }.collectAsState(emptyList())
  val job = jobs.firstOrNull()
  val running = job != null && !job.state.isFinished
  Big("Render ${p.clips.count { it.on }} clips", !running) {
    File(c.filesDir, "job.json").writeText(p.json())
    wm.enqueueUniqueWork("render", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RenderWorker>().build())
  }
  if (running) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(job?.progress?.getString("m") ?: "Starting…"); TextButton({ wm.cancelUniqueWork("render") }) { Text("Cancel") } }
  else job?.let { j ->
    Text(j.outputData.getString("m") ?: "")
    j.outputData.getStringArray("uris")?.forEachIndexed { i, u -> OutlinedButton({
      c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
    }) { Text("Share clip ${i + 1}") } }
  }
}
