package com.clippersendiri.app
import android.content.*
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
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

@Composable fun Header(title: String, back: (() -> Unit)?, gear: (() -> Unit)? = null) = Row(verticalAlignment = Alignment.CenterVertically) {
  if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
  else Box(Modifier.padding(end = 12.dp).size(40.dp).background(Color(0xFFE60023), RoundedCornerShape(10.dp)), Alignment.Center) { Icon(Icons.Filled.ContentCut, null, tint = Color.White) }
  Text(" ${title.uppercase()} ", Modifier.background(MaterialTheme.colorScheme.onBackground, CutCornerShape(topStart = 10.dp, bottomEnd = 14.dp)).padding(horizontal = 6.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.background,
    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
  if (gear != null) { Spacer(Modifier.weight(1f)); IconButton(gear) { Icon(if (Look.light) Icons.Filled.DarkMode else Icons.Filled.LightMode, "Tema") } }
}
@Composable fun BottomBar(tab: Int, f: (Int) -> Unit) = NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
  listOf(Triple(0, Icons.Filled.Home, "Home"), Triple(4, Icons.Filled.TrackChanges, "Radar"), Triple(1, Icons.Filled.Description, "Drafts"),
    Triple(2, Icons.Filled.History, "History"), Triple(3, Icons.Filled.Settings, "Settings")).forEach { (i, icon, name) ->
    NavigationBarItem(tab == i, { f(i) }, { Icon(icon, name) }, label = { Text(name) }) }
}
@Composable fun Step(n: Int, title: String) = Row(verticalAlignment = Alignment.CenterVertically) {
  Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Text("$n", color = Color(0xFF0A0A0A), fontWeight = FontWeight.Bold) }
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

@Composable fun History(reopen: (String, Project) -> Unit) {
  val c = LocalContext.current
  var version by remember { mutableStateOf(0) }
  var picked by remember { mutableStateOf(setOf<Uri>()) }
  var rename by remember { mutableStateOf<Pair<String, Uri>?>(null) }
  var delete by remember { mutableStateOf(setOf<Uri>()) }
  var note by remember { mutableStateOf("") }
  val list = remember(version) {
    val out = mutableListOf<Pair<String, Uri>>()
    val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    c.contentResolver.query(base, arrayOf("_id", "_display_name"), "relative_path LIKE ?", arrayOf("Movies/KlipKat%"), "date_added DESC")?.use {
      while (it.moveToNext()) out += it.getString(1) to ContentUris.withAppendedId(base, it.getLong(0)) }
    out
  }
  var search by remember { mutableStateOf("") }
  var largest by remember { mutableStateOf(false) }
  var upload by remember { mutableStateOf<Pair<String, Uri>?>(null) }
  upload?.let { (n, u) -> FullScreen({ upload = null }) { Upload(n, u) { upload = null } } }
  var play by remember { mutableStateOf<Uri?>(null) }
  val sizes = remember(version) { list.associate { it.second to runCatching { c.contentResolver.openFileDescriptor(it.second, "r")!!.use { f -> f.statSize } }.getOrDefault(0L) } }
  Section("${list.size} klip · %.1f MB".format(sizes.values.sum() / 1e6)) {
    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Cari klip") })
    Chips(listOf("Terbaru" to false, "Terbesar" to true), largest) { largest = it }
  }
  if (note.isNotEmpty()) Text(note)
  if (list.isEmpty()) Text("No rendered clips yet")
  else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton({ picked = if (picked.size == list.size) emptySet() else list.map { it.second }.toSet() }) { Text(if (picked.size == list.size) "Clear selection" else "Select all") }
    if (picked.isNotEmpty()) Button({ delete = picked }) { Text("Delete ${picked.size}") }
  }
  list.filter { it.first.contains(search, true) }.sortedByDescending { if (largest) sizes[it.second] else 0L }.forEach { (name, uri) -> key(uri) { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
    val thumb = remember { runCatching { c.contentResolver.loadThumbnail(uri, android.util.Size(360, 640), null).asImageBitmap() }.getOrNull() }
    if (play == uri) Player(uri)
    Row(verticalAlignment = Alignment.CenterVertically) {
      Checkbox(uri in picked, { picked = if (it) picked + uri else picked - uri })
      if (thumb != null) Image(thumb, null, Modifier.padding(end = 10.dp).size(54.dp, 96.dp).clickable { play = uri })
      Column(Modifier.weight(1f)) { Text(name); Text("%.1f MB".format((sizes[uri] ?: 0L) / 1e6), style = MaterialTheme.typography.labelMedium) }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.End) {
      IconButton({ play = if (play == uri) null else uri }) { Icon(if (play == uri) Icons.Filled.Close else Icons.Filled.PlayArrow, "Putar") }
      IconButton({ c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }) { Icon(Icons.Filled.Share, "Bagikan") }
      c.getSharedPreferences("origin", 0).getString(uri.toString(), null)?.let { src ->
        val draft = c.getSharedPreferences("draft", 0).all.entries.filter { it.key.toLongOrNull() != null }
          .firstNotNullOfOrNull { e -> runCatching { e.key to project(e.value as String) }.getOrNull()?.takeIf { it.second.url == src } }
        if (draft != null) IconButton({ reopen(draft.first, draft.second) }) { Icon(Icons.Filled.Edit, "Edit ulang") }
      }
      IconButton({ upload = name to uri }) { Icon(Icons.Filled.AutoAwesome, "Siap Upload") }
      IconButton({ rename = name to uri }) { Icon(Icons.Filled.Edit, "Ganti nama") }
      IconButton({ delete = setOf(uri) }) { Icon(Icons.Filled.Delete, "Hapus") }
    }
  } } } }
  rename?.let { (old, uri) ->
    var name by remember(uri) { mutableStateOf(old.removeSuffix(".mp4")) }
    AlertDialog({ rename = null }, { TextButton({
      note = runCatching { c.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.DISPLAY_NAME, name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".mp4") }, null, null); "" }.getOrDefault("Rename failed")
      version++; rename = null }, enabled = name.isNotBlank()) { Text("Save") } },
      dismissButton = { TextButton({ rename = null }) { Text("Cancel") } },
      title = { Text("Rename clip") }, text = { OutlinedTextField(name, { name = it }) })
  }
  if (delete.isNotEmpty()) AlertDialog({ delete = emptySet() }, { TextButton({
    val failed = delete.count { runCatching { c.contentResolver.delete(it, null, null) }.getOrDefault(0) == 0 }
    note = if (failed > 0) "$failed clip(s) could not be deleted" else ""
    picked = picked - delete; delete = emptySet(); version++ }) { Text("Delete") } },
    dismissButton = { TextButton({ delete = emptySet() }) { Text("Cancel") } },
    title = { Text("Delete ${delete.size} video(s)?") }, text = { Text("The files are removed from your gallery. This cannot be undone.") })
}

