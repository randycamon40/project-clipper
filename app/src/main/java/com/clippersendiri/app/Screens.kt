package com.clippersendiri.app
import android.content.*
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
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
  if (all.isEmpty()) Empty(Icons.Filled.Description, "No drafts yet", "Open a video from Home, or import a draft above.")
  else if (all.none { it.second.title.contains(search, true) }) Empty(Icons.Filled.Search, "No match", "Try another title.")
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

@OptIn(ExperimentalFoundationApi::class)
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
  var selecting by remember { mutableStateOf(false) }
  val shown = list.filter { it.first.contains(search, true) }.sortedByDescending { if (largest) sizes[it.second] else 0L }
  play?.let { u -> FullScreen({ play = null }) { Player(u) { play = null } } }
  if (note.isNotEmpty()) Text(note)
  if (list.isEmpty()) Empty(Icons.Filled.VideoLibrary, "Belum ada hasil", "Klip yang sudah dirender muncul di sini.")
  else {
    Text("${list.size} klip · %.1f MB".format(sizes.values.sum() / 1e6), color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
      leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text("Cari klip") })
    if (selecting) Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ selecting = false; picked = emptySet() }) { Icon(Icons.Filled.Close, "Batal pilih") }
        Text("${picked.size} dipilih", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        TextButton({ picked = if (picked.size == list.size) emptySet() else list.map { it.second }.toSet() }) { Text(if (picked.size == list.size) "Kosongkan" else "Semua") }
        Button({ delete = picked }, enabled = picked.isNotEmpty()) { Text("Hapus") }
      }
    } }
    else Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f)) { Chips(listOf("Terbaru" to false, "Terbesar" to true), largest) { largest = it } }
      TextButton({ selecting = true }) { Text("Pilih") }
    }
    if (shown.isEmpty()) Empty(Icons.Filled.Search, "Tidak ketemu", "Coba kata lain.")
  }
  shown.chunked(2).forEach { pair -> key(pair[0].second) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    pair.forEach { (name, uri) -> key(uri) {
      val thumb = remember { runCatching { c.contentResolver.loadThumbnail(uri, android.util.Size(360, 640), null).asImageBitmap() }.getOrNull() }
      var menu by remember { mutableStateOf(false) }
      fun toggle() { picked = if (uri in picked) picked - uri else picked + uri }
      Card(Modifier.weight(1f), border = if (uri in picked) BorderStroke(3.dp, Brand) else null) {
        Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).background(MaterialTheme.colorScheme.surfaceVariant)
          .combinedClickable(onClick = { if (selecting) toggle() else play = uri }, onLongClick = { selecting = true; toggle() })) {
          if (thumb != null) Image(thumb, name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
          if (selecting) Checkbox(uri in picked, { toggle() }, Modifier.align(Alignment.TopEnd))
          else Box(Modifier.align(Alignment.Center).size(52.dp).background(Color(0x99000000), CircleShape), Alignment.Center) { Icon(Icons.Filled.PlayArrow, "Putar", Modifier.size(32.dp), tint = Color.White) }
          Text("%.1f MB".format((sizes[uri] ?: 0L) / 1e6), Modifier.align(Alignment.BottomStart).padding(8.dp).background(Color(0x99000000), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        Text(name.removeSuffix(".mp4"), Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), fontWeight = FontWeight.Bold,
          minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (!selecting) {
          Button({ upload = name to uri }, Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Siap Upload", maxLines = 1) }
          Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            IconButton({ c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")) }) { Icon(Icons.Filled.Share, "Bagikan") }
            Box {
              IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Lainnya") }
              DropdownMenu(menu, { menu = false }) {
                c.getSharedPreferences("origin", 0).getString(uri.toString(), null)?.let { src ->
                  val draft = c.getSharedPreferences("draft", 0).all.entries.filter { it.key.toLongOrNull() != null }
                    .firstNotNullOfOrNull { e -> runCatching { e.key to project(e.value as String) }.getOrNull()?.takeIf { it.second.url == src } }
                  if (draft != null) DropdownMenuItem({ Text("Edit ulang") }, { menu = false; reopen(draft.first, draft.second) }, leadingIcon = { Icon(Icons.Filled.Edit, null) })
                }
                DropdownMenuItem({ Text("Ganti nama") }, { menu = false; rename = name to uri }, leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) })
                DropdownMenuItem({ Text("Hapus") }, { menu = false; delete = setOf(uri) }, leadingIcon = { Icon(Icons.Filled.Delete, null) })
              }
            }
          }
        } else Spacer(Modifier.height(12.dp))
      }
    } }
    if (pair.size == 1) Spacer(Modifier.weight(1f))
  } } }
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

@Composable fun Home(p: Project, busy: Boolean, open: (String) -> Unit, search: (String, (List<Found>) -> Unit) -> Unit,
  gallery: () -> Unit, mode: (Boolean) -> Unit, resume: () -> Unit, update: () -> Unit, go: (Int) -> Unit) {
  val clip = LocalClipboardManager.current
  var url by remember { mutableStateOf("") }
  var q by remember { mutableStateOf("") }
  var results by remember { mutableStateOf(listOf<Found>()) }
  val valid = url.startsWith("http") || "youtu" in url
  val fill = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant)
  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text("Create clip", fontFamily = display(), style = MaterialTheme.typography.displayMedium)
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
        val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Card(onClick = act, interactionSource = source, enabled = !busy, modifier = Modifier.weight(1f).height(88.dp).press(source),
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
