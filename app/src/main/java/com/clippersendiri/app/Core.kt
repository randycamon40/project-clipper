package com.clippersendiri.app
import android.content.*
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import android.app.*
import android.content.pm.ServiceInfo
import androidx.work.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.util.Locale
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

data class Panel(val z: Float = 1f, val x: Float = .5f, val y: Float = .5f, val flip: Boolean = false)
data class Clip(val s: Int, val e: Int, val hook: String, val score: Int, val on: Boolean = true, val lines: List<Line> = emptyList())
/** One subtitle line; times are seconds in the source video, at = start of every word. */
data class Line(val s: Double, val e: Double, val text: String, val at: List<Double>)
data class Fx(val hookOn: Boolean = true, val freeze: Boolean = false, val tts: Boolean = false, val hookY: Float = .45f, val hookSize: Float = 100f,
  val subY: Float = .8f, val subSize: Float = 84f, val kar: Boolean = true, val off: Float = 0f, val wmImg: String = "", val wmText: String = "",
  val wmX: Float = .78f, val wmY: Float = .07f, val wmSize: Float = .2f, val aspect: Int = 0, val font: Int = 0,
  val sfx: Int = 0, val trans: Int = 0, val bgm: Int = 0, val bgmFile: String = "", val vol: Float = .25f,
  val intro: Boolean = false, val outro: Boolean = false, val still: Float = 0f, val track: Boolean = false, val cut: Boolean = false, val transDur: Float = .4f, val sfxLen: Float = 1f,
  val bOn: Boolean = false, val bStyle: Int = 0, val bW: Float = 14f, val bColor: Int = 0, val bWhere: Int = 0,
  val moments: String = "", val efek: String = "",
  val karStyle: Int = 0, val perLine: Int = 0, val textColor: Int = 0, val markColor: Int = 0) {
  val w get() = if (aspect == 3) 1920 else 1080
  val h get() = listOf(1920, 1350, 1080, 1080)[aspect.coerceIn(0, 3)] }
fun Fx.json() = JSONArray(listOf<Any>(hookOn, freeze, tts, hookY, hookSize, subY, subSize, kar, off, wmImg, wmText, wmX, wmY, wmSize, aspect, font, sfx, trans, bgm, bgmFile, vol, intro, outro, still, track, cut, transDur, sfxLen, bOn, bStyle, bW, bColor, bWhere, moments, efek, karStyle, perLine, textColor, markColor))
fun fx(a: JSONArray?) = if (a == null) Fx() else a.run { fun f(i: Int) = getDouble(i).toFloat()
  Fx(getBoolean(0), getBoolean(1), getBoolean(2), f(3), f(4), f(5), f(6), getBoolean(7), f(8), getString(9), getString(10), f(11), f(12), f(13), optInt(14), optInt(15),
  optInt(16), optInt(17), optInt(18), optString(19), optDouble(20, .25).toFloat(), optBoolean(21), optBoolean(22), optDouble(23, 0.0).toFloat(), optBoolean(24), optBoolean(25), optDouble(26, .4).toFloat(), optDouble(27, 1.0).toFloat(),
  optBoolean(28), optInt(29), optDouble(30, 14.0).toFloat(), optInt(31), optInt(32), optString(33), optString(34), optInt(35), optInt(36), optInt(37), optInt(38)) }
data class Project(val url: String = "", val title: String = "", val thumb: String = "", val dur: Int = 0, val local: Boolean = false,
  val clips: List<Clip> = emptyList(), val ratio: Float = .45f, val top: Panel = Panel(3f, 1f, 1f), val bot: Panel = Panel(),
  val cam: Boolean = false, val q: Int = 1080, val subs: Boolean = true, val style: Int = 0, val full: Boolean = false, val fx: Fx = Fx()) { val whole get() = local || full }

data class Found(val url: String, val title: String, val info: String, val thumb: String)

fun Panel.json() = JSONArray(listOf(z, x, y, flip))
fun panel(a: JSONArray) = Panel(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getBoolean(3))
fun Project.json() = JSONObject().put("url", url).put("title", title).put("thumb", thumb).put("dur", dur).put("local", local)
  .put("ratio", ratio).put("top", top.json()).put("bot", bot.json()).put("cam", cam).put("q", q).put("subs", subs).put("style", style).put("full", full).put("fx", fx.json())
  .put("clips", JSONArray(clips.map { JSONArray(listOf(it.s, it.e, it.hook, it.score, it.on, JSONArray(it.lines.map { l -> JSONArray(listOf(l.s, l.e, l.text, JSONArray(l.at))) }))) })).toString()
