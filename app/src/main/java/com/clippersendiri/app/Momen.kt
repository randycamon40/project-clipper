package com.clippersendiri.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*

fun DrawScope.drawShot(img: ImageBitmap, sw: Int, sh: Int, s: Shot, y: Float, h: Float, tint: ColorFilter?) = clipRect(0f, y, size.width, y + h) {
  fun one(p: Panel, ox: Float, oy: Float, a: Float) {
    val r = crop(sw, sh, size.width / h, p)
    scale(if (p.flip) -1f else 1f, 1f, Offset(size.width / 2 + ox, y + h / 2 + oy)) {
      drawImage(img, IntOffset(r[0], r[1]), IntSize(r[2], r[3]), IntOffset(ox.toInt(), (y + oy).toInt()), IntSize(size.width.toInt(), h.toInt()), alpha = a, colorFilter = tint) }
  }
  s.under?.let { one(it, 0f, 0f, 1f) }
  one(s.panel, s.dx * size.width, s.dy * h, s.alpha)
  if (s.veil > 0f) drawRect(if (s.white) Color.White else Color.Black, Offset(0f, y), Size(size.width, h), alpha = s.veil)
}

@Composable fun MomenSettings(x: Fx, p: Project, clip: Clip, time: Float, set: (Fx) -> Unit) {
  val all = moments(x)
  var open by remember { mutableStateOf(-1) }
  val end = clip.e.toFloat()
  /** Slides one panel from here on; the new position stays until it is stopped or the clip ends. */
  fun add(top: Boolean) {
    val current = all.filter { it.top == top && time >= it.at && time < it.at + it.dur }.maxByOrNull { it.at }
    val stop = minOf(all.filter { it.top == top && it.at > time }.minOfOrNull { it.at } ?: end, end)
    val replace = current != null && time - current.at < .2f
    val from = if (replace) current!!.at else time
    if (stop - from < .2f) return
    val base = if (top) p.top else p.bot
    val panel = current?.panel ?: base.copy(z = (base.z * 1.4f).coerceAtMost(8f))
    val kept = all.mapNotNull { if (it != current) it else if (replace) null else it.copy(dur = time - it.at) }
    open = kept.size
    set(x.with(kept + Moment(from, stop - from, top, panel)))
  }
  if (p.cam) Button({ add(true) }, Modifier.fillMaxWidth()) { Text("+ Geser di posisi ini") }
  else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    Button({ add(true) }, Modifier.weight(1f)) { Text("+ Geser facecam") }
    Button({ add(false) }, Modifier.weight(1f)) { Text("+ Geser gameplay") }
  }
  Text("Posisi bertahan sampai dihentikan. Majukan video, tekan Geser lagi untuk pindah ke posisi lain.", style = MaterialTheme.typography.labelMedium)
  all.withIndex().sortedBy { it.value.at }.forEach { (i, m) ->
    if (m.at >= clip.e || m.at + m.dur <= clip.s) return@forEach
    fun put(n: Moment) = set(x.with(all.mapIndexed { j, o -> if (j == i) n else o }))
    val start = (m.at - clip.s).toInt().coerceAtLeast(0)
    val who = if (p.cam) "Geser" else if (m.top) "Facecam" else "Gameplay"
    val long = if (m.at + m.dur >= end - .05f) "sampai akhir klip" else "%.1f dtk".format(m.dur)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text("$who %d:%02d · $long".format(start / 60, start % 60), Modifier.weight(1f))
      TextButton({ open = if (open == i) -1 else i }) { Text(if (open == i) "Tutup" else "Ubah") }
      TextButton({
        open = -1
        // the position before it stays on for the time the deleted one covered
        set(x.with(all.mapIndexedNotNull { j, o -> if (j == i) null else if (m.follows(o)) o.copy(dur = o.dur + m.dur) else o }))
      }) { Text("Hapus") }
    }
    if (open == i) {
      val max = (minOf(all.filter { it.top == m.top && it.at > m.at }.minOfOrNull { it.at } ?: end, end) - m.at).coerceAtLeast(.5f)
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ put(m.copy(dur = (time - m.at).coerceAtMost(max))) }, enabled = time - m.at >= .2f) { Text("Hentikan di sini") }
        OutlinedButton({ put(m.copy(dur = max)) }) { Text("Tahan terus") }
      }
      Knob("Zoom %.1f×".format(m.panel.z), m.panel.z, 1f..8f) { put(m.copy(panel = m.panel.copy(z = it))) }
      Knob("Kiri–kanan", m.panel.x, 0f..1f) { put(m.copy(panel = m.panel.copy(x = it))) }
      Knob("Atas–bawah", m.panel.y, 0f..1f) { put(m.copy(panel = m.panel.copy(y = it))) }
      if (max > .5f) Knob("Durasi %.1f dtk".format(m.dur), m.dur.coerceIn(.5f, max), .5f..max) { put(m.copy(dur = it)) }
      val names = momentTrans.mapIndexed { n, s -> s to n }
      Text("Transisi masuk"); Chips(names, m.enter) { put(m.copy(enter = it)) }
      Text("Transisi keluar"); Chips(names, m.exit) { put(m.copy(exit = it)) }
      TextButton({ set(x.with(all.map { it.copy(enter = m.enter, exit = m.exit) })) }) { Text("Pakai untuk semua momen") }
      Text("Putar video untuk melihat transisinya.", style = MaterialTheme.typography.labelMedium)
    }
  }
  EffectSettings(x, clip, time, set)
}
