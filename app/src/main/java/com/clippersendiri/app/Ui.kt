package com.clippersendiri.app
import android.content.*
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage

private val Mint = Color(0xFFE60023); private val Dark = Color(0xFF0A0A0A); private val Surf get() = if (Look.light) Color(0xFFE2E2E2) else Color(0xFF181818)
private val Edge get() = if (Look.light) Color(0xFFBBBBBB) else Color(0xFF4A4A4A)
private val Gold get() = if (Look.light) Color(0xFF8A6100) else Color(0xFFFACC15)
private val Muted get() = if (Look.light) Color(0xFF555555) else Color(0xFFB8B8B8)

@Composable fun Choose(p: Project, busy: Boolean, find: (String) -> Unit, use: (List<Clip>) -> Unit) {
  val c = LocalContext.current; val board = LocalClipboardManager.current
  var manual by remember { mutableStateOf(false) }
  var api by remember { mutableStateOf(false) }
  var menu by remember { mutableStateOf(false) }
  var len by remember { mutableStateOf("60-120") }
  var count by remember { mutableStateOf(3) }
  var min by remember { mutableStateOf("30") }
  var max by remember { mutableStateOf("90") }
  var hint by remember { mutableStateOf("") }
  var answer by remember { mutableStateOf("") }
  var copied by remember { mutableStateOf(false) }
  val span = if (len == "custom") "${min.toIntOrNull() ?: 30}-${max.toIntOrNull() ?: 90}" else len
  val ask = "Find the $count best moments in this video for Shorts, each $span seconds, non-overlapping, starting and ending on complete sentences or reactions. Only use 00:00:00 to ${hms(p.dur)}. Hook text uses the video's language. $hint\nReply with ONLY one line of JSON, no explanation:\n{\"clips\":[{\"start_time\":\"00:01:05\",\"end_time\":\"00:01:48\",\"hook_text\":\"short title\",\"score\":90}]}"
  Row(verticalAlignment = Alignment.CenterVertically) {
    if (p.thumb.isNotEmpty()) AsyncImage(p.thumb, null, Modifier.padding(end = 12.dp).size(140.dp, 80.dp).clip(RoundedCornerShape(16.dp)))
    Column { Text(p.title, fontWeight = FontWeight.Bold, maxLines = 3); Text(hms(p.dur), color = Muted) }
  }
  Row(Modifier.fillMaxWidth().border(1.dp, Edge, CircleShape)) {
    listOf("Manual time" to true, "Find moments" to false).forEach { (n, v) ->
      Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(if (manual == v) Mint else Color.Transparent).clickable { manual = v; answer = "" }, Alignment.Center) {
        Text(n, color = if (manual == v) Dark else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold) } }
  }
  if (!manual) {
    Box {
      OutlinedButton({ menu = true }, Modifier.fillMaxWidth().height(52.dp)) {
        Icon(Icons.Filled.AutoAwesome, null); Text(if (api) "  AI provider" else "  AI Yourself · Gemini in YouTube", Modifier.weight(1f)); Icon(Icons.Filled.KeyboardArrowDown, null) }
      DropdownMenu(menu, { menu = false }) {
        DropdownMenuItem({ Text("AI Yourself · Gemini in YouTube") }, { api = false; menu = false })
        DropdownMenuItem({ Text("AI provider (from Settings)") }, { api = true; menu = false })
      }
    }
    Text("Number of clips")
    Chips((2..10).map { "$it" to it }, count) { count = it; copied = false }
    Text("Length of each clip")
    Chips(listOf("15-30s" to "15-30", "20-45s" to "20-45", "30-60s" to "30-60", "1-2 min" to "60-120", "Custom" to "custom"), len) { len = it; copied = false }
    if (len == "custom") Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedTextField(min, { min = it; copied = false }, Modifier.weight(1f), singleLine = true, label = { Text("Min seconds") })
      OutlinedTextField(max, { max = it; copied = false }, Modifier.weight(1f), singleLine = true, label = { Text("Max seconds") })
    }
    OutlinedTextField(hint, { hint = it; copied = false }, Modifier.fillMaxWidth(), label = { Text("AI instruction (optional)") })
  }
  if (!manual && api) {
    val keys = remember { secure(c) }
    val model = keys.getString("model_" + keys.getString("provider", "Groq"), "")!!
    Text(if (model.isEmpty()) "Choose a model in Settings first" else "Model: $model")
    Big("Find moments", model.isNotEmpty() && !busy && !p.local) { find(ask) }
    return
  }
  if (!manual) {
    Step(1, "Copy prompt")
    FilledTonalButton({ board.setText(AnnotatedString(ask)); copied = true }) { Icon(Icons.Filled.ContentCopy, null); Text(if (copied) "  Copied ✓" else "  Copy prompt") }
    Step(2, "Ask Gemini in YouTube")
    Text("In YouTube: three-dot menu, Ask, paste, send, then copy the whole answer.", color = Muted)
    if (!p.local) OutlinedButton({ runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.url))) } }) { Icon(Icons.Filled.SmartDisplay, null); Text("  Open in YouTube") }
    Step(3, "Paste the answer")
  }
  OutlinedTextField(answer, { answer = it }, Modifier.fillMaxWidth().height(140.dp), placeholder = { Text(if (manual) "0:00-0:15, one per line" else "Paste Gemini's answer") })
  val found = parse(answer, p.dur)
  Row { Icon(Icons.Filled.CheckCircle, null, tint = Mint); Text("  ${found.size}", color = Gold, fontWeight = FontWeight.Bold); Text(" clips detected", fontWeight = FontWeight.Bold) }
  Big(if (manual) "Take clips" else "Use AI result", found.isNotEmpty()) { use(found) }
}

