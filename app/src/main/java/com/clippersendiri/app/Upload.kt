package com.clippersendiri.app

import android.content.*
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.text.*
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.*
import java.net.*

private val sizes = listOf("9:16 TikTok/Reels/Shorts" to (1080 to 1920), "4:5 Feed IG" to (1080 to 1350), "1:1" to (1080 to 1080))

private fun thumbnail(src: Bitmap, w: Int, h: Int, title: String, pos: Float, font: Typeface?): Bitmap {
  val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
  val cv = Canvas(out)
  val k = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
  val x = (w - src.width * k) / 2; val y = (h - src.height * k) / 2
  cv.drawBitmap(src, null, RectF(x, y, x + src.width * k, y + src.height * k), Paint(Paint.FILTER_BITMAP_FLAG))
  if (title.isBlank()) return out
  val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = w * .11f; typeface = font ?: Typeface.DEFAULT_BOLD }
  val wide = (w * .86f).toInt()
  fun layout() = StaticLayout.Builder.obtain(title, 0, title.length, paint, wide).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
  cv.translate((w - wide) / 2f, (h - layout().height) * pos)
  paint.style = Paint.Style.STROKE; paint.strokeWidth = w * .018f; paint.color = android.graphics.Color.BLACK; layout().draw(cv)
  paint.style = Paint.Style.FILL; paint.color = android.graphics.Color.WHITE; layout().draw(cv)
  return out
}

/** OpenAI-compatible image endpoint; the person supplies URL, model and key. */
private fun aiImage(base: String, key: String, model: String, prompt: String): Bitmap {
  val h = URL(base.trimEnd('/') + "/images/generations").openConnection() as HttpURLConnection
  h.connectTimeout = 30000; h.readTimeout = 180000; h.requestMethod = "POST"; h.doOutput = true
  h.setRequestProperty("Authorization", "Bearer $key"); h.setRequestProperty("Content-Type", "application/json")
  h.outputStream.use { it.write(JSONObject().put("model", model).put("prompt", prompt).toString().toByteArray()) }
  check(h.responseCode in 200..299) { "Gambar AI gagal: error ${h.responseCode}" }
  val o = JSONObject(h.inputStream.bufferedReader().readText()).getJSONArray("data").getJSONObject(0)
  val bytes = if (o.has("b64_json")) Base64.decode(o.getString("b64_json"), Base64.DEFAULT) else URL(o.getString("url")).readBytes()
  return BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Gambar AI tidak terbaca")
}

