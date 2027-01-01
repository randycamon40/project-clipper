package com.clippersendiri.app

import android.content.*
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

/** An effect file on the timeline. at and dur are seconds in the source video. */
data class Effect(val at: Float, val dur: Float, val name: String)

fun fileEffects(x: Fx): List<Effect> = x.efek.split('\n').mapNotNull { row ->
  val v = row.split('|')
  if (v.size < 3) null else Effect(v[0].toFloatOrNull() ?: return@mapNotNull null, v[1].toFloatOrNull() ?: 2f, v[2])
}
private fun Fx.withEffects(list: List<Effect>) = copy(efek = list.joinToString("\n") { "${it.at}|${it.dur}|${it.name}" })
private fun effectFile(c: Context, name: String) = File(File(c.filesDir, "efek").also { it.mkdirs() }, name)

/** Adds each effect to the filter graph, whose video so far ends in [m]. */
fun addEffects(c: Context, x: Fx, start: String, s: Int, e: Int): String {
  var graph = start
  fileEffects(x).filter { it.at < e && it.at + it.dur > s && effectFile(c, it.name).exists() }.forEachIndexed { i, fx ->
    val path = effectFile(c, fx.name).absolutePath
    val from = maxOf(0f, fx.at - s); val to = fx.at + fx.dur - s
    val on = "enable='between(t,$from,$to)'"
    val size = "scale=${x.w}:${x.h},setsar=1"
    graph = graph.replace("[m]", "[e$i]") + when (fx.name.substringAfterLast('.').lowercase()) {
      "cube" -> ";[e$i]lut3d=file='$path':$on[m]"
      "png" -> ";movie='$path',$size[f$i];[e$i][f$i]overlay=0:0:$on[m]"
      else -> ";movie='$path',$size,fps=30,setpts=PTS-STARTPTS,tpad=start_duration=$from:color=black,format=gbrp[f$i];" +
        "[e$i]format=gbrp[g$i];[g$i][f$i]blend=all_mode=screen:eof_action=pass:$on,format=yuv420p[m]"
    }
  }
  return graph
}

private fun listFolder(c: Context, tree: Uri): List<Pair<String, Uri>> = runCatching {
  val children = Docs.buildChildDocumentsUriUsingTree(tree, Docs.getTreeDocumentId(tree))
  val out = mutableListOf<Pair<String, Uri>>()
  c.contentResolver.query(children, arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
    while (it.moveToNext()) {
      val name = it.getString(1)
      if (name.substringAfterLast('.').lowercase() in listOf("cube", "png", "mp4")) out += name to Docs.buildDocumentUriUsingTree(tree, it.getString(0))
    }
  }
  out.sortedBy { it.first }
}.getOrDefault(emptyList())

@Composable fun EffectSettings(x: Fx, clip: Clip, time: Float, set: (Fx) -> Unit) {
  val c = LocalContext.current
  val scope = rememberCoroutineScope()
  val prefs = remember { c.getSharedPreferences("efek", 0) }
  var tree by remember { mutableStateOf(prefs.getString("tree", null)) }
  var note by remember { mutableStateOf("") }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
    if (u != null) {
      c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      prefs.edit().putString("tree", u.toString()).apply(); tree = u.toString()
    }
  }
  var files by remember { mutableStateOf(listOf<Pair<String, Uri>>()) }
  LaunchedEffect(tree) { files = tree?.let { withContext(Dispatchers.IO) { listFolder(c, Uri.parse(it)) } } ?: emptyList() }
  OutlinedButton({ pick.launch(null) }, Modifier.fillMaxWidth()) { Text(if (tree == null) "Pilih folder filter-efek" else "Ganti folder efek") }
  if (tree != null && files.isEmpty()) Text("Belum ada file .cube, .png, atau .mp4")
  Chips(files.map { it.first to it }, null) { (name, uri) ->
    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
    scope.launch {
      runCatching { withContext(Dispatchers.IO) { c.contentResolver.openInputStream(uri)!!.use { i -> effectFile(c, safe).outputStream().use { i.copyTo(it) } } } }
        .onSuccess { trialEffect = safe; note = "" }
        .onFailure { note = "File tidak bisa dibaca" }
    }
  }
  if (note.isNotEmpty()) Text(note)
  DisposableEffect(Unit) { onDispose { trialEffect = null } }
  trialEffect?.let { name ->
    Text("Mencoba: $name")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button({ set(x.withEffects(fileEffects(x) + Effect(time, 2f, name))); trialEffect = null }) { Text("Pakai") }
      OutlinedButton({ trialEffect = null }) { Text("Batal") }
    }
  }
  val all = fileEffects(x)
  all.forEachIndexed { i, f ->
    if (f.at >= clip.e || f.at + f.dur <= clip.s) return@forEachIndexed
    val from = (f.at - clip.s).toInt().coerceAtLeast(0)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text("${f.name} · %d:%02d".format(from / 60, from % 60), Modifier.weight(1f))
      TextButton({ set(x.withEffects(all.filterIndexed { j, _ -> j != i })) }) { Text("Hapus") }
    }
    Knob("Durasi %.1f".format(f.dur), f.dur, .5f..15f) { d -> set(x.withEffects(all.mapIndexed { j, o -> if (j == i) o.copy(dur = d) else o })) }
  }
}