@Composable fun Review(p: Project, set: (Project) -> Unit, again: () -> Unit, take: () -> Unit) {
  var open by remember { mutableStateOf(-1) }
  var play by remember { mutableStateOf(-1) }
  val context = LocalContext.current
  LaunchedEffect(p.url) { if (!p.local) runCatching { streamUrl(context, p.url) } }
  fun put(i: Int, k: Clip) = set(p.copy(clips = p.clips.toMutableList().also { it[i] = k }))
  val n = p.clips.count { it.on }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text("${p.clips.size} moments", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
    OutlinedButton(again) { Text("Analyze again") }
  }
  Text("Review moments · $n selected", color = Muted, fontWeight = FontWeight.Bold)
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton({ set(p.copy(clips = p.clips.map { it.copy(on = true) })) }, enabled = n < p.clips.size) { Text("Pilih semua") }
    OutlinedButton({ set(p.copy(clips = p.clips.map { it.copy(on = false) })) }, enabled = n > 0) { Text("Hapus pilihan") }
  }
  val total = maxOf(1, p.dur, p.clips.maxOfOrNull { it.e } ?: 1).toFloat()
  Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Text("0:00"); Text(hms(total.toInt())) }
  Canvas(Modifier.fillMaxWidth().height(36.dp).background(Surf, RoundedCornerShape(10.dp))) {
    p.clips.filter { it.on }.forEach { drawRect(Mint, Offset(size.width * it.s / total, 0f), Size(maxOf(4f, size.width * (it.e - it.s) / total), size.height)) }
  }
  p.clips.forEachIndexed { i, k ->
    Card(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, if (k.on) Mint else Edge)) { Column(Modifier.padding(12.dp)) {
      if (play == i) Stream(p, k)
      else if (p.thumb.isNotEmpty()) Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)).clickable { play = i }, Alignment.Center) {
        AsyncImage(p.thumb, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Icon(Icons.Filled.PlayCircle, "Putar", Modifier.size(56.dp), tint = Color.White)
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(k.on, { put(i, k.copy(on = it)) })
        Column(Modifier.weight(1f)) { Text(k.hook.ifBlank { "Moment ${i + 1}" }, fontWeight = FontWeight.Bold); Text("${hms(k.s)} – ${hms(k.e)} · ${k.e - k.s}s", color = Muted) }
        Text("${k.score}", color = Gold, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
      }
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
        OutlinedButton({ open = if (open == i) -1 else i }) { Text(if (open == i) "Selesai" else "Edit") }
        Button({ play = if (play == i) -1 else i }) { Text(if (play == i) "Tutup" else "Putar") }
      }
      if (open == i) {
        OutlinedTextField(k.hook, { put(i, k.copy(hook = it)) }, Modifier.fillMaxWidth(), label = { Text("Hook") })
        Row { listOf("Start −1" to k.copy(s = (k.s - 1).coerceAtLeast(0)), "Start +1" to k.copy(s = minOf(k.s + 1, k.e - 1)),
          "End −1" to k.copy(e = maxOf(k.e - 1, k.s + 1)), "End +1" to k.copy(e = if (p.dur > 0) minOf(k.e + 1, p.dur) else k.e + 1))
          .forEach { (t, v) -> TextButton({ put(i, v.copy(lines = emptyList())) }, contentPadding = PaddingValues(6.dp)) { Text(t) } } }
      }
    } }
  }
  Chips(listOf("1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360), p.q) { set(p.copy(q = it)) }
  Big("Take $n clips", n > 0, take)
}

@Composable fun EditorBar(title: String, back: () -> Unit, canUndo: Boolean, canRedo: Boolean, undo: () -> Unit, redo: () -> Unit, ready: Boolean, render: () -> Unit) =
  Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    IconButton(undo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
    IconButton(redo, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
    Button(render, enabled = ready) { Icon(Icons.Filled.Download, null); Text(" Render") }
  }
@Composable fun Tag(t: String, m: Modifier) =
  Text(t, m.background(Mint, CutCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
@Composable fun Tool(icon: ImageVector, name: String, on: Boolean, act: () -> Unit) = Column(Modifier.clickable(onClick = act), horizontalAlignment = Alignment.CenterHorizontally) {
  Box(Modifier.size(44.dp).background(if (on) Edge else Surf, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(icon, name) }
  Text(name, style = MaterialTheme.typography.labelMedium)
}
@Composable fun Knob(name: String, v: Float, range: ClosedFloatingPointRange<Float>, set: (Float) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
  Text(name, Modifier.width(96.dp), style = MaterialTheme.typography.labelLarge)
  Arrow("‹") { set((v - (range.endInclusive - range.start) / 100).coerceIn(range)) }
  Slider(v, set, Modifier.weight(1f), valueRange = range, colors = sliderColors())
  Arrow("›") { set((v + (range.endInclusive - range.start) / 100).coerceIn(range)) }
}
@Composable fun Guides(grid: Boolean, safe: Boolean) = Canvas(Modifier.fillMaxSize()) {
  if (safe) drawRect(Mint, Offset(size.width * .06f, size.height * .04f), Size(size.width * .88f, size.height * .92f),
    alpha = .6f, style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
  if (grid) for (i in 1..2) {
    drawLine(Color.White, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), alpha = .4f)
    drawLine(Color.White, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), alpha = .4f)
  }
}

@Composable fun Seg(items: List<String>, sel: Int, f: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
  items.forEachIndexed { i, n -> Box(Modifier.weight(1f).height(38.dp).clip(CutCornerShape(topStart = 12.dp, bottomEnd = 12.dp))
    .background(if (i == sel) Color(0xFFE60023) else Color(0xFF242424)).clickable { f(i) }, Alignment.Center) {
    Text(n, color = Color.White, fontWeight = FontWeight.Black, style = if (items.size > 6) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge, maxLines = 1) } }
}

/** Download status with elapsed time and bytes on disk, so a 0% stage still shows life. */
@Composable fun Loading(state: String, prefix: String, seconds: Int, cancel: () -> Unit) {
  val c = LocalContext.current
  var time by remember { mutableStateOf(0) }
  var bytes by remember { mutableStateOf(0L) }
  LaunchedEffect(prefix) { while (true) {
    bytes = c.cacheDir.listFiles()?.filter { it.name.startsWith(prefix) }?.sumOf { it.length() } ?: 0L
    kotlinx.coroutines.delay(1000); time++ } }
  val percent = Regex("(\\d+)%").find(state)?.groupValues?.get(1)?.toInt() ?: 0
  val step = when { state.startsWith("Updating") -> 0; state.startsWith("Downloading (") -> 1; state.startsWith("Downloading") -> 2; else -> 0 }
  Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
    Text("Getting your clip (${seconds}s)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
    listOf("Prepare downloader", "Connect to YouTube", "Download section").forEachIndexed { i, n ->
      Text((if (i < step) "✓  " else if (i == step) "▶  " else "•  ") + n, color = if (i <= step) MaterialTheme.colorScheme.onSurface else Muted) }
    if (percent > 0) LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth().height(10.dp))
    else LinearProgressIndicator(Modifier.fillMaxWidth().height(10.dp))
    Text("%s%.1f MB received · %d:%02d elapsed".format(if (percent > 0) "$percent% · " else "", bytes / 1_000_000f, time / 60, time % 60), color = Gold)
    Text(state, color = Muted, style = MaterialTheme.typography.bodySmall)
    OutlinedButton(cancel) { Text("Cancel") }
  } }
}

/** Small step button at each end of a slider, for fine adjustment. */
@Composable fun Arrow(glyph: String, step: () -> Unit) = androidx.compose.foundation.layout.Box(
  Modifier.size(28.dp, 40.dp).clickable(onClickLabel = if (glyph == "‹") "Kurangi" else "Tambah") { step() }, contentAlignment = Alignment.Center) {
  Text(glyph, style = MaterialTheme.typography.titleLarge)
}
