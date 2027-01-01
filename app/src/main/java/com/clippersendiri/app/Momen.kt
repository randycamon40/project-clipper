package com.clippersendiri.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** A temporary pan/zoom. at and dur are seconds in the source video. */
data class Moment(val at: Float, val dur: Float, val top: Boolean, val panel: Panel)

fun moments(x: Fx): List<Moment> = x.moments.split(';').mapNotNull { row ->
  val v = row.split(',').mapNotNull { it.toFloatOrNull() }
  if (v.size < 7) null else Moment(v[0], v[1], v[2] == 1f, Panel(v[3], v[4], v[5], v[6] == 1f))
}
private fun Fx.with(list: List<Moment>) = copy(moments = list.joinToString(";") {
  "${it.at},${it.dur},${if (it.top) 1 else 0},${it.panel.z},${it.panel.x},${it.panel.y},${if (it.panel.flip) 1 else 0}" })

fun momentPanel(x: Fx, time: Float, top: Boolean): Panel? =
  moments(x).lastOrNull { it.top == top && time >= it.at && time <= it.at + it.dur }?.panel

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
    }
  }
  EffectSettings(x, clip, time, set)
}
