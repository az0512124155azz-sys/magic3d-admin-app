package il.co.magic3d.admin

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The system colours people know from iOS, used in small amounts only.
val Violet = Color(0xFF5856D6)
val Cyan = Color(0xFF30A5C0)
val Coral = Color(0xFFE5484D)
val Sun = Color(0xFFF29100)
val Mint = Color(0xFF30B455)
val Sky = Color(0xFF2F7DE1)
val Pink = Color(0xFFE0457B)
val Steel = Color(0xFF8E8E93)

private val isDark @Composable get() = MaterialTheme.colorScheme.background.luminance() < .5f
val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary
val Good: Color @Composable get() = if (isDark) Color(0xFF30D158) else Color(0xFF1B7F37)
val Warn: Color @Composable get() = if (isDark) Color(0xFFFFB340) else Color(0xFF9A5B00)

private val LightColors = lightColorScheme(
  primary = Color(0xFF0066D6), onPrimary = Color.White, primaryContainer = Color(0xFFE3EEFC), onPrimaryContainer = Color(0xFF0058B8),
  secondary = Color(0xFF0066D6), onSecondary = Color.White, secondaryContainer = Color(0xFFE3EEFC), onSecondaryContainer = Color(0xFF0058B8),
  background = Color(0xFFF2F2F7), onBackground = Color(0xFF111113), surface = Color.White, onSurface = Color(0xFF111113),
  surfaceVariant = Color(0xFFEDEDF1), onSurfaceVariant = Color(0xFF63636A), surfaceContainer = Color.White, surfaceContainerLow = Color.White,
  surfaceContainerHigh = Color(0xFFF9F9FB), surfaceContainerHighest = Color(0xFFE6E6EB), outline = Color(0xFFB9B9C0), outlineVariant = Color(0xFFE2E2E7),
  error = Color(0xFFCC2430), onError = Color.White,
)
private val DarkColors = darkColorScheme(
  primary = Color(0xFF4DA3FF), onPrimary = Color(0xFF00244D), primaryContainer = Color(0xFF17304D), onPrimaryContainer = Color(0xFF8AC2FF),
  secondary = Color(0xFF4DA3FF), onSecondary = Color(0xFF00244D), secondaryContainer = Color(0xFF17304D), onSecondaryContainer = Color(0xFF8AC2FF),
  background = Color(0xFF050507), onBackground = Color(0xFFF5F5F7), surface = Color(0xFF1C1C1F), onSurface = Color(0xFFF5F5F7),
  surfaceVariant = Color(0xFF2A2A2E), onSurfaceVariant = Color(0xFFA5A5AD), surfaceContainer = Color(0xFF1C1C1F), surfaceContainerLow = Color(0xFF1C1C1F),
  surfaceContainerHigh = Color(0xFF242428), surfaceContainerHighest = Color(0xFF38383D), outline = Color(0xFF5A5A60), outlineVariant = Color(0xFF323237),
  error = Color(0xFFFF6B66), onError = Color(0xFF3B0000),
)

@OptIn(ExperimentalTextApi::class)
private val Heebo = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.heebo, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

@Composable
fun AppTheme(content: @Composable () -> Unit) {
  fun t(size: Int, line: Int, w: Int = 400) = TextStyle(fontFamily = Heebo, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w), letterSpacing = 0.sp)
  MaterialTheme(if (isSystemInDarkTheme()) DarkColors else LightColors, typography = Typography(
    displayLarge = t(56, 60, 700), displayMedium = t(46, 50, 700), displaySmall = t(36, 40, 700),
    headlineLarge = t(34, 40, 700), headlineMedium = t(28, 34, 700), headlineSmall = t(22, 28, 700),
    titleLarge = t(20, 26, 700), titleMedium = t(17, 23, 500), titleSmall = t(15, 20, 500),
    bodyLarge = t(17, 24), bodyMedium = t(15, 21), bodySmall = t(13, 18),
    labelLarge = t(16, 21, 500), labelMedium = t(13, 17, 500), labelSmall = t(12, 15, 500),
  ), content = content)
}

