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
  Button({
    val base = p.top
    open = all.size
    set(x.with(all + Moment(time, 3f, true, base.copy(z = (base.z * 1.4f).coerceAtMost(8f)))))
  }, Modifier.fillMaxWidth()) { Text("+ Tambah momen di posisi ini") }
  Text("Setelah momen selesai, layar kembali ke posisi awal.", style = MaterialTheme.typography.labelMedium)
  all.forEachIndexed { i, m ->
    if (m.at >= clip.e || m.at + m.dur <= clip.s) return@forEachIndexed
    fun put(n: Moment) = set(x.with(all.mapIndexed { j, o -> if (j == i) n else o }))
    val from = (m.at - clip.s).toInt().coerceAtLeast(0)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Text("Zoom/geser %d:%02d · %.1f dtk".format(from / 60, from % 60, m.dur), Modifier.weight(1f))
      TextButton({ open = if (open == i) -1 else i }) { Text(if (open == i) "Tutup" else "Ubah") }
      TextButton({ open = -1; set(x.with(all.filterIndexed { j, _ -> j != i })) }) { Text("Hapus") }
    }
    if (open == i) {
      if (!p.cam) Chips(listOf("Facecam" to true, "Gameplay" to false), m.top) { t ->
        val base = if (t) p.top else p.bot
        put(m.copy(top = t, panel = base.copy(z = (base.z * 1.4f).coerceAtMost(8f)))) }
      Knob("Zoom %.1f×".format(m.panel.z), m.panel.z, 1f..8f) { put(m.copy(panel = m.panel.copy(z = it))) }
      Knob("Kiri–kanan", m.panel.x, 0f..1f) { put(m.copy(panel = m.panel.copy(x = it))) }
      Knob("Atas–bawah", m.panel.y, 0f..1f) { put(m.copy(panel = m.panel.copy(y = it))) }
      Knob("Durasi", m.dur, .5f..15f) { put(m.copy(dur = it)) }
      val names = momentTrans.mapIndexed { n, s -> s to n }
      Text("Transisi masuk"); Chips(names, m.enter) { put(m.copy(enter = it)) }
      Text("Transisi keluar"); Chips(names, m.exit) { put(m.copy(exit = it)) }
      TextButton({ set(x.with(all.map { it.copy(enter = m.enter, exit = m.exit) })) }) { Text("Pakai untuk semua momen") }
      Text("Putar video untuk melihat transisinya.", style = MaterialTheme.typography.labelMedium)
    }
  }
  EffectSettings(x, clip, time, set)
}
