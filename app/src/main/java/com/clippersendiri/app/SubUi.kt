package com.clippersendiri.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*

@Composable fun SubOptions(x: Fx, set: (Fx) -> Unit) {
  val colors = subColorNames.mapIndexed { i, n -> n to i }
  if (x.kar) { Text("Template animasi"); Chips(subTemplates.mapIndexed { i, n -> n to i }, x.karStyle) { set(x.copy(karStyle = it)) } }
  Text("Kata per baris"); Chips(listOf("Asli" to 0, "1" to 1, "2" to 2, "3" to 3, "4" to 4), x.perLine) { set(x.copy(perLine = it)) }
  Text("Warna teks"); Chips(colors, x.textColor) { set(x.copy(textColor = it)) }
  if (x.kar) { Text("Warna sorot / kotak"); Chips(colors, x.markColor) { set(x.copy(markColor = it)) } }
  Text("Tampilan persis templatenya ada di Pratinjau hasil (ikon film). Simpan kombinasi ini lewat preset.", style = MaterialTheme.typography.labelMedium)
}

/** Rough live imitation of the rendered template. */
fun subPreview(x: Fx, words: List<String>, i: Int, neon: Boolean, big: TextUnit): AnnotatedString = buildAnnotatedString {
  val mark = Color(0xFF000000 or markRgb(x, neon).toLong())
  words.forEachIndexed { n, w ->
    val on = x.kar && n == i
    if (x.kar && x.karStyle == 5 && n != i) return@forEachIndexed
    val style = when {
      x.kar && x.karStyle == 6 && n > i -> SpanStyle(color = Color.Transparent, shadow = Shadow(Color.Transparent))
      x.kar && x.karStyle == 7 && n <= i -> SpanStyle(color = mark)
      !on -> SpanStyle()
      x.karStyle == 1 -> SpanStyle(background = mark)
      x.karStyle == 2 -> SpanStyle(background = mark, textGeometricTransform = TextGeometricTransform(skewX = -.25f), fontSize = big)
      x.karStyle == 3 -> SpanStyle(background = mark, color = Color(0xFF101010))
      x.karStyle == 8 -> SpanStyle(shadow = Shadow(mark, blurRadius = 28f))
      x.karStyle == 9 -> SpanStyle(color = mark, textDecoration = TextDecoration.Underline)
      else -> SpanStyle(color = mark, fontSize = big)
    }
    withStyle(style) { append(w) }
    append(" ")
  }
}

/** One caption: its text, and on demand its timing, split and merge. */
@Composable fun LineEditor(clip: Clip, i: Int, change: (Clip) -> Unit, seek: (Int) -> Unit) {
  val l = clip.lines[i]
  var open by remember(i) { mutableStateOf(false) }
  fun put(list: List<Line>, count: Int = 1) = change(clip.copy(lines = clip.lines.take(i) + list + clip.lines.drop(i + count)))
  val t = (l.s - clip.s).toInt().coerceAtLeast(0)
  Column {
    Row(verticalAlignment = Alignment.CenterVertically) {
      TextButton({ seek(((l.s - clip.s) * 1000).toInt()) }) { Text("%d:%02d".format(t / 60, t % 60)) }
      OutlinedTextField(l.text, { put(listOf(retime(l, it))) }, Modifier.weight(1f))
      TextButton({ open = !open }) { Text(if (open) "Tutup" else "Atur") }
    }
    if (open) {
      listOf("Mulai" to true, "Selesai" to false).forEach { (name, start) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("$name %.1f".format((if (start) l.s else l.e) - clip.s), Modifier.weight(1f))
          listOf(-.1, .1).forEach { d -> TextButton({ put(listOf(shiftLine(l, if (start) d else 0.0, if (start) 0.0 else d))) }) { Text("%+.1f".format(d)) } }
        }
      }
      Row {
        TextButton({ put(splitLine(l)) }, enabled = wordsOf(l.text).size > 1) { Text("Pecah baris") }
        TextButton({ put(listOf(mergeLines(l, clip.lines[i + 1])), 2) }, enabled = i < clip.lines.lastIndex) { Text("Gabung bawah") }
        TextButton({ put(emptyList()) }) { Text("Hapus") }
      }
    }
  }
}
