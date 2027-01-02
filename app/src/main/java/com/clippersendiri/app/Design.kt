package com.clippersendiri.app
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

val Brand = Color(0xFFE60023)

@Composable fun AppTheme(body: @Composable () -> Unit) {
  val l = Look.light
  val bg = if (l) Color(0xFFF7F7F8) else Color(0xFF0E0E11)
  val card = if (l) Color.White else Color(0xFF1A1A1F)
  val high = if (l) Color(0xFFEFEFF2) else Color(0xFF24242B)
  val text = if (l) Color(0xFF17171A) else Color(0xFFF4F4F6)
  val soft = if (l) Color(0xFF5C5C66) else Color(0xFFABABB6)
  val line = if (l) Color(0xFFDCDCE1) else Color(0xFF32323A)
  MaterialTheme((if (l) lightColorScheme() else darkColorScheme()).copy(primary = Brand, onPrimary = Color.White,
    secondaryContainer = Brand, onSecondaryContainer = Color.White, background = bg, surface = bg, onBackground = text, onSurface = text,
    surfaceVariant = high, onSurfaceVariant = soft, surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
    surfaceContainerHigh = card, surfaceContainerHighest = card, outline = line, outlineVariant = line),
    shapes = Shapes(extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp),
      large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp)), content = body)
}

@Composable fun display(): FontFamily {
  val c = LocalContext.current
  return remember { FontFamily(android.graphics.Typeface.createFromAsset(c.assets, "fonts/Anton-Regular.ttf")) }
}

/** Shrinks slightly while pressed. Give the same source to the clickable component. */
@Composable fun Modifier.press(source: InteractionSource): Modifier {
  val down by source.collectIsPressedAsState()
  val s by animateFloatAsState(if (down) .96f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
  return graphicsLayer { scaleX = s; scaleY = s }
}

@Composable fun Big(t: String, on: Boolean = true, f: () -> Unit) {
  val source = remember { MutableInteractionSource() }
  Button(f, Modifier.fillMaxWidth().height(56.dp).press(source), enabled = on, shape = RoundedCornerShape(16.dp), interactionSource = source) {
    Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
}

@Composable fun Header(title: String, back: (() -> Unit)?, gear: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
  if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
  else Box(Modifier.size(40.dp).background(Brand, RoundedCornerShape(12.dp)), Alignment.Center) { Icon(Icons.Filled.ContentCut, null, tint = Color.White) }
  Text(title, Modifier.weight(1f).padding(start = 12.dp), fontFamily = display(), style = MaterialTheme.typography.headlineMedium, maxLines = 1)
  if (gear != null) IconButton(gear) { Icon(if (Look.light) Icons.Filled.DarkMode else Icons.Filled.LightMode, "Tema") }
}

@Composable fun BottomBar(tab: Int, f: (Int) -> Unit) = NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
  listOf(Triple(0, Icons.Filled.Home, "Home"), Triple(4, Icons.Filled.TrackChanges, "Radar"), Triple(1, Icons.Filled.Description, "Drafts"),
    Triple(2, Icons.Filled.VideoLibrary, "Hasil"), Triple(3, Icons.Filled.Settings, "Settings")).forEach { (i, icon, name) ->
    NavigationBarItem(tab == i, { f(i) }, { Icon(icon, name) }, label = { Text(name) }) }
}

@Composable fun Step(n: Int, title: String) = Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
  Box(Modifier.size(28.dp).background(Brand, CircleShape), Alignment.Center) { Text("$n", color = Color.White, fontWeight = FontWeight.Bold) }
  Text(title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable fun Section(title: String, body: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth()) {
  Column(Modifier.animateContentSize().padding(16.dp), Arrangement.spacedBy(12.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); body() }
}

@Composable fun Tag(t: String, m: Modifier) =
  Text(t, m.background(Brand, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)

@Composable fun Tool(icon: ImageVector, name: String, on: Boolean, act: () -> Unit) {
  val source = remember { MutableInteractionSource() }
  val fill by animateColorAsState(if (on) Brand else MaterialTheme.colorScheme.surfaceVariant, label = "tool")
  Column(Modifier.press(source).clickable(source, null, onClick = act), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(Modifier.size(48.dp).background(fill, RoundedCornerShape(16.dp)), Alignment.Center) { Icon(icon, name, tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface) }
    Text(name, style = MaterialTheme.typography.labelMedium)
  }
}

@Composable fun Seg(items: List<String>, sel: Int, f: (Int) -> Unit) = Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(4.dp)) {
  items.forEachIndexed { i, n ->
    val fill by animateColorAsState(if (i == sel) Brand else Color.Transparent, label = "seg")
    Box(Modifier.weight(1f).height(40.dp).clip(CircleShape).background(fill).clickable { f(i) }, Alignment.Center) {
      Text(n, color = if (i == sel) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold,
        style = if (items.size > 6) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge, maxLines = 1) } }
}

/** Progress text from screens that keep their own busy state (Radar), shown in the sticky header. */
var headerNote by mutableStateOf("")

/** Sticky "in progress" banner with a spinner and a moving bar. */
@Composable fun BusyBar(text: String) = Column(Modifier.fillMaxWidth().background(Brand)) {
  Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 3.dp)
    Text(text, Modifier.padding(start = 12.dp), color = Color.White, fontWeight = FontWeight.Bold)
  }
  LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp), color = Color.White, trackColor = Color.White.copy(alpha = .3f))
}

@Composable fun Empty(icon: ImageVector, title: String, hint: String) =
  Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Box(Modifier.size(72.dp).background(Brand.copy(alpha = .12f), CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(32.dp), tint = Brand) }
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
  }
