package com.clippersendiri.app
import android.content.*
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.*
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.work.*
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*

@Composable fun ColumnScope.Editor(p: Project, back: () -> Unit, set: (Project) -> Unit) {
  val c = LocalContext.current; val d = LocalDensity.current
  val now by rememberUpdatedState(p)
  val list = p.clips.filter { it.on }
  var sel by remember { mutableStateOf(0) }
  val clip = list[sel.coerceIn(0, list.lastIndex)]
  var bmp by remember { mutableStateOf<Bitmap?>(null) }
  var live by remember { mutableStateOf<ImageBitmap?>(null) }
  var path by remember { mutableStateOf("") }
  var state by remember { mutableStateOf("Preparing…") }
  var big by remember { mutableStateOf(false) }
  var part by remember { mutableStateOf(0) }
  var playing by remember { mutableStateOf(false) }
  var ready by remember { mutableStateOf(false) }
  var at by remember { mutableStateOf(0) }
  var tab by remember { mutableStateOf(0) }
  var top by remember { mutableStateOf(true) }
  var lock by remember { mutableStateOf(false) }
  val locked by rememberUpdatedState(lock)
  var grid by remember { mutableStateOf(false) }
  var safe by remember { mutableStateOf(true) }
  val hist = remember { mutableListOf<Project>() }
  var pos by remember { mutableStateOf(-1) }
  LaunchedEffect(p) { delay(400); if (p != hist.getOrNull(pos)) { while (hist.size > pos + 1) hist.removeAt(hist.lastIndex); hist.add(p); pos = hist.lastIndex } }

  val start = if (p.whole) clip.s * 1000 else 0
  val length = (clip.e - clip.s) * 1000
  val file = Engine.target(c, p, clip)
  val dlm = remember { WorkManager.getInstance(c) }
  val dl by remember(file) { dlm.getWorkInfosForUniqueWorkFlow(file.name) }.collectAsState(emptyList())
  var retry by remember { mutableStateOf(0) }
  LaunchedEffect(file, retry) { bmp = null; live = null; playing = false; ready = false; at = 0
    if (!p.local && file.length() == 0L) download(c, p, clip) }
  val info0 = dl.firstOrNull()
  LaunchedEffect(file, info0?.state, info0?.progress) {
    state = info0?.outputData?.getString("m") ?: info0?.progress?.getString("m") ?: "Preparing…"
    val f = if (p.local) java.io.File(p.url) else file
    if (bmp == null && f.length() > 0) { path = f.path; bmp = withContext(Dispatchers.IO) {
      val m = MediaMetadataRetriever().apply { setDataSource(f.path) }
      m.getFrameAtTime(start * 1000L).also { m.release() } } }
  }
  val still = bmp ?: return Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Header("Editor", back); Loading(state, "tmp_${file.nameWithoutExtension}", clip.e - clip.s) { dlm.cancelUniqueWork(file.name); YoutubeDL.getInstance().destroyProcessById("dl"); back() }
    Big("Kembali, unduhan tetap jalan") { back() }
    if (info0?.state == WorkInfo.State.FAILED) Big("Coba lagi") { retry++ }
    if (!p.whole && "403" in state) { Text("Download the full video, then cut it on the phone? This uses more data and storage.")
      Big("Download full video") { state = "Downloading full video…"; set(p.copy(full = true)) } }
  }
  val img = live ?: remember(still) { still.asImageBitmap() }
  val active = top || p.cam
  val cur = if (active) p.top else p.bot
  fun put(isTop: Boolean, v: Panel) = set(if (isTop) now.copy(top = v) else now.copy(bot = v))

  // The source player below feeds every frame into the 9:16 preview.
  val player = remember(path, start) { MediaPlayer() }
  DisposableEffect(player) { onDispose { ready = false; player.release() } }
  LaunchedEffect(player, playing) {
    while (playing && ready) {
      at = (player.currentPosition - start).coerceAtLeast(0)
      if (at >= length) player.seekTo(start.toLong(), MediaPlayer.SEEK_CLOSEST)
      delay(33)
    }
  }
  fun toggle() { if (ready) { if (playing) player.pause() else player.start(); playing = !playing } }

  val wm = remember { WorkManager.getInstance(c) }
  val jobs by remember { wm.getWorkInfosForUniqueWorkFlow("render") }.collectAsState(emptyList())
  val job = jobs.firstOrNull()
  val running = job != null && !job.state.isFinished
  EditorBar("Editor", back, pos > 0, pos < hist.lastIndex, { pos--; set(hist[pos]) }, { pos++; set(hist[pos]) }, !running) {
    if (playing) toggle()
    java.io.File(c.filesDir, "job.json").writeText(p.json())
    wm.cancelUniqueWork("preview"); wm.enqueueUniqueWork("render", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<RenderWorker>().build())
  }
  var info by remember { mutableStateOf(true) }
  LaunchedEffect(running) { if (!running) info = true }
  if (running) {
    val text = job?.progress?.getString("m") ?: "Preparing…"
    val percent = Regex("(\\d+)%").find(text)?.groupValues?.get(1)?.toInt() ?: 0
    val status: @Composable () -> Unit = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(text)
      if (percent > 0) LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth().height(10.dp))
      else LinearProgressIndicator(Modifier.fillMaxWidth().height(10.dp))
    } }
    if (info) AlertDialog({ info = false }, { TextButton({ info = false }) { Text("Hide") } },
      dismissButton = { TextButton({ wm.cancelUniqueWork("render"); YoutubeDL.getInstance().destroyProcessById("dl") }) { Text("Cancel render") } },
      title = { Text("Rendering clips") }, text = status)
    else Card(onClick = { info = true }, modifier = Modifier.fillMaxWidth()) { Box(Modifier.padding(12.dp)) { status() } }
  }
  val uris = if (running) null else job?.outputData?.getStringArray("uris")
  if (!running && uris == null) job?.outputData?.getString("m")?.let { Text(it) }
  val ow = p.fx.w; val oh = p.fx.h
  val ph = minOf(if (big) 420f else 260f, 230f * oh / ow); val pw = ph * ow / oh
  @Composable fun Pane(isTop: Boolean, h: Float) {
    val pn = momentPanel(p.fx, clip.s + at / 1000f, isTop, if (isTop) p.top else p.bot, playing)
    Canvas(Modifier.size(pw.dp, h.dp)
      .pointerInput(still, isTop) { detectTapGestures { top = isTop } }
      .pointerInput(still, isTop) { detectTransformGestures { _, pan, zoom, _ ->
        top = isTop
        val o = if (isTop) now.top else now.bot
        val z = (o.z * zoom).coerceIn(1f, 8f)
        val r = crop(still.width, still.height, size.width.toFloat() / size.height, o.copy(z = z))
        val dx = pan.x * r[2] / size.width * (if (o.flip) -1 else 1); val dy = pan.y * r[3] / size.height
        put(isTop, o.copy(z = z, x = (o.x - dx / maxOf(1, still.width - r[2])).coerceIn(0f, 1f), y = (o.y - dy / maxOf(1, still.height - r[3])).coerceIn(0f, 1f)))
      } }) {
      val r = crop(still.width, still.height, size.width / size.height, pn)
      scale(if (pn.flip) -1f else 1f, 1f) { drawImage(img, IntOffset(r[0], r[1]), IntSize(r[2], r[3]), dstSize = IntSize(size.width.toInt(), size.height.toInt()), colorFilter = previewTint) }
      if (!p.cam && isTop == top) drawRect(Color(0xFFE60023), style = Stroke(3.dp.toPx()))
    }
  }
  val x = p.fx
  fun fx(v: Fx) = set(now.copy(fx = v))
  fun change(v: Clip) = set(now.copy(clips = now.clips.map { if (it.s == v.s && it.e == v.e) v else it }))
  LaunchedEffect(clip.s, clip.e, p.subs) {
    if (p.subs && !p.local && clip.lines.isEmpty()) {
      val got = withContext(Dispatchers.IO) { Engine.lines(c, now, clip) }
      if (got.isNotEmpty()) change(now.clips.first { it.s == clip.s && it.e == clip.e }.copy(lines = got))
    }
  }
  fun seek(ms: Int) { at = ms.coerceIn(0, length); if (ready) player.seekTo((start + at).toLong(), MediaPlayer.SEEK_CLOSEST) }
  var wide by remember { mutableStateOf(false) }
  if (wide) FullScreen({ wide = false }) {
    val screen = LocalConfiguration.current
    val fh = minOf(screen.screenHeightDp - 140f, screen.screenWidthDp.toFloat() * oh / ow); val fw = fh * ow / oh
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
      Box(Modifier.size(fw.dp, fh.dp)) {
        Canvas(Modifier.fillMaxSize()) {
          val th = if (p.cam) size.height else size.height * p.ratio
          fun draw(pn: Panel, y: Float, h: Float) {
            val r = crop(still.width, still.height, size.width / h, pn)
            scale(if (pn.flip) -1f else 1f, 1f, Offset(size.width / 2, y + h / 2)) { drawImage(img, IntOffset(r[0], r[1]), IntSize(r[2], r[3]), IntOffset(0, y.toInt()), IntSize(size.width.toInt(), h.toInt()), colorFilter = previewTint) }
          }
          draw(momentPanel(p.fx, clip.s + at / 1000f, true, p.top, playing), 0f, th)
          if (!p.cam) draw(momentPanel(p.fx, clip.s + at / 1000f, false, p.bot, playing), th, size.height - th)
        }
        EffectPreview(p.fx, clip.s + at / 1000f)
        BorderPreview(p.fx, if (p.cam) null else p.ratio)
        Overlay(p, clip, clip.s + at / 1000.0, at < 3000, fw, fh) {}
      }
      Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ toggle() }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play") }
        Arrow("‹") { seek((at.toInt() - 100).coerceAtLeast(0)) }
        Slider(at.toFloat(), { seek(it.toInt()) }, Modifier.weight(1f), valueRange = 0f..maxOf(1, length).toFloat())
        Arrow("›") { seek((at.toInt() + 100).coerceAtMost(length.toInt())) }
        IconButton({ wide = false }) { Icon(Icons.Filled.FullscreenExit, "Tutup") }
      }
    }
  }
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val live2 = rememberFxLook(p.fx, clip, at / 1000f, length / 1000f, playing)
    Box(Modifier.size(pw.dp, ph.dp).clipToBounds()) {
     Box(Modifier.fillMaxSize().graphicsLayer { scaleX = live2.scale; scaleY = live2.scale; rotationZ = live2.turn; translationX = live2.dx * size.width }) {
      if (p.cam) Pane(true, ph) else Column { Pane(true, ph * p.ratio); Pane(false, ph * (1 - p.ratio)) }
      Guides(grid, safe)
      if (!p.cam) Box(Modifier.offset(y = (ph * p.ratio - 14).dp).size(pw.dp, 28.dp).pointerInput(Unit) {
        detectVerticalDragGestures { _, dy -> if (!locked) set(now.copy(ratio = (now.ratio + dy / with(d) { ph.dp.toPx() }).coerceIn(.2f, .7f))) }
      }) { Tag("═ ${(p.ratio * 100).toInt()}", Modifier.align(Alignment.CenterStart)) }
      EffectPreview(p.fx, clip.s + at / 1000f)
      BorderPreview(p.fx, if (p.cam) null else p.ratio)
      Overlay(p, clip, clip.s + at / 1000.0, at < 3000 || tab == 3, pw, ph, ::fx)
     }
     if (live2.veil > 0f) Box(Modifier.fillMaxSize().background(live2.color.copy(alpha = live2.veil)))
     IconButton({ wide = true }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Filled.Fullscreen, "Layar penuh", tint = Color.White) }
    }
    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
  Box(Modifier.fillMaxWidth().aspectRatio(still.width.toFloat() / still.height)) {
    key(player) { AndroidView({ ctx -> TextureView(ctx).apply {
      surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        var last = 0L
        override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) {
          runCatching {
            player.setSurface(Surface(t)); player.setDataSource(path)
            player.setOnPreparedListener { ready = true; it.seekTo(start.toLong(), MediaPlayer.SEEK_CLOSEST) }
            player.setOnCompletionListener { it.seekTo(start.toLong(), MediaPlayer.SEEK_CLOSEST); it.start() }
            player.prepareAsync()
          }
        }
        override fun onSurfaceTextureUpdated(t: SurfaceTexture) {
          val time = System.currentTimeMillis()
          if (time - last >= 40) { last = time; getBitmap(still.width, still.height)?.let { live = it.asImageBitmap() } }
        }
        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
        override fun onSurfaceTextureDestroyed(t: SurfaceTexture) = true
      }
    } }, Modifier.fillMaxSize()) }
    Canvas(Modifier.fillMaxSize()) {
      val th = oh * p.ratio
      val boxes = if (p.cam) listOf(Triple(p.top, ow.toFloat() / oh, Color(0xFFE60023)))
        else listOf(Triple(p.top, ow / th, Color(0xFFE60023)), Triple(p.bot, ow / (oh - th), Color(0xFFFACC15)))
      boxes.forEach { (pn, aspect, color) ->
        val r = crop(still.width, still.height, aspect, pn); val k = size.width / still.width
        drawRect(color, Offset(r[0] * k, r[1] * k), Size(r[2] * k, r[3] * k), style = Stroke(2.dp.toPx()))
      }
    }
  }

      Text("Sumber ${hms(clip.s)} – ${hms(clip.e)}", style = MaterialTheme.typography.labelMedium)
      TextButton({ big = !big }) { Text(if (big) "Perkecil preview" else "Perbesar preview") }
      if (list.size > 1) Column(Modifier.verticalScroll(rememberScrollState())) {
        list.indices.forEach { i -> FilterChip(i == sel, { sel = i }, { Text("Clip ${i + 1}") }) } }
    }
  }
  BgmPreview(p.fx, playing)
  Row(verticalAlignment = Alignment.CenterVertically) {
    FilledIconButton({ toggle() }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play") }
    Arrow("‹") { seek((at.toInt() - 100).coerceAtLeast(0)) }
    Slider(at.toFloat().coerceIn(0f, length.toFloat()), { seek(it.toInt()) }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0f..length.toFloat(), colors = sliderColors())
    Arrow("›") { seek((at.toInt() + 100).coerceAtMost(length.toInt())) }
    Text("%d:%02d".format(at / 60000, at / 1000 % 60))
    ResultPreview(p, clip)
    if (uris != null) {
      var menu by remember { mutableStateOf(false) }
      fun share(u: String) = c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, Uri.parse(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
      Box {
        IconButton({ if (uris.size == 1) share(uris[0]) else menu = true }) { Icon(Icons.Filled.Share, "Share") }
        DropdownMenu(menu, { menu = false }) { uris.forEachIndexed { i, u -> DropdownMenuItem({ Text("Share ${i + 1}") }, { menu = false; share(u) }) } }
      }
    }
  }
  Chips(listOf("Momen" to 7, "Crop" to 0, "Layout" to 1, "Subs" to 2, "Hook" to 3, "Brand" to 4, "Efek" to 5, "Border" to 6), tab) { tab = it; part = 0 }
  val parts = when (tab) { 2 -> listOf("Style", "Text", "Place"); 3 -> listOf("Text", "Voice", "Place"); else -> emptyList() }
  if (parts.isNotEmpty()) Seg(parts, part) { part = it }
  Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(key(tab, part) { rememberScrollState() }), Arrangement.spacedBy(8.dp)) {
    if (tab == 0) {
      if (!p.cam) Text("Ketuk preview untuk pilih facecam / gameplay", style = MaterialTheme.typography.labelMedium)
        Chips(listOf("Bottom-right" to (1f to 1f), "Bottom-left" to (0f to 1f), "Top-right" to (1f to 0f), "Top-left" to (0f to 0f), "Center" to (.5f to .5f)), cur.x to cur.y) {
          put(active, cur.copy(z = if (it.first == .5f) 1f else 3f, x = it.first, y = it.second)) }
        Knob("Left / right", cur.x, 0f..1f) { put(active, cur.copy(x = it)) }
        Knob("Up / down", cur.y, 0f..1f) { put(active, cur.copy(y = it)) }
        Knob("Zoom %.1f×".format(cur.z), cur.z, 1f..8f) { put(active, cur.copy(z = it)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton({ put(active, cur.copy(flip = !cur.flip)) }) { Text("Flip") }
          OutlinedButton({ put(active, Panel()) }) { Text("Reset") }
        }
    } else if (tab == 1) {
      Text("Output size")
      Chips(listOf("9:16" to 0, "4:5" to 1, "1:1" to 2, "16:9" to 3), x.aspect) { fx(x.copy(aspect = it)) }
      Chips(listOf("Split screen" to false, "Full screen" to true), p.cam) { set(p.copy(cam = it, top = if (it && p.top == Panel(3f, 1f, 1f)) Panel() else p.top)) }
      if (!p.cam) Chips(listOf("40 / 60" to .4f, "45 / 55" to .45f, "50 / 50" to .5f), p.ratio) { set(p.copy(ratio = it)) }
      Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        Tool(if (lock) Icons.Filled.Lock else Icons.Filled.LockOpen, "Lock ratio", lock) { lock = !lock }
        Tool(Icons.Filled.SwapVert, "Swap", false) { set(p.copy(top = p.bot, bot = p.top)) }
        Tool(Icons.Filled.GridView, "Grid", grid) { grid = !grid }
        Tool(Icons.Filled.CropFree, "Safe area", safe) { safe = !safe }
      }
    } else if (tab == 2) {
      if (part == 0) {
        Chips(fonts.mapIndexed { i, f -> f.first to i }, x.font) { fx(x.copy(font = it)) }
        Toggle("Burn subtitles", p.subs) { set(p.copy(subs = it)) }
        Toggle("Karaoke", x.kar) { fx(x.copy(kar = it)) }
        Chips(listOf("Clean" to 0, "TikTok Pop" to 1, "Neon" to 2), p.style) { set(p.copy(style = it)) }
      } else if (part == 1) {
        var wrong by remember { mutableStateOf("") }
        var right by remember { mutableStateOf("") }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(wrong, { wrong = it }, Modifier.weight(1f), singleLine = true, label = { Text("Wrong") })
          OutlinedTextField(right, { right = it }, Modifier.weight(1f), singleLine = true, label = { Text("Fix") })
          TextButton({ change(clip.copy(lines = clip.lines.map { it.copy(text = it.text.replace(wrong, right, true)) })) }, enabled = wrong.isNotBlank()) { Text("All") }
        }
        if (clip.lines.isEmpty()) Empty(Icons.Filled.Subtitles, "No captions loaded for this clip yet", "Captions appear here after they load.")
        clip.lines.forEachIndexed { i, l ->
          Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ seek(((l.s - clip.s) * 1000).toInt()) }) { val t = (l.s - clip.s).toInt().coerceAtLeast(0); Text("%d:%02d".format(t / 60, t % 60)) }
            OutlinedTextField(l.text, { v -> change(clip.copy(lines = clip.lines.toMutableList().also { it[i] = l.copy(text = v) })) }, Modifier.weight(1f))
          }
        }
      } else {
        Knob("Size", x.subSize, 50f..130f) { fx(x.copy(subSize = it)) }
        Knob("Height", x.subY, .05f..(.95f)) { fx(x.copy(subY = it)) }
        Knob("Sync %+.1fs".format(x.off), x.off, -2f..2f) { fx(x.copy(off = it)) }
      }
    } else if (tab == 3) {
      var tts by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
      var warn by remember { mutableStateOf("") }
      val scope = rememberCoroutineScope()
      DisposableEffect(Unit) { onDispose { tts?.shutdown() } }
      if (part == 0) {
        Chips(fonts.mapIndexed { i, f -> f.first to i }, x.font) { fx(x.copy(font = it)) }
        Toggle("Show hook", x.hookOn) { fx(x.copy(hookOn = it)) }
        OutlinedTextField(clip.hook, { change(clip.copy(hook = it)) }, Modifier.fillMaxWidth(), label = { Text("Hook text") })
      } else if (part == 1) {
        Toggle("Freeze video during hook", x.freeze) { fx(x.copy(freeze = it)) }
        Toggle("Read hook aloud (TTS)", x.tts) { fx(x.copy(tts = it)) }
        OutlinedButton({ scope.launch { try { val v = tts ?: voice(c).also { tts = it }; v.speak(clip.hook, 0, null, "test"); warn = "" } catch (e: Exception) { warn = e.message ?: "TTS failed" } } }) { Text("Test voice") }
        if (warn.isNotEmpty()) Text(warn)
      } else {
        Knob("Size", x.hookSize, 60f..160f) { fx(x.copy(hookSize = it)) }
        Knob("Height", x.hookY, .05f..(.95f)) { fx(x.copy(hookY = it)) }
      }
    } else if (tab == 7) {
      MomenSettings(x, p, clip, clip.s + at / 1000f) { fx(it) }
    } else if (tab == 6) {
      BorderSettings(x, !p.cam) { fx(it) }
    } else if (tab == 5) {
      val music = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u ->
        if (u != null) runCatching {
          val f = java.io.File(c.filesDir, "bgm_${System.currentTimeMillis()}")
          c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
          set(now.copy(fx = now.fx.copy(bgm = 5, bgmFile = f.path)))
        } }
      Text("Preset gaya"); Chips(presetNames.mapIndexed { i, s -> s to i }, -1) { set(preset(now, it)) }
      MyPresets(now, set)
      Toggle("Auto tracking wajah (Full screen)", x.track && p.cam) { on ->
        set(now.copy(cam = on || now.cam, top = if (on && now.top == Panel(3f, 1f, 1f)) Panel() else now.top, fx = now.fx.copy(track = on))) }
      Toggle("Potong otomatis bagian hening", x.cut) { fx(x.copy(cut = it)) }
      Text("Opsional. Terdengar di hasil render. Suasana terdeteksi: " + listOf("santai", "semangat", "dramatis", "lucu")[mood(clip)])
      Text("Sound effect"); Chips(sfxNames.mapIndexed { i, s -> s to i }, x.sfx) { fx(x.copy(sfx = it)) }
      Text("Transisi awal & akhir"); Chips(transNames.mapIndexed { i, s -> s to i }, x.trans) { fx(x.copy(trans = it)) }
      if (x.trans > 0) Knob("Durasi transisi (detik)", x.transDur, .2f..1.5f) { fx(x.copy(transDur = it)) }
      if (x.sfx > 0) Knob("Panjang sound effect (x)", x.sfxLen, .5f..2f) { fx(x.copy(sfxLen = it)) }
      Text("Backsound"); Chips(bgmNames.mapIndexed { i, s -> s to i }, x.bgm) { if (it == 5) music.launch("audio/*") else fx(x.copy(bgm = it)) }
      if (x.bgm > 0) Knob("Volume backsound", x.vol, .05f..1f) { fx(x.copy(vol = it)) }
      Toggle("Jedag jedug di awal", x.intro) { fx(x.copy(intro = it)) }
      Toggle("Jedag jedug di akhir", x.outro) { fx(x.copy(outro = it)) }
      if (x.intro || x.outro) {
        Knob("Pilih gambar", x.still, 0f..1f) { fx(x.copy(still = it)) }
        val shot by produceState<android.graphics.Bitmap?>(null, path, start, x.still) { value = withContext(Dispatchers.IO) { runCatching {
          val m = MediaMetadataRetriever().apply { setDataSource(path) }
          m.getFrameAtTime((start + (x.still * (clip.e - clip.s) * 1000).toLong()) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST).also { m.release() } }.getOrNull() } }
        shot?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.height(140.dp)) }
      }
    } else {
      val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u ->
        if (u != null) runCatching {
          val f = java.io.File(c.filesDir, "wm_${System.currentTimeMillis()}.png")
          c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
          set(now.copy(fx = now.fx.copy(wmImg = f.path)))
        } }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ pick.launch("image/*") }) { Text("Import image") }
        if (x.wmImg.isNotEmpty()) TextButton({ fx(x.copy(wmImg = "")) }) { Text("Remove") }
      }
      OutlinedTextField(x.wmText, { fx(x.copy(wmText = it)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Channel name") })
      Knob("Kiri / kanan", x.wmX, .04f..(.96f)) { fx(x.copy(wmX = it)) }
      Knob("Atas / bawah", x.wmY, .04f..(.96f)) { fx(x.copy(wmY = it)) }
      Knob("Image size", x.wmSize, .08f..(.5f)) { fx(x.copy(wmSize = it)) }
    }
  }
}

