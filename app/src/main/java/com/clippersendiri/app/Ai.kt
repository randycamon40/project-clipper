package com.clippersendiri.app
import android.content.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.*
import org.json.*
import java.net.*

val providers = listOf("Groq" to "https://api.groq.com/openai/v1", "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
  "OpenRouter" to "https://openrouter.ai/api/v1", "OpenAI" to "https://api.openai.com/v1", "DeepSeek" to "https://api.deepseek.com",
  "Mistral" to "https://api.mistral.ai/v1", "Custom" to "")

fun secure(c: Context): SharedPreferences = EncryptedSharedPreferences.create("keys", MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC), c,
  EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)

private fun call(c: Context, path: String, body: String? = null): String {
  val s = secure(c); val name = s.getString("provider", "Groq")!!
  val base = if (name == "Custom") s.getString("base", "")!!.trimEnd('/') else providers.toMap()[name]!!
  for (attempt in 1..3) {
    val h = URL(base + path).openConnection() as HttpURLConnection
    h.connectTimeout = 30000; h.readTimeout = 180000
    h.setRequestProperty("Authorization", "Bearer " + s.getString("key_$name", ""))
    if (body != null) { h.requestMethod = "POST"; h.doOutput = true; h.setRequestProperty("Content-Type", "application/json"); h.outputStream.use { it.write(body.toByteArray()) } }
    val code = h.responseCode
    if (code in 200..299) return h.inputStream.bufferedReader().readText()
    if (code != 429 || attempt == 3) error("$name error $code" + if (code == 401) ": check the API key" else if (code == 429) ": rate limit, try later" else "")
    Thread.sleep(30000)
  }
  error("Request failed")
}

fun findMoments(c: Context, p: Project, ask: String): List<Clip> {
  val model = secure(c).let { it.getString("model_" + it.getString("provider", "Groq"), "")!! }
  val subs = Engine.lines(c, p, Clip(0, if (p.dur > 0) p.dur else 86400, "", 0))
  check(subs.isNotEmpty()) { Engine.captionError?.let { friendly(it) } ?: "This video has no captions. Use AI Yourself." }
  val chunks = mutableListOf(StringBuilder())
  subs.chunked(3).forEach { g ->
    if (chunks.last().length > 12000) chunks.add(StringBuilder())
    chunks.last().append("[${hms(g.first().s.toInt())}] ${g.joinToString(" ") { it.text }}\n") }
  val all = try { chunks.joinToString("\n") { part ->
    val body = JSONObject().put("model", model).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "$ask$SCORING\n\nTimestamped transcript:\n$part")))
    JSONObject(call(c, "/chat/completions", body.toString())).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
  } } catch (e: Exception) { return pickLocally(subs, p.dur).ifEmpty { throw e } }
  return refine(parse(all, p.dur), subs, p.dur).take(10)
}