/** Keeps a price, date or address in one piece inside a Hebrew line. */
fun ltr(s: String): String = if (s.isEmpty()) s else "\u2066$s\u2069"
fun money(v: Double): String = ltr((if (v < 0) "-" else "") + "₪" + String.format(Locale.US, "%,.2f", kotlin.math.abs(v)).removeSuffix(".00"))
fun num(v: Double): String = java.math.BigDecimal(cents(v)).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
/** Whole agorot: 100 × 2.2 is 220 and not 220.00000000000003. */
fun cents(v: Double): Double = Math.round(v * 100) / 100.0
/** A number as people type it: 2.2, 2,2 or 1,250. */
fun String.amount(): Double? = trim().let { if (Regex("\\d{1,3}(,\\d{3})+(\\.\\d+)?").matches(it)) it.replace(",", "") else it.replace(',', '.') }.toDoubleOrNull()?.takeIf { it.isFinite() }
private val whenFormat = DateTimeFormatter.ofPattern("d.M.yy HH:mm")
fun day(iso: String): LocalDate? = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
fun time(iso: String): String = runCatching { ltr(OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(whenFormat)) }.getOrDefault("")
/** "Two hours ago" reads faster than a date for something recent. */
fun ago(iso: String): String = runCatching {
  val m = java.time.Duration.between(OffsetDateTime.parse(iso), OffsetDateTime.now()).toMinutes()
  when { m < 1 -> "עכשיו"; m < 60 -> "לפני $m דק׳"; m < 120 -> "לפני שעה"; m < 1440 -> "לפני ${m / 60} שעות"; m < 2880 -> "אתמול"; else -> time(iso) }
}.getOrDefault("")
/** Business days left of the ones promised to this order, usually 14. Friday, Saturday and holidays differ; holidays are not known here. */
fun daysLeft(o: Row): Int {
  val all = o.i("promised_days").let { if (it > 0) it else 14 }
  var d = day(o.s("created_at")) ?: return all; val today = LocalDate.now(); var left = all
  while (d < today) { d = d.plusDays(1); if (d.dayOfWeek != DayOfWeek.FRIDAY && d.dayOfWeek != DayOfWeek.SATURDAY) left-- }
  return left
}

/** Sinks a little under the finger, so a touch is always felt. */
fun Modifier.press(enabled: Boolean = true, amount: Float = .965f, onClick: () -> Unit): Modifier = composed {
  val source = remember { MutableInteractionSource() }
  val down by source.collectIsPressedAsState()
  val scale by animateFloatAsState(if (down) amount else 1f, spring(.55f, 420f), label = "press")
  val haptic = LocalHapticFeedback.current
  graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (down) .86f else 1f }.clickable(source, null, enabled, role = Role.Button) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
}

/** Quiet, out-of-focus light behind everything. It gives the glass something to bend. */
@Composable
fun Wallpaper(modifier: Modifier = Modifier) {
  val dark = isSystemInDarkTheme(); val ground = MaterialTheme.colorScheme.background
  Canvas(modifier.fillMaxSize().background(ground)) {
    fun glow(x: Float, y: Float, r: Float, c: Color) = drawRect(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), Offset(size.width * x, size.height * y), size.width * r))
    if (dark) { glow(.95f, .02f, .9f, Color(0xFF1B2A44)); glow(.0f, .45f, .8f, Color(0xFF2A2036)); glow(.9f, .98f, .9f, Color(0xFF10302F)) }
    else { glow(.95f, .0f, .95f, Color(0xFFD5E3F7)); glow(.0f, .42f, .85f, Color(0xFFEDE1F0)); glow(.95f, .95f, .95f, Color(0xFFDDEDEA)) }
  }
}

/** What the bars need to know about the screen under them. */
class Chrome { var collapsed by mutableStateOf(false); var action by mutableStateOf<Action?>(null) }
/** The round button a screen puts at the top of the window. */
class Action(val icon: ImageVector, val label: String, val danger: Boolean, val enabled: Boolean, val run: () -> Unit)
@Composable
fun TopAction(icon: ImageVector, label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
  val chrome = LocalChrome.current; val run by rememberUpdatedState(onClick)
  DisposableEffect(icon, label, enabled, danger) {
    val mine = Action(icon, label, danger, enabled) { run() }
    chrome.action = mine
    onDispose { if (chrome.action === mine) chrome.action = null }
  }
}
val LocalChrome = staticCompositionLocalOf { Chrome() }
/** The screen's own title, fixed while it slides away. */
val LocalTitle = staticCompositionLocalOf { "" to true }

@Composable
fun pagePadding(): PaddingValues {
  val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(); val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  return PaddingValues(16.dp, top + if (LocalTitle.current.second) 14.dp else 66.dp, 16.dp, bottom + if (LocalTitle.current.second) 112.dp else 36.dp)
}

@Composable
fun BigTitle() { val t = LocalTitle.current.first; if (t.isNotEmpty()) Text(t, Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp), style = MaterialTheme.typography.headlineLarge) }