@Composable fun Toggle(name: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
  Text(name, Modifier.weight(1f)); Switch(on, set)
}

/** Hook, subtitle and watermark drawn over the 225 x 400 dp preview; drag to move. */
@Composable fun BoxScope.Overlay(p: Project, k: Clip, time: Double, hook: Boolean, pw: Float, ph: Float, set: (Fx) -> Unit) {
  val d = LocalDensity.current
  val x = p.fx; val now by rememberUpdatedState(x); val send by rememberUpdatedState(set)
  val w = with(d) { pw.dp.toPx() }; val h = with(d) { ph.dp.toPx() }
  fun size(px: Float) = with(d) { (px * pw / p.fx.w * .85f).dp.toSp() }
  fun at(px: Float, py: Float, move: (Float, Float) -> Unit) = Modifier.align(Alignment.TopStart)
    .layout { m, cons -> val q = m.measure(cons.copy(minWidth = 0, minHeight = 0))
      layout(0, 0) { q.place((px * w - q.width / 2).toInt(), (py * h - q.height / 2).toInt()) } }
    .pointerInput(pw, ph) { detectDragGestures { change, drag -> change.consume(); move(drag.x / w, drag.y / h) } }.padding(10.dp)
  fun snap(v: Float) = v.coerceIn(.04f, .96f)
  val look = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.createFromAsset(LocalContext.current.assets, "fonts/" + fonts[x.font].third)), fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, blurRadius = 8f))
  if (hook && x.hookOn && k.hook.isNotBlank()) Text(k.hook, at(.5f, x.hookY) { _, dy -> send(now.copy(hookY = snap(now.hookY + dy))) },
    color = Color(0xFFFACC15), fontSize = size(x.hookSize), lineHeight = size(x.hookSize * 1.15f), style = look)
  val line = k.lines.lastOrNull { time - x.off >= it.s && time - x.off < it.e }
  val words = (line?.text ?: "Subtitle").split(" ").filter { it.isNotBlank() }
  val active = line?.let { l -> if (words.size == l.at.size) l.at.indexOfLast { time - x.off >= it } else ((time - x.off - l.s) / (l.e - l.s) * words.size).toInt() } ?: 0
  if (p.subs) Text(buildAnnotatedString { words.forEachIndexed { i, word ->
      val t = (if (p.style == 1) word.uppercase() else word) + " "
      if (x.kar && i == active) withStyle(SpanStyle(color = if (p.style == 2) Color(0xFF22FF9A) else Color(0xFFFACC15), fontSize = size(x.subSize * 1.2f))) { append(t) } else append(t) } },
    at(.5f, x.subY) { _, dy -> send(now.copy(subY = snap(now.subY + dy))) }, color = Color.White, fontSize = size(x.subSize), style = look)
  val bmp = remember(x.wmImg) { if (x.wmImg.isEmpty()) null else android.graphics.BitmapFactory.decodeFile(x.wmImg)?.asImageBitmap() }
  val drag = { dx: Float, dy: Float -> send(now.copy(wmX = snap(now.wmX + dx), wmY = snap(now.wmY + dy))) }
  if (bmp != null) Image(bmp, null, at(x.wmX, x.wmY, drag).width((pw * x.wmSize).dp))
  if (x.wmText.isNotBlank()) Text(x.wmText, at(x.wmX, x.wmY + if (bmp == null) 0f else x.wmSize * .36f, drag), color = Color.White.copy(alpha = .75f), fontSize = size(44f), style = look)
}