fun project(t: String): Project = JSONObject(t).run {
  val c = getJSONArray("clips")
  Project(getString("url"), getString("title"), getString("thumb"), getInt("dur"), getBoolean("local"),
    List(c.length()) { c.getJSONArray(it).run { val ls = optJSONArray(5) ?: JSONArray()
      Clip(getInt(0), getInt(1), getString(2), getInt(3), getBoolean(4), List(ls.length()) { n -> ls.getJSONArray(n).run { val at = getJSONArray(3); Line(getDouble(0), getDouble(1), getString(2), List(at.length()) { at.getDouble(it) }) } }) } },
    getDouble("ratio").toFloat(), panel(getJSONArray("top")), panel(getJSONArray("bot")), getBoolean("cam"), getInt("q"), getBoolean("subs"), optInt("style", 0), optBoolean("full"), fx(optJSONArray("fx")))
}

fun secs(t: String) = t.replace(" ", "").trim(':').split(":").fold(0) { a, b -> a * 60 + (b.toIntOrNull() ?: 0) }
fun friendly(m: String) = when {
  m.contains("403") || m.contains("ffmpeg exited") -> "YouTube blocked the section download (403)."
  m.contains("sign in", true) -> "YouTube refused this video. Tap Update yt-dlp, try mobile data or another video.\n\n" + (m.lines().lastOrNull { it.startsWith("ERROR") } ?: m).takeLast(300)
  m.contains("private", true) -> "This video is private."
  m.contains("resolve host", true) || m.contains("urlopen", true) -> "No internet connection."
  else -> (m.lines().lastOrNull { it.startsWith("ERROR") } ?: m).takeLast(200) }
fun hms(s: Int) = "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)

fun parse(text: String, dur: Int): List<Clip> {
  fun find(k: String, v: String, c: String) = Regex("$k[\"'\\s]*:\\s*[\"'“]?$v", RegexOption.IGNORE_CASE).find(c)?.groupValues?.get(1)
  val time = "([0-9][0-9: ]*)"
  var found = text.split("{").mapNotNull { c ->
    val s = find("start\\s*_?\\s*time", time, c); val e = find("end\\s*_?\\s*time", time, c)
    if (s == null || e == null) null else Clip(secs(s), secs(e), find("hook\\s*_?\\s*text", "([^\"”\\n}]*)", c) ?: "", find("score", "(\\d+)", c)?.toIntOrNull() ?: 0)
  }
  if (found.isEmpty()) found = Regex("(\\d+(?::\\d+)+)\\s*[-–]\\s*(\\d+(?::\\d+)+)").findAll(text)
    .map { Clip(secs(it.groupValues[1]), secs(it.groupValues[2]), "", 0) }.toList()
  val out = mutableListOf<Clip>()
  found.filter { it.s < it.e && (dur <= 0 || it.e <= dur) }.sortedByDescending { it.score }.forEach { c ->
    if (out.none { minOf(it.e, c.e) - maxOf(it.s, c.s) > (c.e - c.s) / 2 }) out += c
  }
  return out
}

/** left, top, width, height */
fun crop(w: Int, h: Int, aspect: Float, p: Panel): IntArray {
  var cw = minOf(w.toFloat(), h * aspect) / p.z
  var ch = cw / aspect
  val a = (cw.toInt() / 2 * 2).coerceAtLeast(2); val b = (ch.toInt() / 2 * 2).coerceAtLeast(2)
  return intArrayOf(((w - a) * p.x).toInt(), ((h - b) * p.y).toInt(), a, b)
}

