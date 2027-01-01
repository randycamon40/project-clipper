package com.clippersendiri.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class BRect(val x: Int, val y: Int, val w: Int, val h: Int, val rgb: Int, val a: Float = 1f)

private val colors = listOf("Putih" to 0xFFFFFF, "Merah" to 0xE60023, "Kuning" to 0xFFD60A, "Hijau" to 0x39FF14, "Biru" to 0x00C2FF, "Pink" to 0xFF2D95, "Ungu" to 0x9D4EDD, "Hitam" to 0x000000)
private val styles = listOf("Polos", "Ganda", "Putus-putus", "Titik", "Sudut", "Neon", "Sinema", "Selang-seling", "Polaroid")

/** One list of rectangles for both the render and the preview, in output pixels. split = height of the top panel. */
fun borderRects(x: Fx, split: Int?): List<BRect> {
  if (!x.bOn) return emptyList()
  val t = x.bW.toInt().coerceAtLeast(2)
  val c = colors[x.bColor.coerceIn(0, colors.lastIndex)].second
  val out = mutableListOf<BRect>()
  fun add(l: Int, u: Int, w: Int, h: Int, rgb: Int = c, a: Float = 1f) { if (w > 0 && h > 0) out += BRect(l, u, w, h, rgb, a) }
  /* a straight line, horizontal or vertical, drawn in the chosen style */
  fun line(l: Int, u: Int, len: Int, flat: Boolean) {
    fun seg(from: Int, n: Int, off: Int, thick: Int, rgb: Int = c, a: Float = 1f) =
      if (flat) add(l + from, u + off, n, thick, rgb, a) else add(l + off, u + from, thick, n, rgb, a)
    fun dashes(dash: Int, step: Int, rgb: Int = c, start: Int = 0) { for (i in start until len step step) seg(i, minOf(dash, len - i), 0, t, rgb) }
    when (x.bStyle) {
      1 -> { val k = maxOf(2, t / 3); seg(0, len, 0, k); seg(0, len, t - k, k) }
      2 -> maxOf(48, t * 4).let { dashes(it * 2 / 3, it) }
      3 -> dashes(t, maxOf(36, t * 2))
      7 -> maxOf(48, t * 3).let { dashes(it, it * 2); dashes(it, it * 2, if (c == 0xFFFFFF) 0x000000 else 0xFFFFFF, it) }
      else -> seg(0, len, 0, t)
    }
  }
  fun frame(u: Int, h: Int) {
    val w = x.w
    when (x.bStyle) {
      4 -> { val n = minOf(w, h) / 5
        for (l in listOf(0, w - n)) { add(l, u, n, t); add(l, u + h - t, n, t) }
        for (v in listOf(u, u + h - n)) { add(0, v, t, n); add(w - t, v, t, n) } }
      5 -> listOf(t * 3 to .18f, t * 2 to .35f, t to 1f).forEach { (k, a) ->
        add(0, u, w, k, c, a); add(0, u + h - k, w, k, c, a); add(0, u + k, k, h - 2 * k, c, a); add(w - k, u + k, k, h - 2 * k, c, a) }
      6 -> { add(0, u, w, t * 4); add(0, u + h - t * 4, w, t * 4) }
      8 -> { add(0, u, w, t); add(0, u + h - t * 5, w, t * 5); add(0, u, t, h); add(w - t, u, t, h) }
      else -> { line(0, u, w, true); line(0, u + h - t, w, true); line(0, u, h, false); line(w - t, u, h, false) }
    }
  }
  when {
    split == null || x.bWhere == 0 -> frame(0, x.h)
    x.bWhere == 1 -> { frame(0, split); frame(split, x.h - split) }
    else -> line(0, split - t / 2, x.w, true)
  }
  return out
}

@Composable fun BorderPreview(x: Fx, ratio: Float?) {
  val rects = remember(x, ratio) { borderRects(x, ratio?.let { (x.h * it).toInt() }) }
  Canvas(Modifier.fillMaxSize()) {
    val k = size.width / x.w
    rects.forEach { drawRect(Color(0xFF000000.toInt() or it.rgb).copy(alpha = it.a), Offset(it.x * k, it.y * k), Size(it.w * k, it.h * k)) }
  }
}

@Composable fun BorderSettings(x: Fx, split: Boolean, set: (Fx) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text("Border", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    Switch(x.bOn, { set(x.copy(bOn = it)) })
  }
  if (!x.bOn) return
  Text("Gaya", style = MaterialTheme.typography.labelLarge)
  Chips(styles.mapIndexed { i, s -> s to i }, x.bStyle) { set(x.copy(bStyle = it)) }
  Text("Warna", style = MaterialTheme.typography.labelLarge)
  Chips(colors.mapIndexed { i, s -> s.first to i }, x.bColor) { set(x.copy(bColor = it)) }
  Knob("Tebal", x.bW, 4f..48f) { set(x.copy(bW = it)) }
  if (split) {
    Text("Posisi (split screen)", style = MaterialTheme.typography.labelLarge)
    Chips(listOf("Bingkai luar" to 0, "Tiap panel" to 1, "Garis tengah" to 2), x.bWhere) { set(x.copy(bWhere = it)) }
  }
}