@Composable fun AppTheme(body: @Composable () -> Unit) {
  val mint = Color(0xFFE60023); val l = Look.light; val dark = if (l) Color(0xFFFAFAFA) else Color(0xFF0A0A0A); val card = if (l) Color(0xFFEDEDED) else Color(0xFF181818); val text = if (l) Color(0xFF141414) else Color(0xFFF0FDF4)
  MaterialTheme((if (l) lightColorScheme() else darkColorScheme()).copy(primary = mint, onPrimary = Color.White, secondaryContainer = mint, onSecondaryContainer = Color.White,
    background = dark, surface = dark, onBackground = text, onSurface = text, surfaceVariant = card, onSurfaceVariant = if (l) Color(0xFF555555) else Color(0xFFB8B8B8),
    surfaceContainer = card, surfaceContainerHigh = card, surfaceContainerHighest = card, surfaceContainerLow = card,
    outline = Color(0xFF4A4A4A), outlineVariant = Color(0xFF4A4A4A)),
    shapes = Shapes(extraSmall = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp), small = CutCornerShape(topStart = 10.dp, bottomEnd = 10.dp), medium = CutCornerShape(topStart = 18.dp, bottomEnd = 18.dp)), content = body)
}

@Composable fun Home(p: Project, busy: Boolean, open: (String) -> Unit, search: (String, (List<Found>) -> Unit) -> Unit,
  gallery: () -> Unit, mode: (Boolean) -> Unit, resume: () -> Unit, update: () -> Unit, go: (Int) -> Unit) {
  val clip = LocalClipboardManager.current
  var url by remember { mutableStateOf("") }
  var q by remember { mutableStateOf("") }
  var results by remember { mutableStateOf(listOf<Found>()) }
  val valid = url.startsWith("http") || "youtu" in url
  val fill = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant)
  Column(Modifier.drawBehind {
    val step = 32.dp.toPx(); val line = Color(0x14E60023)
    var x = 0f; while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height)); x += step }
    var y = 0f; while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y)); y += step }
  }, Arrangement.spacedBy(14.dp)) {
    Text("Create clip", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.ExtraBold)
    Text("YouTube, Kick VOD, or Google Drive", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fill, placeholder = { Text("Paste a video link") },
      leadingIcon = { Icon(Icons.Filled.Link, null) }, trailingIcon = { IconButton({ url = clip.getText()?.text ?: "" }) { Icon(Icons.Filled.ContentPaste, "Paste") } })
    Button({ if (url.isBlank()) url = clip.getText()?.text ?: "" else open(url) }, Modifier.fillMaxWidth().height(60.dp), enabled = !busy) {
      Text(if (valid) "Open link" else "Paste link", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, colors = fill, placeholder = { Text("Search YouTube") },
      leadingIcon = { Icon(Icons.Filled.Search, null) }, trailingIcon = { TextButton({ search(q) { results = it } }, enabled = q.isNotBlank() && !busy) { Text("Go") } })
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      listOf(Triple(Icons.Filled.ContentCut, "Split", { mode(false) }), Triple(Icons.Filled.CameraAlt, "Full", { mode(true) }),
        Triple(Icons.Filled.VideoLibrary, "Gallery", gallery), Triple(Icons.Filled.Refresh, "yt-dlp", update)).forEach { (icon, name, act) ->
        Card(onClick = act, enabled = !busy, modifier = Modifier.weight(1f).height(84.dp),
          border = if (name == (if (p.cam) "Full" else "Split")) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
          Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Text(name, fontWeight = FontWeight.Bold) } } } }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      listOf(Triple("Radar", "Cari video ramai", 4), Triple("Draft", "Lanjutkan edit", 1), Triple("Hasil", "Lihat klip jadi", 2)).forEach { (n, d, t) ->
        Card(onClick = { go(t) }, modifier = Modifier.weight(1f)) { Column(Modifier.padding(10.dp)) { Text(n, fontWeight = FontWeight.Bold); Text(d, style = MaterialTheme.typography.labelSmall) } } } }
    results.forEach { v -> Card(onClick = { if (!busy) open(v.url) }, modifier = Modifier.fillMaxWidth()) {
      AsyncImage(v.thumb, null, Modifier.fillMaxWidth().height(150.dp))
      Text("${v.title}\n${v.info}", Modifier.padding(12.dp)) } }
    if (p.url.isNotEmpty()) Card(onClick = resume, modifier = Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
      Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (p.thumb.isNotEmpty()) AsyncImage(p.thumb, null, Modifier.padding(end = 12.dp).size(130.dp, 76.dp))
        Column { Text("Recent", color = MaterialTheme.colorScheme.primary); Text(p.title, fontWeight = FontWeight.Bold, maxLines = 2)
          Text("${p.clips.size} clips · ${hms(p.dur)}", color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
  }
}