@Composable
fun Page(content: LazyListScope.() -> Unit) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
  val state = rememberLazyListState(); val chrome = LocalChrome.current; val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.roundToPx() }
  LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > edge }.collect { chrome.collapsed = it } }
  LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize().imePadding(), state, pagePadding(), verticalArrangement = Arrangement.spacedBy(16.dp)) { item { BigTitle() }; content() }
}

/** One rounded group on the wallpaper. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
  Column(modifier.fillMaxWidth().then(if (onClick != null) Modifier.press(onClick = onClick) else Modifier).clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .86f)).padding(18.dp), Arrangement.spacedBy(12.dp), content = content)

/** A list in one group, with hairlines between its rows. */
@Composable
fun Group(rows: List<@Composable () -> Unit>, inset: Int = 18) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .86f))) {
  rows.forEachIndexed { i, row -> if (i > 0) HorizontalDivider(Modifier.padding(start = inset.dp), .7.dp, MaterialTheme.colorScheme.outlineVariant); row() }
}

/** A tappable row that darkens under the finger, as lists do on iOS. */
@Composable
fun Cell(onClick: (() -> Unit)? = null, chevron: Boolean = onClick != null, content: @Composable RowScope.() -> Unit) {
  val source = remember { MutableInteractionSource() }; val down by source.collectIsPressedAsState()
  val shade by animateColorAsState(if (down) MaterialTheme.colorScheme.onSurface.copy(alpha = .08f) else Color.Transparent, label = "cell")
  Row(Modifier.fillMaxWidth().background(shade).then(if (onClick != null) Modifier.clickable(source, null, role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
    content()
    if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.padding(start = 4.dp).size(22.dp), MaterialTheme.colorScheme.outline)
  }
}

@Composable
fun Photo(url: String, size: Int, radius: Int = 14) = Box(Modifier.size(size.dp).clip(RoundedCornerShape(radius.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
  Icon(Icons.Rounded.Category, null, Modifier.size((size * .4f).dp), MaterialTheme.colorScheme.outline)
  if (url.isNotBlank()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)
@Composable fun Caption(text: String) = Text(text, Modifier.padding(horizontal = 18.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
@Composable fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Empty(text: String, icon: ImageVector = Icons.Rounded.Search) = Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
  Icon(icon, null, Modifier.size(52.dp), MaterialTheme.colorScheme.outline); Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The small coloured square of a settings row. */
@Composable
fun Bubble(icon: ImageVector, color: Color, size: Int = 32) = Box(Modifier.size(size.dp).background(Brush.verticalGradient(listOf(color.copy(alpha = .86f), color)), RoundedCornerShape((size * .28f).dp)), Alignment.Center) { Icon(icon, null, Modifier.size((size * .62f).dp), Color.White) }

@Composable
fun Initial(name: String, size: Int = 46) = Box(Modifier.size(size.dp).background(Brush.verticalGradient(listOf(Color(0xFFA7ADB9), Color(0xFF7C8391))), CircleShape), Alignment.Center) { Text(name.trim().take(1), color = Color.White, fontWeight = FontWeight.Medium, fontSize = (size * .44f).sp) }

@Composable
fun Line(label: String, value: String, color: Color = Color.Unspecified) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
  Text(label, Modifier.weight(1f)); Text(value, fontWeight = FontWeight.Medium, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color)
}

@Composable
fun Tag(text: String, color: Color) = Text(text, Modifier.background(color.copy(alpha = .13f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)

@Composable
fun Main(text: String, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
  val color = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
  Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).press(enabled, onClick = onClick).background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, CircleShape), Arrangement.Center, Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, null, Modifier.size(21.dp), color); Spacer(Modifier.width(8.dp)) }
    Text(text, Modifier.padding(vertical = 14.dp), color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
  }
}

@Composable
fun Second(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
  val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer
  Row(modifier.heightIn(min = 50.dp).press(enabled, onClick = onClick).graphicsLayer { alpha = if (enabled) 1f else .5f }.background(if (danger) color.copy(alpha = .1f) else MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.Center, Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp), color); Spacer(Modifier.width(8.dp)) }
    Text(text, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
fun Field(label: String, value: String, modifier: Modifier = Modifier, number: Boolean = false, lines: Int = 1, error: Boolean = false, onChange: (String) -> Unit) =
  TextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else Int.MAX_VALUE, isError = error, shape = RoundedCornerShape(16.dp), colors = plain(MaterialTheme.colorScheme.surfaceVariant),
    keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default)

@Composable
fun plain(ground: Color) = TextFieldDefaults.colors(focusedContainerColor = ground, unfocusedContainerColor = ground, errorContainerColor = ground, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent)

@Composable
fun SearchBox(value: String, label: String, onChange: (String) -> Unit) = TextField(value, onChange, Modifier.fillMaxWidth(), placeholder = { Text(label) }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = CircleShape,
  colors = plain(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)))

@Composable
fun Knob(value: Boolean, enabled: Boolean = true, label: String? = null, onChange: (Boolean) -> Unit) {
  val haptic = LocalHapticFeedback.current
  val x by animateDpAsState(if (value) 22.dp else 2.dp, spring(.68f, 520f), label = "knob")
  val track by animateColorAsState(if (value) Mint else MaterialTheme.colorScheme.surfaceContainerHighest, label = "track")
  Box(Modifier.size(56.dp, 44.dp).toggleable(value, remember { MutableInteractionSource() }, null, enabled, Role.Switch) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(it) }.then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier), Alignment.Center) {
    Box(Modifier.size(52.dp, 31.dp).graphicsLayer { alpha = if (enabled) 1f else .5f }.background(track, CircleShape)) { Box(Modifier.offset(x, 2.dp).size(28.dp, 27.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape)) }
  }
}