var trialEffect by mutableStateOf<String?>(null)
var previewTint by mutableStateOf<ColorFilter?>(null)

/** Light stand-in for a .cube LUT: the closest straight-line colour matrix, so playback stays smooth. */
private fun tintOf(file: File): ColorFilter? = runCatching {
  var n = 0
  val rows = mutableListOf<FloatArray>()
  file.forEachLine { line ->
    val t = line.trim()
    if (t.startsWith("LUT_3D_SIZE")) n = t.split(Regex("\\s+"))[1].toInt()
    else { val v = t.split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }; if (v.size == 3) rows += v.toFloatArray() }
  }
  require(n > 1 && rows.size == n * n * n)
  val m = FloatArray(20).also { it[18] = 1f }
  for (out in 0..2) {
    val mean = rows.map { it[out] }.average().toFloat()
    var offset = mean
    for (input in 0..2) {
      var cov = 0f; var variance = 0f
      rows.forEachIndexed { i, row ->
        val step = when (input) { 0 -> i % n; 1 -> i / n % n; else -> i / (n * n) }
        val d = step / (n - 1f) - .5f
        cov += d * (row[out] - mean); variance += d * d
      }
      m[out * 5 + input] = cov / variance
      offset -= .5f * cov / variance
    }
    m[out * 5 + 4] = offset * 255f
  }
  ColorFilter.colorMatrix(ColorMatrix(m))
}.getOrNull()

@Composable fun BoxScope.EffectPreview(x: Fx, time: Float) {
  val c = LocalContext.current
  val trial = trialEffect
  val active = if (trial != null) listOf(Effect(time, 2f, trial)) else fileEffects(x).filter { time >= it.at && time <= it.at + it.dur }
  val cube = active.lastOrNull { it.name.endsWith(".cube", true) }?.name
  val tint = remember(cube) { cube?.let { tintOf(effectFile(c, it)) } }
  SideEffect { previewTint = tint }
  DisposableEffect(Unit) { onDispose { previewTint = null } }
  active.filter { !it.name.endsWith(".cube", true) }.forEach { e ->
    key(e.name, e.at) {
      val file = effectFile(c, e.name)
      if (e.name.endsWith(".png", true)) {
        val image = remember { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
        image?.let { Canvas(Modifier.matchParentSize()) { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt())) } }
      } else {
        val offset by rememberUpdatedState(((time - e.at) * 1000).toLong())
        val loop = trial != null
        val frame by produceState<ImageBitmap?>(null) {
          withContext(Dispatchers.IO) {
            val m = MediaMetadataRetriever()
            try {
              m.setDataSource(file.path)
              val length = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
              var clock = 0L; var shown = -1L
              while (isActive) {
                val at = if (loop && length > 0) clock % length else offset
                if (at != shown && at <= length) { shown = at
                  value = m.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 270, 480)?.asImageBitmap() }
                delay(80); clock += 120
              }
            } catch (err: Exception) { if (err is CancellationException) throw err } finally { m.release() }
          }
        }
        frame?.let { Canvas(Modifier.matchParentSize()) { drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()), blendMode = BlendMode.Screen) } }
      }
    }
  }
}