@Composable fun sliderColors() = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outline)

class FxLook(val scale: Float = 1f, val turn: Float = 0f, val dx: Float = 0f, val veil: Float = 0f, val color: Color = Color.Black)

/** Light imitation of the render's transitions and jedag jedug; only while playing. */
@Composable fun rememberFxLook(x: Fx, k: Clip, t: Float, total: Float, playing: Boolean): FxLook {
  var now by remember { mutableStateOf(t) }
  val latest by rememberUpdatedState(t)
  val moving = playing && (x.trans > 0 || x.intro || x.outro)
  LaunchedEffect(moving, t) { if (moving) { val base = withFrameMillis { it }; while (true) withFrameMillis { now = latest + minOf(it - base, 100L) / 1000f } } }
  if (!moving) return FxLook()
  val trans = if (x.trans == 1) listOf(2, 3, 4, 2)[mood(k)] else x.trans
  val td = x.transDur
  val head = (1f - now / td).coerceIn(0f, 1f)
  val tail = (1f - (total - now) / td).coerceIn(0f, 1f)
  val edge = maxOf(head, tail)
  val beat = if ((x.intro && now < 2f) || (x.outro && now > total - 2f)) 0.18f * kotlin.math.exp(-10f * (now % 0.46875f)) else 0f
  return FxLook(
    scale = 1f + beat + when (trans) { 4 -> 0.3f * head; 11 -> 0.3f * tail; 9 -> 0.1f; else -> 0f },
    turn = if (trans == 10) head * td * 34f else 0f,
    dx = when (trans) { 8 -> head; 9 -> if (edge > 0f) 0.045f * kotlin.math.sin(now * 80f) else 0f; else -> 0f },
    veil = if (trans == 2 || trans == 3) edge else 0f,
    color = if (trans == 3) Color.White else Color.Black)
}

/** Plays the person's own backsound along with the preview. */
@Composable fun BgmPreview(x: Fx, playing: Boolean) {
  if (x.bgm != 5 || x.bgmFile.isEmpty()) return
  val mp = remember(x.bgmFile) { runCatching { MediaPlayer().apply { setDataSource(x.bgmFile); isLooping = true; prepare() } }.getOrNull() }
  DisposableEffect(mp) { onDispose { mp?.release() } }
  LaunchedEffect(mp, playing, x.vol) { mp?.setVolume(x.vol, x.vol); if (playing) mp?.start() else if (mp?.isPlaying == true) mp.pause() }
}
