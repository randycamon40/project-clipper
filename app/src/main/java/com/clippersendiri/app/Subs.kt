package com.clippersendiri.app

val subTemplates = listOf("Klasik", "Kotak Biru", "Merah Pemberontak", "Stabilo", "Pop Membal", "Satu Kata", "Muncul per Kata", "Isi Warna", "Neon", "Garis Bawah", "Getar")
val subColorNames = listOf("Bawaan", "Putih", "Kuning", "Merah", "Biru", "Hijau", "Ungu", "Hitam")
private val subRgb = listOf(0, 0xFFFFFF, 0xFACC15, 0xE60023, 0x1D6BFF, 0x22FF9A, 0x9B4DFF, 0x101010)

fun textRgb(x: Fx) = if (x.textColor in 1..7) subRgb[x.textColor] else 0xFFFFFF
/** Colour of the active word or its box. */
fun markRgb(x: Fx, neonStyle: Boolean) = if (x.markColor in 1..7) subRgb[x.markColor] else when (x.karStyle) {
  1 -> 0x1D6BFF; 2 -> 0xE60023; else -> if (neonStyle) 0x22FF9A else 0xFACC15 }
/** ASS colours are written blue, green, red. */
fun bgr(rgb: Int) = "%02X%02X%02X".format(rgb and 255, rgb shr 8 and 255, rgb shr 16 and 255)

fun wordsOf(s: String) = s.split(' ', '\n').filter { it.isNotBlank() }
private fun even(l: Line, n: Int) = List(n) { l.s + (l.e - l.s) * it / n }
/** Start time of every word. */
fun starts(l: Line): List<Double> { val n = wordsOf(l.text).size; return if (l.at.size == n) l.at else even(l, n) }

/** New text for a line, keeping the spoken time of every word that stayed or was corrected. */
fun retime(l: Line, text: String): Line {
  fun key(w: String) = w.lowercase().filter { it.isLetterOrDigit() }
  val a = wordsOf(l.text); val b = wordsOf(text); val t = starts(l)
  val len = Array(a.size + 1) { IntArray(b.size + 1) }
  for (i in a.indices.reversed()) for (j in b.indices.reversed())
    len[i][j] = if (key(a[i]) == key(b[j])) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
  val out = arrayOfNulls<Double>(b.size)
  var i = 0; var j = 0; var gapA = 0; var gapB = 0
  // words between two unchanged ones: same count means corrections, otherwise share the time
  fun fill(endA: Int, endB: Int) {
    val count = endB - gapB
    if (count <= 0) return
    if (endA - gapA == count) for (n in 0 until count) out[gapB + n] = t[gapA + n]
    else {
      val from = if (gapA < a.size && endA > gapA) t[gapA] else if (gapB > 0) out[gapB - 1]!! else l.s
      val to = if (endA < a.size) t[endA] else l.e
      val first = if (endA > gapA || gapB == 0) 0 else 1
      for (n in 0 until count) out[gapB + n] = from + (to - from) * (n + first) / (count + first)
    }
  }
  while (i < a.size && j < b.size) {
    if (key(a[i]) == key(b[j])) { fill(i, j); out[j] = t[i]; i++; j++; gapA = i; gapB = j }
    else if (len[i + 1][j] >= len[i][j + 1]) i++ else j++
  }
  fill(a.size, b.size)
  return l.copy(text = text, at = out.map { it!! })
}

/** Shows at most n words at a time (0 = as detected). The saved lines are not changed. */
fun chunk(lines: List<Line>, n: Int): List<Line> = if (n <= 0) lines else lines.flatMap { l ->
  val w = wordsOf(l.text); val t = starts(l)
  w.indices.step(n).map { i -> val end = minOf(i + n, w.size)
    Line(if (i == 0) l.s else t[i], if (end == w.size) l.e else t[end], w.subList(i, end).joinToString(" "), t.subList(i, end)) }
}

fun splitLine(l: Line): List<Line> { val n = wordsOf(l.text).size; return if (n < 2) listOf(l) else chunk(listOf(l), (n + 1) / 2) }
fun mergeLines(a: Line, b: Line) = Line(a.s, b.e, "${a.text.trim()} ${b.text.trim()}", starts(a) + starts(b))
fun shiftLine(l: Line, ds: Double, de: Double): Line {
  val s = (l.s + ds).coerceIn(0.0, l.e - .2); val e = maxOf(l.e + de, s + .2)
  return l.copy(s = s, e = e, at = starts(l).mapIndexed { i, v -> if (i == 0 && ds != 0.0) s else v.coerceIn(s, e) })
}

/** ASS events (layer, style C or B, text) while word i is spoken. pos(dx, dy) places the line. */
fun subEvents(x: Fx, words: List<String>, i: Int, neonStyle: Boolean, pos: (Int, Int) -> String): List<Triple<Int, String, String>> {
  val mark = "&H${bgr(markRgb(x, neonStyle))}&"; val plain = "&H${bgr(textRgb(x))}&"
  fun line(extra: String, word: (Int, String) -> String) = pos(0, 0) + extra + words.mapIndexed(word).joinToString(" ")
  fun only(on: String, off: String = "{\\r}", extra: String = "") = listOf(Triple(2, "C", line(extra) { n, w -> if (n == i) "$on$w$off" else w }))
  /** A box behind the active word: the same line, invisible except that word's box. */
  fun box(layer: Int, dx: Int, colour: String, tags: String, scale: String) =
    Triple(layer, "B", pos(dx, dx) + "{\\1a&HFF&\\3a&HFF&\\3c$colour$tags}" +
      words.mapIndexed { n, w -> if (n == i) "{\\3a&H00&$scale}$w{\\3a&HFF&\\fscx100\\fscy100}" else w }.joinToString(" "))
  fun boxed(under: String, tags: String, textOn: String, scale: String) = listOf(box(0, 7, under, tags, scale), box(1, 0, mark, tags, scale),
    Triple(2, "C", line("{$tags}") { n, w -> if (n == i) "{$textOn$scale}$w{\\c$plain\\bord7\\fscx100\\fscy100}" else w }))
  return when (x.karStyle) {
    1 -> boxed("&HF0E040&", "", "", "\\fscx108\\fscy108")
    2 -> boxed("&HFFFFFF&", "\\frz4\\fax-0.18", "", "\\fscx115\\fscy115")
    3 -> boxed("&H000000&", "", "\\c&H101010&\\bord0", "")
    4 -> only("{\\c$mark\\fscx155\\fscy155\\t(0,150,\\fscx115\\fscy115)}")
    5 -> listOf(Triple(2, "C", pos(0, 0) + "{\\c$mark\\fscx120\\fscy120\\t(0,120,\\fscx165\\fscy165)}" + words[i]))
    6 -> listOf(Triple(2, "C", line("") { n, w -> if (n > i) "{\\alpha&HFF&}$w{\\alpha&H00&}" else if (n == i) "{\\c$mark}$w{\\c$plain}" else w }))
    7 -> listOf(Triple(2, "C", line("") { n, w -> if (n <= i) "{\\c$mark}$w{\\c$plain}" else w }))
    8 -> only("{\\3c$mark\\bord14\\blur9}")
    9 -> only("{\\u1\\c$mark}")
    10 -> only("{\\c$mark\\fscx135\\fscy135\\t(0,60,\\fscx100)\\t(60,120,\\fscx130)\\t(120,180,\\fscx115\\fscy115)}")
    else -> only("{\\c$mark\\fscx120\\fscy120}", "{\\c$plain\\fscx100\\fscy100}")
  }
}
