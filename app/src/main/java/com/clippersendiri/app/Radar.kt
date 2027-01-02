package com.clippersendiri.app
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.yausername.youtubedl_android.*
import kotlinx.coroutines.*
import org.json.*

data class Video(val id: String, val title: String, val channel: String, val dur: Int, val time: Long, val views: Long, val measured: Double)

fun videoId(url: String) = Regex("(?:v=|youtu\\.be/|shorts/|live/)([\\w-]{11})").find(url)?.groupValues?.get(1)
fun perHour(v: Video, now: Long) = v.views / maxOf(1.0, (now - v.time) / 3600.0)
fun median(x: List<Double>): Double { val s = x.sorted(); return if (s.isEmpty()) 0.0 else (s[(s.size - 1) / 2] + s[s.size / 2]) / 2 }

private fun radar(c: Context) = c.getSharedPreferences("radar", 0)

private fun addChannel(c: Context, input: String) {
  Engine.init(c)
  val t = input.trim()
  val base = when {
    t.startsWith("http") -> t.substringBefore('?').trimEnd('/').removeSuffix("/videos").removeSuffix("/streams").removeSuffix("/shorts").removeSuffix("/featured")
    t.startsWith("UC") && t.length == 24 -> "https://www.youtube.com/channel/$t"
    else -> "https://www.youtube.com/@${t.removePrefix("@")}"
  }
  val j = JSONObject(YoutubeDL.getInstance().execute(ytReq(c, "$base/videos")
    .addOption("--flat-playlist").addOption("--playlist-end", 1).addOption("--dump-single-json")).out)
  val id = j.getString("channel_id")
  val pics = j.optJSONArray("thumbnails") ?: JSONArray()
  val avatar = (0 until pics.length()).map { pics.getJSONObject(it) }.firstOrNull { it.optString("id") == "avatar_uncropped" }?.optString("url") ?: ""
  radar(c).edit().putString("ch_$id", JSONObject().put("name", j.optString("channel", t)).put("avatar", avatar).toString()).apply()
}

/** Reads uploads of the last 14 days and updates the view snapshots. */
private fun scan(c: Context, channel: String) {
  Engine.init(c)
  val now = System.currentTimeMillis() / 1000
  val out = try {
    YoutubeDL.getInstance().execute(ytReq(c, "https://www.youtube.com/channel/$channel/videos")
      .addOption("--dump-json").addOption("--skip-download").addOption("--ignore-errors").addOption("--lazy-playlist")
      .addOption("--playlist-end", 40).addOption("--break-match-filters", "timestamp>=?${now - 14 * 86400}")).out
  } catch (e: YoutubeDLException) {
    // yt-dlp exits with an error code when even the newest video is older than the limit
    if (e.message?.contains("ERROR") == true) throw e else ""
  }
  val prefs = radar(c); val edit = prefs.edit()
  val list = JSONArray()
  out.lines().filter { it.startsWith("{") }.map { JSONObject(it) }.forEach { j ->
    val id = j.getString("id"); val time = j.optLong("timestamp"); val views = j.optLong("view_count", -1)
    if (time < now - 14 * 86400 || views < 0) return@forEach
    val old = prefs.getString("snap_$id", null)?.let { JSONArray(it) }
    var measured = old?.optDouble(2, -1.0) ?: -1.0
    if (old == null || now - old.getLong(0) >= 1800) {
      if (old != null) measured = maxOf(0L, views - old.getLong(1)) * 3600.0 / (now - old.getLong(0))
      edit.putString("snap_$id", JSONArray().put(now).put(views).put(measured).toString())
    }
    list.put(JSONArray().put(id).put(j.optString("title")).put(j.optString("channel")).put(j.optInt("duration")).put(time).put(views).put(measured))
  }
  edit.putString("list_$channel", list.toString()).putLong("at_$channel", now).apply()
}

private fun videos(c: Context, channel: String): List<Video> {
  val a = JSONArray(radar(c).getString("list_$channel", "[]"))
  return List(a.length()) { a.getJSONArray(it).run { Video(getString(0), getString(1), getString(2), getInt(3), getLong(4), getLong(5), getDouble(6)) } }
}

fun Modifier.grid() = drawBehind {
  val step = 32.dp.toPx(); val line = Color(0x14E60023)
  var x = 0f; while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height)); x += step }
  var y = 0f; while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y)); y += step }
}

