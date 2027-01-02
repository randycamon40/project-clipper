package com.clippersendiri.app
import android.media.MediaMetadataRetriever
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import java.io.File
import java.util.Locale

private fun num(v: Double) = "%.2f".format(Locale.US, v)

/** FFmpeg x expression that follows one face. width = source width, crop = crop width. */
fun track(src: File, from: Double, len: Int, width: Int, crop: Int, fallback: Int, say: (Int) -> Unit): String {
  val reader = MediaMetadataRetriever().apply { setDataSource(src.path) }
  val detector = FaceDetection.getClient()
  var face: Float? = null
  var x: Int? = null
  val out = StringBuilder()
  try {
    val steps = len * 2
    for (i in 0 until steps) {
      say(i * 100 / maxOf(1, steps))
      val frame = reader.getFrameAtTime(((from + i * .5) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
      val small = android.graphics.Bitmap.createScaledBitmap(frame, 640, 640 * frame.height / frame.width, true)
      val found = Tasks.await(detector.process(InputImage.fromBitmap(small, 0)))
      // stay on the same person; the first pick is the largest face
      val last = face
      val best = (if (last == null) found.maxByOrNull { it.boundingBox.width() } else found.minByOrNull { Math.abs(it.boundingBox.exactCenterX() / 640 - last) }) ?: continue
      val center = best.boundingBox.exactCenterX() / 640
      face = center
      val want = (center * width - crop / 2).toInt().coerceIn(0, maxOf(0, width - crop))
      val old = x
      if (old == null) { x = want; out.append(want) }
      // dead zone so the camera does not shake
      else if (Math.abs(want - old) > crop * .12) { out.append("+(${want - old})*clip((t-${num(i * .5)})/0.4,0,1)"); x = want }
    }
  } finally { reader.release(); detector.close() }
  return out.toString().ifEmpty { "$fallback" }
}

/** Split screen facecam: follows the face inside the person's own crop r, keeping their framing and zoom.
 *  Returns FFmpeg x and y expressions; stays at r when no face is found. */
fun trackFace(src: File, from: Double, len: Int, width: Int, height: Int, r: IntArray, say: (Int) -> Unit): Pair<String, String> {
  val (startX, startY, cw, ch) = r
  val reader = MediaMetadataRetriever().apply { setDataSource(src.path) }
  val detector = FaceDetection.getClient()
  val outX = StringBuilder("$startX"); val outY = StringBuilder("$startY")
  var x = startX; var y = startY
  var lastX = startX + cw / 2f; var lastY = startY + ch / 2f
  var offX = 0f; var offY = 0f; var locked = false
  // search only around the facecam, so small faces are found and game characters are ignored
  val ww = minOf(width, cw * 3 / 2); val wh = minOf(height, ch * 3 / 2)
  try {
    val steps = len * 2
    for (i in 0 until steps) {
      say(i * 100 / maxOf(1, steps))
      val frame = reader.getFrameAtTime(((from + i * .5) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
      val left = (x + cw / 2 - ww / 2).coerceIn(0, width - ww); val up = (y + ch / 2 - wh / 2).coerceIn(0, height - wh)
      val part = android.graphics.Bitmap.createBitmap(frame, left, up, ww, wh)
      val small = android.graphics.Bitmap.createScaledBitmap(part, 640, maxOf(1, 640 * wh / ww), true)
      val scale = ww / 640f
      val faces = Tasks.await(detector.process(InputImage.fromBitmap(small, 0)))
        .map { left + it.boundingBox.exactCenterX() * scale to up + it.boundingBox.exactCenterY() * scale }
      val best = faces.minByOrNull { Math.hypot((it.first - lastX).toDouble(), (it.second - lastY).toDouble()) } ?: continue
      val (fx, fy) = best
      // the first face must be inside the chosen crop; later ones must be near the same person
      if (!locked) {
        if (fx < startX || fx > startX + cw || fy < startY || fy > startY + ch) continue
        offX = fx - startX; offY = fy - startY; locked = true
      } else if (Math.abs(fx - lastX) > cw * .6f || Math.abs(fy - lastY) > ch * .6f) continue
      lastX = fx; lastY = fy
      val wantX = (fx - offX).toInt().coerceIn(0, width - cw); val wantY = (fy - offY).toInt().coerceIn(0, height - ch)
      // dead zone so the camera does not shake
      if (Math.abs(wantX - x) > cw * .08) { outX.append("+(${wantX - x})*clip((t-${num(i * .5)})/0.4,0,1)"); x = wantX }
      if (Math.abs(wantY - y) > ch * .08) { outY.append("+(${wantY - y})*clip((t-${num(i * .5)})/0.4,0,1)"); y = wantY }
    }
  } finally { reader.release(); detector.close() }
  return outX.toString() to outY.toString()
}

/** Parts to keep, given FFmpeg silencedetect output. Silence before "after" (frozen hook) stays. */
fun keep(log: List<String>, total: Double, after: Double): List<Pair<Double, Double>> {
  fun values(key: String) = log.mapNotNull { Regex("$key: (-?[\\d.]+)").find(it)?.groupValues?.get(1)?.toDouble() }
  val starts = values("silence_start"); val ends = values("silence_end")
  val parts = mutableListOf<Pair<Double, Double>>(); var at = 0.0
  starts.forEachIndexed { i, s ->
    val a = maxOf(s, after) + .15; val b = ends.getOrElse(i) { total } - .15
    if (b - a > .3) { if (a > at) parts += at to a; at = b }
  }
  if (total - at > .1) parts += at to total
  return parts
}

/** Cuts silence from the finished clip. Returns the file and a function from old time to new time. */
fun tighten(clip: File, dir: File, total: Double, after: Double, run: (List<String>, Double, (String) -> Unit) -> Unit): Pair<File, (Double) -> Double> {
  val log = mutableListOf<String>()
  run(listOf("-i", clip.path, "-vn", "-af", "silencedetect=noise=-35dB:d=0.6", "-f", "null", "-"), total) { if ("silence_" in it) log += it }
  val parts = keep(log, total, after)
  val kept = parts.sumOf { it.second - it.first }
  if (parts.isEmpty() || total - kept < .3) return clip to { t -> t }
  val pick = parts.joinToString("+") { "between(t,${num(it.first)},${num(it.second)})" }
  val out = File(dir, "cut.mp4")
  run(listOf("-i", clip.path, "-vf", "fps=30,select='$pick',setpts=N/30/TB", "-af", "aselect='$pick',asetpts=N/SR/TB",
    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "160k", out.path), kept) {}
  return out to { t -> parts.sumOf { (minOf(t, it.second) - it.first).coerceAtLeast(0.0) } }
}

val presetNames = listOf("Reset", "Podcast", "Viral", "Gaming", "Sinematik")
/** One tap look: font, subtitle color/case and effects. Tracking and silence cut keep their own toggles. */
fun preset(p: Project, i: Int): Project {
  val x = p.fx.copy(font = 0, kar = true, subSize = 84f, sfx = 0, trans = 0, bgm = 0, intro = false, outro = false)
  return when (i) {
    1 -> p.copy(style = 0, subs = true, fx = x.copy(trans = 2))
    2 -> p.copy(style = 1, subs = true, fx = x.copy(font = 1, subSize = 100f, sfx = 1, trans = 3, bgm = 1, intro = true))
    3 -> p.copy(style = 2, subs = true, fx = x.copy(font = 2, sfx = 1, trans = 4, bgm = 3))
    4 -> p.copy(style = 0, subs = true, fx = x.copy(font = 3, subSize = 70f, kar = false, trans = 2, bgm = 4))
    else -> p.copy(style = 0, fx = x)
  }
}
