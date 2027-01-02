package com.clippersendiri.app

/** A temporary pan/zoom. at and dur are seconds in the source video. */
data class Moment(val at: Float, val dur: Float, val top: Boolean, val panel: Panel, val enter: Int = 1, val exit: Int = 1)

val momentTrans = listOf("Tanpa", "Halus", "Rata", "Rem di akhir", "Ngebut di akhir", "Membal", "Memudar", "Kilat putih", "Kilat hitam",
  "Dari kiri", "Dari kanan", "Dari atas", "Dari bawah")

fun moments(x: Fx): List<Moment> = x.moments.split(';').mapNotNull { row ->
  val v = row.split(',').mapNotNull { it.toFloatOrNull() }
  if (v.size < 7) null else Moment(v[0], v[1], v[2] == 1f, Panel(v[3], v[4], v[5], v[6] == 1f), v.getOrNull(7)?.toInt() ?: 1, v.getOrNull(8)?.toInt() ?: 1)
}
fun Fx.with(list: List<Moment>) = copy(moments = list.joinToString(";") {
  "${it.at},${it.dur},${if (it.top) 1 else 0},${it.panel.z},${it.panel.x},${it.panel.y},${if (it.panel.flip) 1 else 0},${it.enter},${it.exit}" })

/** Seconds each transition takes. */
private const val EASE = .4f

private fun smooth(u: Float) = u * u * (3 - 2 * u)
/** How far the zoom has travelled (0..1) for types 1..5; the other types are at the target already. */
private fun curve(type: Int, u: Float) = when (type) {
  1 -> smooth(u); 2 -> u; 3 -> 1 - (1 - u) * (1 - u) * (1 - u); 4 -> u * u * u
  5 -> 1 + 2.70158f * (u - 1) * (u - 1) * (u - 1) + 1.70158f * (u - 1) * (u - 1)
  else -> 1f
}

fun Moment.follows(o: Moment) = top == o.top && Math.abs(o.at + o.dur - at) < .05f

/** A moment that starts where another ends slides on from there, without going back to the start position. */
fun chain(all: List<Moment>, m: Moment, base: Panel): Pair<Moment, Panel> {
  val before = all.firstOrNull { m.follows(it) }
  val next = all.any { it.follows(m) }
  return (if (next) m.copy(exit = 0) else m) to (before?.panel ?: base)
}

/** What one preview panel shows: panel on top of under, shifted by dx/dy panel sizes. */
class Shot(val panel: Panel, val under: Panel? = null, val alpha: Float = 1f, val dx: Float = 0f, val dy: Float = 0f, val veil: Float = 0f, val white: Boolean = false)

/** With animate = false (paused) the moment shows at once, so edits stay visible. */
fun momentShot(x: Fx, time: Float, top: Boolean, start: Panel, animate: Boolean): Shot {
  val all = moments(x)
  val found = all.filter { it.top == top && time >= it.at && time <= it.at + it.dur }.maxByOrNull { it.at } ?: return Shot(start)
  if (!animate) return Shot(found.panel)
  val (m, base) = chain(all, found, start)
  val t = minOf(EASE, m.dur / 2)
  val a = ((time - m.at) / t).coerceIn(0f, 1f); val b = ((m.at + m.dur - time) / t).coerceIn(0f, 1f)
  val k = curve(m.enter, a) * curve(m.exit, b)
  fun mix(p: Float, q: Float) = p + (q - p) * k
  val panel = Panel(mix(base.z, m.panel.z).coerceIn(1f, 8f), mix(base.x, m.panel.x).coerceIn(0f, 1f), mix(base.y, m.panel.y).coerceIn(0f, 1f), m.panel.flip)
  var alpha = 1f; var dx = 0f; var dy = 0f; var veil = 0f; var white = false
  for ((type, u) in listOf(m.enter to a, m.exit to b)) {
    val left = 1 - smooth(u)
    when (type) {
      6 -> alpha *= u
      7, 8 -> if (1 - u > veil) { veil = 1 - u; white = type == 7 }
      9 -> dx -= left
      10 -> dx += left
      11 -> dy -= left
      12 -> dy += left
    }
  }
  return Shot(panel, base, alpha, dx, dy, veil, white)
}

/** FFmpeg version: base and moment are the static filters, a and b their crop rects. Writes [p$i] of size w x h. */
fun momentGraph(i: Int, m: Moment, base: String, moment: String, a: IntArray, b: IntArray, w: Int, h: Int, start: Float): String {
  if (m.enter == 0 && m.exit == 0) return ";[0:v]$moment[p$i]"
  val t = minOf(EASE, m.dur / 2); val end = start + m.dur
  val inU = "clip((t-($start))/$t,0,1)"; val outU = "clip(($end-t)/$t,0,1)"
  fun sm(u: String) = "($u*$u*(3-2*$u))"
  fun curve(type: Int, u: String) = when (type) {
    1 -> sm(u); 2 -> u; 3 -> "(1-(1-$u)*(1-$u)*(1-$u))"; 4 -> "($u*$u*$u)"
    5 -> "(1+2.70158*($u-1)*($u-1)*($u-1)+1.70158*($u-1)*($u-1))"
    else -> "1"
  }
  val k = curve(m.enter, inU) + "*" + curve(m.exit, outU)
  fun mix(n: Int) = "(${a[n]}+(${b[n] - a[n]})*$k)"
  val x0 = minOf(a[0], b[0]); val y0 = minOf(a[1], b[1])
  val uw = maxOf(a[0] + a[2], b[0] + b[2]) - x0; val uh = maxOf(a[1] + a[3], b[1] + b[3]) - y0
  val rw = "min(${mix(2)},$uw)"; val s = "$w/$rw"
  val rx = "clip(${mix(0)}-$x0,0,$uw-$rw)"; val ry = "clip(${mix(1)}-$y0,0,$uh-${mix(3)})"
  var fades = ""
  for ((type, at, dir) in listOf(Triple(m.enter, start, "in"), Triple(m.exit, end - t, "out"))) {
    if (at < 0) continue
    val how = when (type) { 6 -> ":alpha=1"; 7 -> ":color=white"; 8 -> ":color=black"; else -> null } ?: continue
    fades += ",fade=t=$dir:st=$at:d=$t$how"
  }
  fun shift(less: Int, more: Int, size: Int): String {
    val parts = listOf(m.enter to inU, m.exit to outU).mapNotNull { (type, u) ->
      if (type == less) "-$size*(1-${sm(u)})" else if (type == more) "+$size*(1-${sm(u)})" else null }
    return "0" + parts.joinToString("")
  }
  return ";[0:v]$base[c$i];[0:v]$base[k$i];[0:v]crop=$uw:$uh:$x0:$y0,scale=w='ceil($uw*$s/2)*2':h='ceil($uh*$s/2)*2':eval=frame[s$i]" +
    ";[k$i][s$i]overlay=x='-($rx)*$s':y='-($ry)*$s':shortest=1" + (if (m.panel.flip) ",hflip" else "") + ",setsar=1,format=yuva420p$fades[z$i]" +
    ";[c$i][z$i]overlay=x='${shift(9, 10, w)}':y='${shift(11, 12, h)}':shortest=1[p$i]"
}