@Composable fun Upload(name: String, uri: Uri, close: () -> Unit) {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  val keys = remember { secure(c) }
  var about by remember { mutableStateOf(name.removeSuffix(".mp4")) }
  var title by remember { mutableStateOf("") }
  var titles by remember { mutableStateOf(listOf<String>()) }
  var caption by remember { mutableStateOf("") }
  var source by remember { mutableStateOf(0) }
  var at by remember { mutableStateOf(0.3f) }
  var pos by remember { mutableStateOf(0.75f) }
  var width by remember { mutableStateOf("1080") }
  var height by remember { mutableStateOf("1920") }
  var frame by remember { mutableStateOf<Bitmap?>(null) }
  var made by remember { mutableStateOf<Bitmap?>(null) }
  var url by remember { mutableStateOf(keys.getString("img_url", "https://api.openai.com/v1")!!) }
  var model by remember { mutableStateOf(keys.getString("img_model", "")!!) }
  var key by remember { mutableStateOf(keys.getString("img_key", "")!!) }
  var photo by remember { mutableStateOf<Bitmap?>(null) }
  val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u ->
    if (u != null) runCatching { ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, info, _ ->
      d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      d.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 2048)) } }.onSuccess { photo = it } }
  var busy by remember { mutableStateOf(false) }
  var note by remember { mutableStateOf("") }
  fun work(job: suspend () -> Unit) { busy = true; note = ""; scope.launch {
    runCatching { job() }.onFailure { note = it.message ?: "Gagal" }; busy = false } }
  LaunchedEffect(at) { delay(200); frame = withContext(Dispatchers.IO) { runCatching {
    val m = MediaMetadataRetriever()
    try { m.setDataSource(c, uri); val ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
      m.getFrameAtTime((ms * at).toLong() * 1000, MediaMetadataRetriever.OPTION_CLOSEST) } finally { m.release() } }.getOrNull() } }
  val w = (width.toIntOrNull() ?: 1080).coerceIn(320, 4096); val h = (height.toIntOrNull() ?: 1920).coerceIn(320, 4096)
  val base = when (source) { 0 -> frame; 1 -> made; else -> photo }
  val font = remember { runCatching { Typeface.createFromFile(fontDir(c).listFiles()!!.sorted().first()) }.getOrNull() }
  val thumb = remember(base, w, h, title, pos) { base?.let { thumbnail(it, w, h, title, pos, font) } }

  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
    TextButton(close) { Text("← Kembali") }
    Text("Siap Upload", style = MaterialTheme.typography.titleLarge)
    OutlinedTextField(about, { about = it }, Modifier.fillMaxWidth(), label = { Text("Isi video ini tentang apa") })
    Button({ work {
      val raw = withContext(Dispatchers.IO) { aiText(c, "Short video for TikTok, Instagram Reels and YouTube Shorts. About: $about\nWrite in the same language as that description. Be accurate, no misleading clickbait. Reply with JSON only: {\"titles\":[3 thumbnail titles, max 6 words],\"caption\":\"1-2 sentences\",\"hashtags\":[5 relevant hashtags starting with #]}") }
      val o = JSONObject(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1))
      titles = o.getJSONArray("titles").let { a -> List(a.length()) { a.getString(it) } }
      title = titles.firstOrNull() ?: title
      val tags = o.getJSONArray("hashtags").let { a -> List(a.length()) { a.getString(it) } }
      caption = o.getString("caption") + "\n\n" + tags.joinToString(" ")
    } }, enabled = !busy) { Text("Buat judul, caption, hashtag (AI)") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (note.isNotEmpty()) Text(note)

    Section("Thumbnail") {
      Chips(listOf("Frame video" to 0, "Gambar AI" to 1, "Foto sendiri" to 2), source) { source = it }
      if (source == 0) Knob("Frame", at, 0f..1f) { at = it }
      else if (source == 2) Button({ pick.launch("image/*") }) { Text("Pilih foto") }
      else {
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Base URL API gambar") }, singleLine = true)
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model gambar") }, singleLine = true)
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
        Button({ keys.edit().putString("img_url", url).putString("img_model", model).putString("img_key", key).apply()
          work { made = withContext(Dispatchers.IO) { aiImage(url, key, model, "Eye-catching vertical thumbnail background, no text. Topic: $about") } } }, enabled = !busy) { Text("Buat gambar") }
      }
      if (titles.isNotEmpty()) Chips(titles.map { it to it }, title) { title = it }
      OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Judul di thumbnail") })
      Knob("Posisi judul", pos, 0f..1f) { pos = it }
      Chips(sizes, w to h) { width = "${it.first}"; height = "${it.second}" }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(width, { width = it }, Modifier.weight(1f), label = { Text("Lebar") }, singleLine = true)
        OutlinedTextField(height, { height = it }, Modifier.weight(1f), label = { Text("Tinggi") }, singleLine = true)
      }
      thumb?.let { Image(it.asImageBitmap(), "Thumbnail", Modifier.fillMaxWidth().height(320.dp)) }
      Button({ work { withContext(Dispatchers.IO) {
        val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "thumb_${System.currentTimeMillis()}.jpg")
          put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/KlipKat") }
        val dest = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)!!
        c.contentResolver.openOutputStream(dest)!!.use { thumb!!.compress(Bitmap.CompressFormat.JPEG, 92, it) }
      }; note = "Tersimpan di Galeri (Pictures/KlipKat)" } }, enabled = thumb != null && !busy) { Text("Simpan thumbnail") }
    }

    Section("Caption & hashtag") {
      OutlinedTextField(caption, { caption = it }, Modifier.fillMaxWidth(), label = { Text("Dari AI atau ketik sendiri") }, minLines = 3)
      fun copy() = (c.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(ClipData.newPlainText("caption", caption))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ copy(); note = "Caption disalin" }) { Text("Salin") }
        Button({ copy(); c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, caption).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }) { Text("Share video") }
      }
    }
  }
}