@Composable fun Radar(open: (String) -> Unit) {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  var input by remember { mutableStateOf("") }
  var note by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var version by remember { mutableStateOf(0) }
  var channel by remember { mutableStateOf<String?>(null) }
  var compare by remember { mutableStateOf(false) }
  var picked by remember { mutableStateOf(listOf<String>()) }
  var delete by remember { mutableStateOf<String?>(null) }
  var find by remember { mutableStateOf("") }
  var order by remember { mutableStateOf(0) }
  val board = androidx.compose.ui.platform.LocalClipboardManager.current
  fun run(label: String, f: () -> Unit) { scope.launch { busy = true; note = label
    try { withContext(Dispatchers.IO) { f() }; note = "" } catch (e: Exception) { note = friendly(e.message ?: "Failed") }
    version++; busy = false } }
  SideEffect { headerNote = if (busy) note else "" }
  DisposableEffect(Unit) { onDispose { headerNote = "" } }
  val channels = remember(version) { radar(c).all.filterKeys { it.startsWith("ch_") }.map { it.key.drop(3) to JSONObject(it.value as String) } }
  val clipped = remember { c.getSharedPreferences("draft", 0).all.values.mapNotNull { v -> runCatching { project(v as String) }.getOrNull() }
    .filter { it.clips.isNotEmpty() }.mapNotNull { videoId(it.url) }.toSet() }

  Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
    OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("@handle, channel link, or ID") },
      trailingIcon = { TextButton({ val typed = input; input = ""; run("Finding channel…") { addChannel(c, typed) } }, enabled = input.isNotBlank() && !busy) { Text("Add") } })
    if (channels.size > 1) OutlinedButton({ run("Memperbarui semua channel…") { channels.forEach { scan(c, it.first) } } }, enabled = !busy) { Text("Refresh semua channel") }
    if (channels.isEmpty() && !busy) Empty(Icons.Filled.TrackChanges, "No channels yet", "Add a @handle or channel link above.")
    channels.forEach { (id, j) ->
      Card(onClick = { if (!busy) { channel = id; picked = emptyList(); if (!radar(c).contains("list_$id")) run("Reading uploads, this can take a minute…") { scan(c, id) } } },
        modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, if (id == channel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
          AsyncImage(j.optString("avatar"), null, Modifier.size(40.dp).clip(CircleShape))
          Text(j.optString("name"), Modifier.weight(1f).padding(horizontal = 10.dp), fontWeight = FontWeight.Bold)
          IconButton({ delete = id }, enabled = !busy) { Icon(Icons.Filled.Delete, "Delete") }
        }
      }
    }
    if (!busy && note.isNotEmpty()) Text(note, color = Color(0xFFFACC15))
    channel?.let { id ->
      val now = radar(c).getLong("at_$id", System.currentTimeMillis() / 1000)
      val list = remember(id, version) { videos(c, id) }
      val mid = median(list.map { perHour(it, now) })
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ run("Refreshing…") { scan(c, id) } }, enabled = !busy) { Text("Refresh") }
        FilterChip(compare, { compare = !compare; picked = emptyList() }, { Text("Compare A/B") })
      }
      Text("Open again after 30 minutes to measure change.", color = MaterialTheme.colorScheme.onSurfaceVariant)
      if (list.isEmpty() && !busy) Empty(Icons.Filled.Search, "No uploads in the last 14 days", "Refresh later or pick another channel.")
      val two = picked.mapNotNull { p -> list.find { it.id == p } }
      if (compare && two.size < 2) Text("Select two videos")
      if (compare && two.size == 2) {
        val real = two.all { it.measured >= 0 }
        val rate = two.map { if (real) it.measured else perHour(it, now) }
        val top = maxOf(1.0, rate.max())
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp)) {
          Text(if (real) "Measured" else "Estimate", fontWeight = FontWeight.Bold)
          two.forEachIndexed { i, v ->
            AsyncImage("https://i.ytimg.com/vi/${v.id}/mqdefault.jpg", null, Modifier.size(160.dp, 90.dp))
            Text("${v.channel} · ${age(v.time)}")
            Text("%,.0f views/hour".format(rate[i]) + if (rate[i] > rate[1 - i]) "  · Winner" else "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            LinearProgressIndicator({ (rate[i] / top).toFloat() }, Modifier.fillMaxWidth().height(10.dp))
          }
        } }
      }
      OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari judul") })
      Chips(listOf("Trending" to 0, "Terbaru" to 1, "Terbanyak ditonton" to 2), order) { order = it }
      list.filter { it.title.contains(find, true) }.sortedByDescending { when (order) { 1 -> it.time.toDouble(); 2 -> it.views.toDouble(); else -> perHour(it, now) } }.forEach { v ->
        Card(onClick = {
          if (compare) picked = if (v.id in picked) picked - v.id else (picked + v.id).takeLast(2)
          else if (!busy) open("https://youtu.be/${v.id}")
        }, modifier = Modifier.fillMaxWidth(), border = if (v.id in picked) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
          AsyncImage("https://i.ytimg.com/vi/${v.id}/mqdefault.jpg", null, Modifier.fillMaxWidth().height(170.dp))
          Column(Modifier.padding(12.dp)) {
            Text(v.title, fontWeight = FontWeight.Bold)
            Text("${v.channel} · ${hms(v.dur)} · ${age(v.time)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (mid > 0) Text("%.1fx median".format(perHour(v, now) / mid), color = Color(0xFFFACC15), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Estimate - %,.0f views/hour".format(perHour(v, now)))
            if (v.measured >= 0) Text("Measured - %,.0f views/hour".format(v.measured), color = MaterialTheme.colorScheme.primary)
            TextButton({ board.setText(androidx.compose.ui.text.AnnotatedString("https://youtu.be/${v.id}")) }, Modifier.align(Alignment.End)) { Text("Salin link") }
            if (v.id in clipped) Text("Already clipped", color = MaterialTheme.colorScheme.primary)
          }
        }
      }
    }
  }
  delete?.let { id ->
    AlertDialog({ delete = null }, { TextButton({ radar(c).edit().remove("ch_$id").remove("list_$id").remove("at_$id").apply()
      if (channel == id) channel = null; version++; delete = null }) { Text("Delete") } },
      dismissButton = { TextButton({ delete = null }) { Text("Cancel") } }, title = { Text("Delete channel?") })
  }
}
