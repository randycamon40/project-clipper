package com.clippersendiri.app

// Moment scoring, hook check and timeline cleanup, adapted from AutoClip (MIT, see assets/licenses).

const val SCORING = "\n\nWhen scoring each moment weigh: useful or new information, emotion or a strong opinion, a quotable or funny line people would share, " +
  "and a story that starts and ends completely. Start each moment on the sentence that hooks the viewer, not on greetings or filler. Keep the same output format."

private val HOOK = Regex("\\?|\\b(ternyata|kenapa|gimana|jangan|rahasia(nya)?|sebenarnya|padahal|parah|gila|anjir|sumpah|serius|never|actually|the truth|why|secret|biggest mistake)\\b|\\d+\\s*(%|juta|ribu|miliar|kali|million|percent)", RegexOption.IGNORE_CASE)
private val FILLER = Regex("^\\W*(halo|hai|oke|ok|jadi|nah|eee+|um+|so|hi|hello|welcome|balik lagi)\\b", RegexOption.IGNORE_CASE)

/** Points for the first three seconds of a clip. */
fun hookPoints(lines: List<Line>, start: Double): Int {
  val open = lines.filter { it.e > start && it.s < start + 3 }.joinToString(" ") { it.text }
  return (if (HOOK.containsMatchIn(open)) 8 else 0) - (if (FILLER.containsMatchIn(open)) 6 else 0)
}

/** Cuts on sentence edges, keeps a sane length, drops repeats and ranks by score plus hook. */
fun refine(clips: List<Clip>, lines: List<Line>, total: Int): List<Clip> {
  val end = if (total > 0) total else (lines.maxOfOrNull { it.e }?.toInt() ?: 86400)
  val out = mutableListOf<Clip>()
  clips.map { c ->
    var s = lines.map { it.s }.filter { Math.abs(it - c.s) <= 3 }.minByOrNull { Math.abs(it - c.s) }?.toInt() ?: c.s
    var e = lines.map { it.e }.filter { Math.abs(it - c.e) <= 3 }.minByOrNull { Math.abs(it - c.e) }?.let { Math.ceil(it).toInt() } ?: c.e
    s = s.coerceIn(0, maxOf(0, end - 1)); e = e.coerceIn(s + 1, maxOf(s + 1, end))
    if (e - s < 15) e = minOf(s + 15, maxOf(e, end))
    if (e - s > 180) e = s + 180
    c.copy(s = s, e = e, score = (c.score + hookPoints(lines, s.toDouble())).coerceIn(0, 100))
  }.sortedByDescending { it.score }.forEach { c ->
    // a repeat shares more than half of the shorter clip with a better one
    if (out.none { o -> minOf(o.e, c.e) - maxOf(o.s, c.s) > minOf(o.e - o.s, c.e - c.s) / 2 }) out.add(c)
  }
  return out
}

/** Used when the AI cannot be reached: the stretches with the densest talk and the best openings. */
fun pickLocally(lines: List<Line>, total: Int, count: Int = 5): List<Clip> {
  val found = lines.mapNotNull { first ->
    val inside = lines.filter { it.s >= first.s && it.e <= first.s + 45 }
    val last = inside.lastOrNull() ?: return@mapNotNull null
    val length = last.e - first.s
    if (length < 20) return@mapNotNull null
    val rate = inside.sumOf { wordsOf(it.text).size } / 45.0
    Clip(first.s.toInt(), Math.ceil(last.e).toInt(), "Tanpa AI: " + first.text.take(50), (30 + rate * 12).toInt().coerceIn(30, 70))
  }
  return refine(found, lines, total).take(count)
}