@Composable
fun Toggle(label: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Knob(value, enabled, label, onChange) }

/** A segmented control; the thumb slides to the chosen part. */
@Composable
fun Filters(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f), CircleShape).padding(3.dp)) {
  val part = maxWidth / options.size
  val x by animateDpAsState(part * options.indexOfFirst { it.first == selected }.coerceAtLeast(0), spring(.78f, 380f), label = "thumb")
  if (options.any { it.first == selected }) Box(Modifier.offset(x = x).size(part, 42.dp).shadow(3.dp, CircleShape, spotColor = Color.Black.copy(alpha = .4f)).background(if (isDark) Color(0xFF55555C) else Color.White, CircleShape))
  Row {
    options.forEach { (id, label) ->
      Box(Modifier.width(part).height(42.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(id) }.semantics { this.selected = selected == id }, Alignment.Center) {
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected == id) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 1)
      }
    }
  }
}

/** The iOS alert. Asks before anything that cannot be undone. */
@Composable
fun Confirm(text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = Dialog(onDismiss) {
  Column(Modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surface).padding(22.dp), Arrangement.spacedBy(18.dp)) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Second("ביטול", Modifier.weight(1f), onClick = onDismiss); Second(action, Modifier.weight(1f), danger = true) { onDismiss(); onConfirm() } }
  }
}

/** A photo with its details on a strip of glass over it. */
@Composable
fun Hero(url: String, height: Dp = 330.dp, onClick: (() -> Unit)? = null, corner: (@Composable BoxScope.(Backdrop) -> Unit)? = null, strip: @Composable ColumnScope.() -> Unit) {
  val b = rememberBackdrop()
  Box(Modifier.fillMaxWidth().height(height).then(if (onClick != null) Modifier.press(amount = .985f, onClick = onClick) else Modifier).clip(RoundedCornerShape(32.dp))) {
    Box(Modifier.fillMaxSize().backdrop(b).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
      Icon(Icons.Rounded.ViewInAr, null, Modifier.padding(bottom = 60.dp).size(76.dp), MaterialTheme.colorScheme.outline)
      if (url.isNotBlank()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    corner?.invoke(this, b)
    Glass(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth(), 24.dp, elevation = 0.dp, behind = b) { Column(Modifier.fillMaxWidth().padding(16.dp, 13.dp), Arrangement.spacedBy(3.dp), content = strip) }
  }
}

/** How many: minus, a number that can also be typed, and plus. At one, the minus removes the line. */
@Composable
fun Quantity(value: Int, onRemove: () -> Unit, onChange: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
  var text by remember(value) { mutableStateOf("$value") }
  IconButton({ if (value > 1) onChange(value - 1) else onRemove() }) { Icon(if (value > 1) Icons.Rounded.Remove else Icons.Rounded.DeleteOutline, if (value > 1) "פחות" else "הסרה") }
  BasicTextField(text, { v -> text = v.filter(Char::isDigit).take(4); text.toIntOrNull()?.takeIf { it > 0 }?.let(onChange) }, Modifier.width(58.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(vertical = 9.dp).semantics { contentDescription = "כמות" }, singleLine = true,
    textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
  IconButton({ if (value < 9999) onChange(value + 1) }) { Icon(Icons.Rounded.Add, "עוד") }
}

/** A small square figure. */
@Composable
fun RowScope.Stat(label: String, value: String, color: Color = Color.Unspecified) = Column(Modifier.weight(1f).background(MaterialTheme.colorScheme.surface.copy(alpha = .86f), RoundedCornerShape(24.dp)).padding(horizontal = 10.dp, vertical = 14.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
  Text(value, style = MaterialTheme.typography.titleLarge, color = color, maxLines = 1); Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** One line of an iOS form: the name on one side and the value, typed in place, on the other. */
@Composable
fun Input(label: String, value: String, number: Boolean = false, lines: Int = 1, error: Boolean = false, hint: String = "", ltr: Boolean = false, onChange: (String) -> Unit) {
  val color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
  val field: @Composable (Modifier, TextAlign) -> Unit = { modifier, align ->
    BasicTextField(value, onChange, modifier.semantics { contentDescription = label }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else Int.MAX_VALUE,
      textStyle = MaterialTheme.typography.bodyLarge.copy(color = color, textAlign = align, textDirection = if (ltr) androidx.compose.ui.text.style.TextDirection.Ltr else androidx.compose.ui.text.style.TextDirection.Content), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
      keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
      decorationBox = { inner -> Box(contentAlignment = if (align == TextAlign.Left) Alignment.CenterEnd else Alignment.TopStart) { if (value.isEmpty()) Text(hint, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, textAlign = align, maxLines = if (lines == 1) 1 else 3); inner() } })
  }
  if (lines == 1) Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, color = if (error) MaterialTheme.colorScheme.error else Color.Unspecified); Spacer(Modifier.width(14.dp)); field(Modifier.weight(1f).padding(vertical = 8.dp), TextAlign.Left)
  } else Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp), Arrangement.spacedBy(6.dp)) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); field(Modifier.fillMaxWidth(), TextAlign.Start)
  }
}