@Composable fun SettingsScreen() {
  val c = LocalContext.current; val s = remember { secure(c) }; val scope = rememberCoroutineScope()
  var name by remember { mutableStateOf(s.getString("provider", "Groq")!!) }
  var key by remember(name) { mutableStateOf(s.getString("key_$name", "")!!) }
  var model by remember(name) { mutableStateOf(s.getString("model_$name", "")!!) }
  var base by remember { mutableStateOf(s.getString("base", "")!!) }
  var models by remember(name) { mutableStateOf(listOf<String>()) }
  var filter by remember { mutableStateOf("") }
  var status by remember(name) { mutableStateOf(if (key.isEmpty()) "Not filled" else "Saved") }
  val prefs = remember { c.getSharedPreferences("draft", 0) }
  var q by remember { mutableStateOf(prefs.getInt("q", 1080)) }
  var cache by remember { mutableStateOf(c.cacheDir.walk().filter { it.isFile }.sumOf { it.length() }) }
  var info by remember { mutableStateOf("") }
  Section("Tampilan") { Toggle("Tema terang", Look.light) { Look.light = it; prefs.edit().putBoolean("light", it).apply() } }
  Section("Kualitas default") { Chips(listOf("1080p" to 1080, "720p" to 720, "480p" to 480, "360p" to 360), q) { q = it; prefs.edit().putInt("q", it).apply() } }
  Section("Penyimpanan") {
    Text("Cache video: %.1f MB".format(cache / 1e6))
    OutlinedButton({
      val busy = androidx.work.WorkManager.getInstance(c)
      busy.cancelAllWorkByTag("job"); busy.cancelUniqueWork("render")
      c.cacheDir.listFiles()?.forEach { it.deleteRecursively() }; cache = 0; info = "Cache dibersihkan" }) { Text("Bersihkan cache (hentikan proses)") }
    OutlinedButton({ info = "Memperbarui…"; scope.launch { info = try { "yt-dlp " + withContext(Dispatchers.IO) { Engine.update(c) } } catch (e: Exception) { friendly(e.message ?: "Gagal") } } }) { Text("Update yt-dlp") }
    if (info.isNotEmpty()) Text(info)
  }
  Section("Cookies YouTube") { CookieSettings() }
  Text("AI providers", style = MaterialTheme.typography.titleLarge)
  Chips(providers.map { it.first to it.first }, name) { name = it; s.edit().putString("provider", it).apply() }
  if (name == "Custom") OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), label = { Text("Base URL (https)") }, singleLine = true)
  OutlinedTextField(key, { key = it.trim() }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
  Big("Save and fetch models", key.isNotEmpty() && status != "Checking…") {
    s.edit().putString("key_$name", key).putString("base", base).putString("provider", name).apply()
    status = "Checking…"
    scope.launch {
      status = try {
        val j = JSONObject(withContext(Dispatchers.IO) { call(c, "/models") }).getJSONArray("data")
        models = List(j.length()) { j.getJSONObject(it).getString("id").removePrefix("models/") }
          .filterNot { id -> listOf("whisper", "tts", "embed", "image", "guard").any { it in id.lowercase() } }.sorted()
        "Connected · ${models.size} models"
      } catch (e: Exception) { "Failed: ${e.message?.take(120)}" }
    }
  }
  Text(status)
  OutlinedTextField(model, { model = it; s.edit().putString("model_$name", it).apply() }, Modifier.fillMaxWidth(), label = { Text("Moment Finder model (pick or type)") }, singleLine = true)
  if (models.isNotEmpty()) OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text("Search models") }, singleLine = true)
  models.filter { it.contains(filter, true) }.take(30).forEach { m -> TextButton({ model = m; s.edit().putString("model_$name", m).apply() }) { Text(if (m == model) "✓ $m" else m) } }
  if (key.isNotEmpty()) TextButton({ s.edit().remove("key_$name").apply(); key = ""; status = "Not filled" }) { Text("Delete key") }
}

fun aiText(c: Context, prompt: String): String {
  val model = secure(c).let { it.getString("model_" + it.getString("provider", "Groq"), "")!! }
  val body = JSONObject().put("model", model).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
  return JSONObject(call(c, "/chat/completions", body.toString())).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
}

@Composable fun CookieSettings() {
  val c = LocalContext.current
  var on by remember { mutableStateOf(cookieFile(c).exists()) }
  var note by remember { mutableStateOf("") }
  val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { u ->
    if (u != null) runCatching {
      val t = c.contentResolver.openInputStream(u)!!.bufferedReader().use { it.readText() }
      check("youtube.com" in t && "\t" in t) { "Bukan file cookies.txt YouTube" }
      cookieFile(c).writeText(t); on = true; note = "Cookies tersimpan"
    }.onFailure { note = it.message ?: "Gagal membaca file" }
  }
  Text("Pakai akun cadangan. File ini setara kunci login, jangan dibagikan.")
  OutlinedButton({ pick.launch("*/*") }) { Text(if (on) "Ganti cookies.txt" else "Import cookies.txt") }
  if (on) OutlinedButton({ cookieFile(c).delete(); on = false; note = "Cookies dihapus" }) { Text("Hapus cookies") }
  if (note.isNotEmpty()) Text(note)
}
