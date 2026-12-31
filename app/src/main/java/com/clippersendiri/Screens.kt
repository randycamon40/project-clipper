package com.clippersendiri.app
import android.content.*
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import java.io.File

@Composable fun Header(title: String, back: (() -> Unit)?) = Row(verticalAlignment = Alignment.CenterVertically) {
  if (back != null) TextButton(back) { Text("←", style = MaterialTheme.typography.headlineSmall) }
  else Box(Modifier.padding(end = 12.dp).size(40.dp).background(Color(0xFF12A866), RoundedCornerShape(10.dp)), Alignment.Center) { Text("✂", color = Color.White, style = MaterialTheme.typography.titleLarge) }
  Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}
@Composable fun BottomBar(tab: Int, f: (Int) -> Unit) = NavigationBar(containerColor = Color(0xFF0A2A1C)) {
  listOf("⌂" to "Home", "▤" to "Drafts", "↺" to "History").forEachIndexed { i, (icon, name) ->
    NavigationBarItem(tab == i, { f(i) }, { Text(icon, style = MaterialTheme.typography.titleLarge) }, label = { Text(name) }) }
}
@Composable fun Step(n: Int, title: String) = Row(verticalAlignment = Alignment.CenterVertically) {
  Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Text("$n", color = Color(0xFF04120D), fontWeight = FontWeight.Bold) }
  Text("  $title", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable fun Drafts(store: SharedPreferences, open: (String, Project) -> Unit, removed: (String) -> Unit) {
  var version by remember { mutableStateOf(0) }
  var search by remember { mutableStateOf("") }
  var rename by remember { mutableStateOf<Pair<String, Project>?>(null) }
  var delete by remember { mutableStateOf<Pair<String, Project>?>(null) }
  val all = remember(version) { store.all.mapNotNull { (k, v) -> if (k.toLongOrNull() == null) null else runCatching { k to project(v as String) }.getOrNull() }.sortedByDescending { it.first } }
  fun save(k: String, p: Project) { store.edit().putString(k, p.json()).apply(); version++ }
  val c = LocalContext.current
  var out by remember { mutableStateOf("") }
  var note by remember { mutableStateOf("") }
  val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
    if (u != null) note = runCatching { c.contentResolver.openOutputStream(u)!!.use { it.write(out.toByteArray()) }; "Draft exported" }.getOrDefault("Export failed") }
  val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
    if (u != null) note = runCatching { val d = project(c.contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() })
      require(!d.local); save(System.currentTimeMillis().toString(), d); "Draft imported" }.getOrDefault("Not a valid link-based draft") }
  OutlinedButton({ importer.launch("*/*") }) { Text("Import draft") }
  if (note.isNotEmpty()) Text(note)
  OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search drafts") })
  if (all.isEmpty()) Text("No drafts yet")
  all.filter { it.second.title.contains(search, true) }.forEach { d ->
    val (k, p) = d
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) { Column(Modifier.padding(12.dp)) {
      if (p.thumb.isNotEmpty()) AsyncImage(p.thumb, null, Modifier.fillMaxWidth().height(140.dp))
      Text(p.title, fontWeight = FontWeight.Bold)
      Text("${p.clips.size} clips · ${if (p.clips.isEmpty()) "Draft" else "Ready"}")
      Row {
        TextButton({ open(k, p) }) { Text("Open") }
        TextButton({ rename = d }) { Text("Rename") }
        TextButton({ save(System.currentTimeMillis().toString(), p.copy(title = p.title + " Copy")) }) { Text("Copy") }
        TextButton({ delete = d }) { Text("Delete") }
      }
      if (!p.local) TextButton({ out = p.json(); exporter.launch("draft_$k.json") }) { Text("Export JSON") }
    } }
  }
  rename?.let { (k, p) ->
    var name by remember(k) { mutableStateOf(p.title) }
    AlertDialog({ rename = null }, { TextButton({ save(k, p.copy(title = name)); removed(k); rename = null }) { Text("Save") } },
      title = { Text("Rename") }, text = { OutlinedTextField(name, { name = it }) })
  }
  delete?.let { (k, p) ->
    AlertDialog({ delete = null }, { TextButton({
      store.edit().remove(k).apply(); removed(k)
      if (p.local && all.none { it.first != k && it.second.url == p.url }) File(p.url).delete()
      version++; delete = null }) { Text("Delete") } },
      dismissButton = { TextButton({ delete = null }) { Text("Cancel") } },
      title = { Text("Delete draft?") }, text = { Text("Rendered videos are kept.") })
  }
}

@Composable fun History() {
  val c = LocalContext.current
  val list = remember {
    val out = mutableListOf<Pair<String, Uri>>()
    val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    c.contentResolver.query(base, arrayOf("_id", "_display_name"), "relative_path LIKE ?", arrayOf("Movies/ClipperSendiri%"), "date_added DESC")?.use {
      while (it.moveToNext()) out += it.getString(1) to ContentUris.withAppendedId(base, it.getLong(0)) }
    out
  }
  if (list.isEmpty()) Text("No rendered clips yet")
  list.forEach { (name, uri) -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
    Text(name)
    Row {
      TextButton({ runCatching { c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }) { Text("Play") }
      TextButton({ c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }) { Text("Share") }
    }
  } } }
}