/** The same form line with a switch. */
@Composable
fun Switch(label: String, value: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Box(Modifier.padding(horizontal = 18.dp, vertical = 3.dp)) { Toggle(label, value, enabled, onChange) }

/** The phone's own bars, measured by the main window. A window over it is not always told about them, and then its lowest buttons would sit under the phone's. */
val LocalBars = androidx.compose.runtime.compositionLocalOf { PaddingValues(0.dp) }

/** Where open panels are drawn: on top of the app, in its own window, so they always know where the phone's buttons and keyboard are. */
val LocalStage = androidx.compose.runtime.staticCompositionLocalOf { androidx.compose.runtime.mutableStateListOf<@Composable () -> Unit>() }
@Composable
fun Stage(app: @Composable () -> Unit) {
  val open = remember { androidx.compose.runtime.mutableStateListOf<@Composable () -> Unit>() }
  CompositionLocalProvider(LocalStage provides open) { Box(Modifier.fillMaxSize()) {
    // While a panel is open the screen behind it is out of reach, also for screen readers.
    Box(if (open.isEmpty()) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics { }) { app() }
    open.toList().forEach { panel -> androidx.compose.runtime.key(panel) { panel() } }
  } }
}

/** A panel that rises from the bottom, for adding or changing one thing. */
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  val stage = LocalStage.current; val name by rememberUpdatedState(title); val close by rememberUpdatedState(onDismiss); val body by rememberUpdatedState(content)
  DisposableEffect(stage) { val panel: @Composable () -> Unit = { Rising(name, { close() }) { body() } }; stage.add(panel); onDispose { stage.remove(panel) } }
}
@Composable
private fun Rising(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  val rise = remember { androidx.compose.animation.core.Animatable(1f) }; val focus = androidx.compose.ui.platform.LocalFocusManager.current
  LaunchedEffect(Unit) { focus.clearFocus(); rise.animateTo(0f, spring(.86f, 420f)) }
  androidx.activity.compose.BackHandler(onBack = onDismiss)
  Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = .5f * (1f - rise.value).coerceIn(0f, 1f)) }.clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss).systemBarsPadding().imePadding(), Alignment.BottomCenter) {
    Column(Modifier.graphicsLayer { translationY = 120.dp.toPx() * rise.value; alpha = 1f - .7f * rise.value.coerceIn(0f, 1f) }.padding(8.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.background)
      .clickable(remember { MutableInteractionSource() }, null) { }.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
      Box(Modifier.size(38.dp, 5.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.size(44.dp).press(amount = .9f, onClick = onDismiss).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f), CircleShape), Alignment.Center) { Icon(Icons.Rounded.Close, "סגירה", Modifier.size(22.dp)) }
      }
      content()
    }
  }
}