object Engine {
  private var ready = false
  @Synchronized fun init(c: Context) { if (!ready) { YoutubeDL.getInstance().init(c); FFmpeg.getInstance().init(c); ready = true } }
  fun update(c: Context): String { init(c); YoutubeDL.getInstance().updateYoutubeDL(c, YoutubeDL.UpdateChannel.NIGHTLY); return YoutubeDL.getInstance().version(c) ?: "" }
  fun info(c: Context, url: String): Project = try { fetch(c, url) } catch (e: Exception) { runCatching { update(c) }; fetch(c, url) }
  private fun fetch(c: Context, url: String): Project { init(c)
    var last: Exception? = null
    // Try yt-dlp's default first, then other YouTube clients.
    for (client in listOf(null, "web_safari", "android_vr", "tv", "mweb")) {
      try {
        val r = ytReq(c, url)
        if (client != null) r.addOption("--extractor-args", "youtube:player_client=$client")
        val i = YoutubeDL.getInstance().getInfo(r)
        return Project(url, i.title ?: "Video", i.thumbnail ?: "", i.duration)
      } catch (e: Exception) { last = e }
    }
    throw last!! }
  fun search(c: Context, q: String): List<Found> { init(c)
    val out = YoutubeDL.getInstance().execute(ytReq(c, "ytsearch8:$q").addOption("--flat-playlist").addOption("--dump-json").addOption("--extractor-args", "youtubetab:approximate_date")).out
    return out.lines().filter { it.startsWith("{") }.map { val j = JSONObject(it); val id = j.getString("id")
      Found("https://youtu.be/$id", j.optString("title"), "${j.optString("channel")} · ${hms(j.optDouble("duration", 0.0).toInt())} · ${j.optLong("view_count")} views${age(j.optLong("timestamp")).let { if (it.isEmpty()) "" else " · $it" }}", "https://i.ytimg.com/vi/$id/mqdefault.jpg") }
  }
  @Synchronized fun section(c: Context, p: Project, k: Clip, say: (String) -> Unit): File {
    if (p.local) return File(p.url)
    init(c)
    val done = target(c, p, k)
    if (done.length() > 0) return done
    c.cacheDir.listFiles()?.filter { it.name.startsWith("tmp_") }?.forEach { it.delete() }
    val f = File(c.cacheDir, "tmp_" + done.name)
    fun get(client: String?) {
      val r = ytReq(c, p.url).addOption("-f", "bv*[height<=${p.q}][vcodec^=avc1]+ba[ext=m4a]/bv*[height<=${p.q}]+ba/b[height<=${p.q}]/b")
        .addOption("--merge-output-format", "mp4").addOption("--no-continue").addOption("--retries", "10").addOption("--fragment-retries", "10")
        .addOption("--downloader-args", "ffmpeg_i:-reconnect 1 -reconnect_streamed 1 -reconnect_delay_max 5").addOption("-o", f.absolutePath)
      if (!p.full) r.addOption("--download-sections", "*${k.s}-${k.e}").addOption("--force-keyframes-at-cuts")
      if (client != null) r.addOption("--extractor-args", "youtube:player_client=$client")
      if (!p.full) r.addOption("--downloader-args", "ffmpeg_o:-progress pipe:1")
      var done2 = 0
      YoutubeDL.getInstance().execute(r, "dl") { pc, _, line ->
        val t = Regex("out_time=(\\d+):(\\d+):(\\d+)").find(line)?.destructured
        if (p.full) done2 = pc.toInt().coerceIn(0, 99)
        else if (t != null) { val (h, m, s) = t; done2 = maxOf(done2, ((h.toInt() * 3600 + m.toInt() * 60 + s.toInt()) * 100 / maxOf(1, k.e - k.s)).coerceAtMost(99)) }
        say("Downloading $done2%") }
      check(intact(f, if (p.full) p.dur else k.e - k.s)) { "Download incomplete." }
    }
    var error: Exception? = null
    val prefs = c.getSharedPreferences("ytdlp", 0)
    var stale = ""
    if (System.currentTimeMillis() - prefs.getLong("updated", 0) > 86_400_000) {
      say("Updating yt-dlp…")
      runCatching { update(c) }.onSuccess { prefs.edit().putLong("updated", System.currentTimeMillis()).apply() }
        .onFailure { stale = " yt-dlp update failed, check your connection." }
    }
    // Each client returns different stream URLs; the last try uses a fresh nightly yt-dlp.
    for ((n, client) in listOf(null, "web_safari", "android_vr").withIndex()) {
      try {
        say("Downloading (try ${n + 1}/3)"); get(client); check(f.renameTo(done)); return done
      } catch (e: YoutubeDL.CanceledException) { throw e }
      catch (e: Exception) { error = e; f.delete() }
    }
    throw Exception(friendly(error?.message ?: "Download failed") + " (yt-dlp ${YoutubeDL.getInstance().version(c)})" + stale)
  }
  fun target(c: Context, p: Project, k: Clip) = File(c.cacheDir, if (p.full) "fa${p.url.hashCode()}_${p.q}.mp4" else "a${p.url.hashCode()}_${k.s}_${k.e}_${p.q}.mp4")
  private fun intact(f: File, sec: Int) = runCatching {
    val x = android.media.MediaExtractor(); x.setDataSource(f.path)
    val ok = (0 until x.trackCount).map { x.getTrackFormat(it) }.any { it.getString("mime")!!.startsWith("video/") && it.getLong("durationUs") / 1e6 >= sec - 2 }
    x.release(); ok }.getOrDefault(false)
  /** Small progressive stream URL, nothing is saved. */
  fun stream(c: Context, url: String): String { init(c)
    return YoutubeDL.getInstance().execute(ytReq(c, url).addOption("-f", "18/b[height<=360]/b[height<=480]/b").addOption("-g")).out.trim().lines().first() }
  /** Subtitle lines of one clip from YouTube captions (json3), with word timing. */
  @Volatile var captionError: String? = null
  fun lines(c: Context, p: Project, k: Clip): List<Line> = runCatching {
    init(c)
    val d = File(c.cacheDir, "s${p.url.hashCode()}").apply { mkdirs() }
    captionError = null
    if (d.listFiles().isNullOrEmpty()) try { YoutubeDL.getInstance().execute(ytReq(c, p.url).addOption("--skip-download")
      .addOption("--write-subs").addOption("--write-auto-subs").addOption("--sub-langs", "id-orig,id,en-orig")
      .addOption("--sub-format", "json3").addOption("-o", "${d.absolutePath}/s")) } catch (e: Exception) { captionError = e.message; throw e }
    val f = d.listFiles()!!.minByOrNull { if (".id" in it.name) 0 else 1 }!!
    val ev = JSONObject(f.readText()).getJSONArray("events")
    val words = mutableListOf<Pair<Double, String>>()
    for (i in 0 until ev.length()) {
      val e = ev.getJSONObject(i); val sg = e.optJSONArray("segs") ?: continue
      val start = e.getLong("tStartMs") / 1000.0; val len = e.optLong("dDurationMs", 2000) / 1000.0
      for (n in 0 until sg.length()) {
        val g = sg.getJSONObject(n)
        val parts = g.optString("utf8").split(Regex("\\s+")).filter { it.isNotBlank() }
        parts.forEachIndexed { m, w -> words += (start + g.optLong("tOffsetMs") / 1000.0 + if (parts.size > 1) len * m / parts.size else 0.0) to w }
      }
    }
    val w = words.sortedBy { it.first }.filter { it.first >= k.s && it.first < k.e }
    val out = mutableListOf<MutableList<Pair<Double, String>>>()
    w.forEach { x -> val last = out.lastOrNull()
      if (last == null || last.size >= 3 || x.first - last.last().first > 1.0 || last.last().second.last() in ".?!") out += mutableListOf(x) else last += x }
    out.mapIndexed { i, l -> val end = minOf(l.last().first + 1.2, out.getOrNull(i + 1)?.first()?.first ?: k.e.toDouble())
      Line(l.first().first, end, l.joinToString(" ") { it.second }, l.map { it.first }) }
  }.getOrDefault(emptyList())
}

suspend fun voice(c: Context): TextToSpeech {
  val ready = CompletableDeferred<Int>()
  val tts = TextToSpeech(c) { ready.complete(it) }
  if (withTimeout(10_000) { ready.await() } != TextToSpeech.SUCCESS || tts.setLanguage(Locale("id", "ID")) < TextToSpeech.LANG_AVAILABLE) {
    tts.shutdown(); throw Exception("Install an Indonesian voice in Android Text-to-speech settings.") }
  return tts
}
private suspend fun speakToFile(c: Context, text: String, f: File) {
  val tts = voice(c); val done = CompletableDeferred<Boolean>()
  try {
    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
      override fun onStart(id: String?) {}
      override fun onDone(id: String?) { done.complete(true) }
      @Deprecated("Deprecated in Java") override fun onError(id: String?) { done.complete(false) }
    })
    f.delete(); tts.synthesizeToFile(text, null, f, "hook")
    check(withTimeout(30_000) { done.await() } && f.length() > 0) { "Text-to-speech failed." }
  } finally { tts.shutdown() }
}

class RenderWorker(private val c: Context, args: WorkerParameters) : CoroutineWorker(c, args) {
  private fun notice(t: String): ForegroundInfo {
    c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("r", "Render", NotificationManager.IMPORTANCE_LOW))
    val n = Notification.Builder(c, "r").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("KlipKat").setContentText(t).setOnlyAlertOnce(true).setOngoing(true)
      .setProgress(100, percent(t), false).setSubText("${percent(t)}%").build()
    return ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
  }
  private var shown = ""
  private val preview = inputData.getBoolean("preview", false)
  private val dir = File(c.cacheDir, if (preview) "pv" else "r").apply { mkdirs() }
  private fun say(t: String) {
    if (t == shown) return
    shown = t
    setProgressAsync(workDataOf("m" to t))
    c.getSystemService(NotificationManager::class.java).notify(1, notice(t).notification)
  }
  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    try {
      setForeground(notice("Rendering clips"))
      Engine.init(c)
      val p = project(File(c.filesDir, if (preview) "preview.json" else "job.json").readText())
      val list = p.clips.filter { it.on }
      val uris = list.mapIndexed { i, k -> render(p, if (p.subs && !p.local && k.lines.isEmpty()) k.copy(lines = Engine.lines(c, p, k)) else k, "${i + 1}/${list.size}") }
      // Remember which project made each video, for "Edit ulang" in History.
      if (!preview) c.getSharedPreferences("origin", 0).edit().also { e -> uris.forEach { e.putString(it.toString(), p.url) } }.apply()
      if (!preview) finished(c, "Render selesai"); Result.success(workDataOf("m" to "Saved to Movies/KlipKat/output", "uris" to uris.toTypedArray()))
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { Result.failure(workDataOf("m" to (e.message ?: "Render failed").takeLast(400))) }
  }
  private fun ass(p: Project, k: Clip, hold: Double, show: Double): File {
    val x = p.fx
    fun t(s: Double) = "%d:%02d:%05.2f".format(Locale.US, (s / 3600).toInt(), (s / 60).toInt() % 60, s % 60)
    fun clean(s: String) = s.replace("{", "(").replace("}", ")").replace("\\", "/").replace("\n", " ")
    fun pos(px: Float, py: Float) = "{\\pos(${(px * x.w).toInt()},${(py * x.h).toInt()})}"
    val b = StringBuilder("[Script Info]\nPlayResX: ${x.w}\nPlayResY: ${x.h}\nWrapStyle: 0\n[V4+ Styles]\n" +
      "Format: Name,Fontname,Fontsize,PrimaryColour,OutlineColour,Bold,BorderStyle,Outline,Alignment,MarginL,MarginR,MarginV\n" +
      "Style: C,${fonts[x.font].second},${x.subSize.toInt()},&H00${bgr(textRgb(x))},&H00000000,1,1,7,5,60,60,0\n" +
      "Style: B,${fonts[x.font].second},${x.subSize.toInt()},&H00FFFFFF,&H00000000,1,3,14,5,60,60,0\n" +
      "Style: H,${fonts[x.font].second},${x.hookSize.toInt()},&H0015CCFA,&H00000000,1,1,10,5,60,60,0\n" +
      "Style: W,Poppins,44,&H40FFFFFF,&H80000000,1,1,3,5,20,20,0\n[Events]\nFormat: Layer,Start,End,Style,Text\n")
    fun add(a: Double, z: Double, style: String, text: String, layer: Int = 0) { if (z > a) b.append("Dialogue: $layer,${t(a)},${t(z)},$style,$text\n") }
    val total = hold + (k.e - k.s)
    if (x.hookOn && k.hook.isNotBlank()) add(0.0, show, "H", pos(.5f, x.hookY) + clean(k.hook))
    if (x.wmText.isNotBlank()) add(0.0, total, "W", pos(x.wmX, x.wmY + if (x.wmImg.isEmpty()) 0f else x.wmSize * .36f) + clean(x.wmText))
    if (p.subs) chunk(k.lines, x.perLine).forEach { l ->
      fun time(v: Double) = (v - k.s + x.off).coerceIn(0.0, (k.e - k.s).toDouble()) + hold
      val words = clean(if (p.style == 1) l.text.uppercase() else l.text).split(" ").filter { it.isNotBlank() }
      if (!x.kar) add(time(l.s), time(l.e), "C", pos(.5f, x.subY) + words.joinToString(" "))
      else words.indices.forEach { i ->
        val t = starts(l.copy(text = words.joinToString(" ")))
        val from = if (i == 0) l.s else t[i]
        subEvents(x, words, i, p.style == 2) { dx, dy -> "{\\pos(${(.5f * x.w).toInt() + dx},${(x.subY * x.h).toInt() + dy})}" }
          .forEach { (layer, style, text) -> add(time(from), time(if (i == words.lastIndex) l.e else t[i + 1]), style, text, layer) }
      }
    }
    return File(dir, "c.ass").apply { writeText(b.toString()) }
  }
  private suspend fun render(p: Project, k: Clip, n: String): String {
    val src = Engine.section(c, p, k) { say("Clip $n: $it") }
    val m = MediaMetadataRetriever().apply { setDataSource(src.path) }
    val f = m.getFrameAtTime(0)!!
    val sound = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"; m.release()
    fun part(pn: Panel, h: Int): String { val r = crop(f.width, f.height, p.fx.w.toFloat() / h, pn)
      return "crop=${r[2]}:${r[3]}:${r[0]}:${r[1]},scale=${p.fx.w}:$h,setsar=1" + if (pn.flip) ",hflip" else "" }
    val x = p.fx; val len = k.e - k.s
    val hooked = x.hookOn && k.hook.isNotBlank()
    var spoken = 0.0
    val talk = if (hooked && x.tts) File(dir, "tts.wav").also { w ->
      say("Clip $n: creating hook voice"); speakToFile(c, k.hook, w)
      val r = MediaMetadataRetriever().apply { setDataSource(w.path) }
      spoken = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0; r.release() } else null
    val hold = if (hooked && x.freeze) (if (talk != null) spoken + .3 else 3.0) else 0.0
    val image = x.wmImg.takeIf { it.isNotEmpty() && File(it).exists() }
    val th = (x.h * p.ratio / 2).toInt() * 2
    val main = if (p.cam && x.track) {
      val r = crop(f.width, f.height, x.w.toFloat() / x.h, p.top)
      val follow = track(src, if (p.whole) k.s.toDouble() else 0.0, len, f.width, r[2], r[0]) { say("Clip $n: tracking wajah $it%") }
      part(p.top, x.h).replace("crop=${r[2]}:${r[3]}:${r[0]}:${r[1]}", "crop=${r[2]}:${r[3]}:x='$follow':y=${r[1]}")
    } else ""
    val face = if (!p.cam && x.track) {
      val r = crop(f.width, f.height, x.w.toFloat() / th, p.top)
      val (fx, fy) = trackFace(src, if (p.whole) k.s.toDouble() else 0.0, len, f.width, f.height, r) { say("Clip $n: tracking wajah $it%") }
      part(p.top, th).replace("crop=${r[2]}:${r[3]}:${r[0]}:${r[1]}", "crop=${r[2]}:${r[3]}:x='$fx':y='$fy'")
    } else if (p.cam) "" else part(p.top, th)
    var graph = if (p.cam) "[0:v]${if (x.track) main else part(p.top, x.h)}[m]"
      else "[0:v]split[a][b];[a]$face[t];[b]${part(p.bot, x.h - th)}[u];[t][u]vstack[m]"
    // Timed pan/zoom: overlay a differently cropped panel while each moment lasts.
    moments(x).filter { it.at < k.e && it.at + it.dur > k.s && (it.top || !p.cam) }.sortedBy { it.at }.forEachIndexed { i, raw ->
      val (mo, base) = chain(moments(x), raw, if (raw.top) p.top else p.bot)
      val h = if (p.cam) x.h else if (mo.top) th else x.h - th
      val from = maxOf(0f, mo.at - k.s); val to = mo.at + mo.dur - k.s
      val y = if (p.cam || mo.top) 0 else th
      fun rect(pn: Panel) = crop(f.width, f.height, x.w.toFloat() / h, pn)
      graph = graph.replace("[m]", "[n$i]") + momentGraph(i, mo, part(base, h), part(mo.panel, h), rect(base), rect(mo.panel), x.w, h, mo.at - k.s) +
        ";[n$i][p$i]overlay=0:$y:shortest=1:enable='between(t,$from,$to)'[m]"
    }
    graph = addEffects(c, x, graph, k.s, k.e)
    var last0 = "[m]"
    if (image != null) {
      val w = (x.w * x.wmSize).toInt() / 2 * 2
      graph += ";[${if (talk != null) 2 else 1}:v]scale=$w:-2[i];[m][i]overlay=${(x.wmX * x.w).toInt()}-w/2:${(x.wmY * x.h).toInt()}-h/2[w]"
      last0 = "[w]"
    }
    val wait = if (hold > 0) "tpad=start_mode=clone:start_duration=$hold," else ""
    val frame = borderRects(x, if (p.cam) null else th).joinToString("") { "drawbox=x=${it.x}:y=${it.y}:w=${it.w}:h=${it.h}:color=0x%06X@${it.a}:t=fill,".format(it.rgb) }
    graph += ";$last0$wait${frame}subtitles=${ass(p, k, hold, if (hold > 0) hold else maxOf(3.0, spoken)).path}:fontsdir=${fontDir(c).path}[v]"
    val same = "aresample=48000,aformat=channel_layouts=stereo"
    graph += if (sound) ";[0:a]loudnorm=I=-14:TP=-1.5,$same[ca]" else ";anullsrc=r=48000:cl=stereo,atrim=0:$len[ca]"
    graph += when {
      talk != null && hold > 0 -> ";[1:a]$same,apad,atrim=0:$hold[h];[h][ca]concat=n=2:v=0:a=1[a]"
      talk != null -> ";[1:a]$same[h];[ca][h]amix=inputs=2:duration=first:normalize=0[a]"
      hold > 0 -> ";[ca]adelay=${(hold * 1000).toInt()}:all=1[a]"
      else -> ";[ca]anull[a]"
    }
    val out = File(dir, "out.mp4")
    val cmd = mutableListOf(c.applicationInfo.nativeLibraryDir + "/libffmpeg.so", "-y", "-nostdin")
    if (p.whole) cmd += listOf("-ss", "${k.s}", "-t", "$len")
    cmd += listOf("-i", src.path)
    if (talk != null) cmd += listOf("-i", talk.path)
    if (image != null) cmd += listOf("-i", image)
    cmd += listOf("-filter_complex", graph, "-map", "[v]", "-map", "[a]",
      "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-fpsmax", "60",
      "-c:a", "aac", "-b:a", "160k", "-ar", "48000", "-movflags", "+faststart", out.path)
    val base = File(c.noBackupFilesDir, "youtubedl-android/packages")
    fun exec(cmd: List<String>, seconds: Double, each: (String) -> Unit = {}) {
    val proc = ProcessBuilder(if (preview) cmd.map { if (it == "veryfast") "ultrafast" else it } else cmd).redirectErrorStream(true)
      .apply { environment()["LD_LIBRARY_PATH"] = "$base/ffmpeg/usr/lib:$base/python/usr/lib" }.start()
    var last = ""
    try {
      proc.inputStream.bufferedReader().forEachLine { line -> last = line; each(line)
        if (isStopped) proc.destroy()
        Regex("time=([\\d:]+)").find(line)?.let { say("Clip $n: rendering ${(secs(it.groupValues[1]) * 100 / seconds).toInt().coerceAtMost(100)}%") } }
      check(proc.waitFor() == 0) { "FFmpeg: $last" }
    } finally { proc.destroy() }
    }
    exec(cmd, len + hold)
    var total = len + hold
    var shift: (Double) -> Double = { it }
    var base2 = out
    if (x.cut && sound) {
      say("Clip $n: potong hening")
      val (file, map) = tighten(out, dir, total, hold) { args, seconds, each -> exec(cmd.take(3) + args, seconds, each) }
      base2 = file; shift = map; total = map(total)
    }
    val done = effects(x, k, hold, total, shift, base2, dir) { args, seconds -> say("Clip $n: efek"); exec(cmd.take(3) + args, seconds) }
    if (preview) { done.copyTo(File(c.cacheDir, "preview.mp4"), true); dir.deleteRecursively(); return "" }
    val v = ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, "clip_${System.currentTimeMillis()}.mp4")
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/KlipKat/output") }
    val uri = c.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
    c.contentResolver.openOutputStream(uri)!!.use { o -> done.inputStream().use { it.copyTo(o) } }
    listOf("out.mp4", "fx.mp4", "final.mp4", "cut.mp4", "still.png").forEach { File(dir, it).delete() }
    return uri.toString()
  }
}

fun cookieFile(c: Context) = File(c.filesDir, "cookies.txt")
/** Every yt-dlp request goes through here so imported cookies are always used. */
fun ytReq(c: Context, url: String) = YoutubeDLRequest(url).also { r ->
  cookieFile(c).let { if (it.exists()) r.addOption("--cookies", it.absolutePath) }
}
