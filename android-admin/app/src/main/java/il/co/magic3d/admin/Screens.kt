package il.co.magic3d.admin

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.ceil

fun hexColor(hex: String) = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Gray)
private fun Double?.ok() = this != null && this >= 0

@Composable
private fun PushCard(store: Store, enablePush: () -> Unit) = Panel {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(if (store.pushError != null) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive, null, Modifier.size(30.dp), if (store.pushError != null) MaterialTheme.colorScheme.error else Accent)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(when { store.pushBusy -> "מפעיל התראות..."; store.pushError != null -> "ההתראות לא פועלות"; else -> "ההתראות כבויות" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
      Quiet(when { store.pushBusy -> "רושם את הטלפון ושולח התראת ניסיון. זה יכול לקחת עד דקה."; else -> store.pushError ?: "הפעילו כדי לקבל הודעה על כל הזמנה ותגובה." })
    }
  }
  if (store.pushBusy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Second(if (store.pushError != null) "ניסיון חוזר" else "הפעלת התראות", Modifier.fillMaxWidth(), onClick = enablePush)
}

/** A square widget, like the ones on an iOS home screen. */
@Composable
private fun RowScope.Widget(label: String, icon: ImageVector, color: Color, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.weight(1f).height(158.dp).press(onClick = onClick).background(MaterialTheme.colorScheme.surface.copy(alpha = .86f), RoundedCornerShape(28.dp)).padding(16.dp)) {
  Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(20.dp), color); Spacer(Modifier.width(6.dp)); Text(label, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1) }
  Spacer(Modifier.weight(1f)); content()
}

@Composable
private fun Count(value: Int) { val shown by animateIntAsState(value, tween(600), label = "count"); Text("$shown", style = MaterialTheme.typography.displayMedium) }

/** Orders that came in over the last seven days. */
@Composable
private fun Week(store: Store) {
  val days = (6 downTo 0).map { store.today.minusDays(it.toLong()) }
  val counts = remember(store.orders) { days.map { d -> store.orders.count { o -> !o.verifying && day(o.s("created_at")) == d } } }
  val top = maxOf(1, counts.max()); val grow = remember { Animatable(0f) }
  LaunchedEffect(Unit) { grow.animateTo(1f, tween(700)) }
  Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp), Alignment.Bottom) {
    days.forEachIndexed { i, d ->
      Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        Box(Modifier.width(9.dp).height((9 + 48f * counts[i] / top * grow.value).dp).background(if (counts[i] > 0) Accent else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
        Text(listOf("ב", "ג", "ד", "ה", "ו", "ש", "א")[d.dayOfWeek.value - 1], style = MaterialTheme.typography.labelSmall, color = if (i == 6) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

/** The photo of what has to be made next, with the details on a strip of glass over it. */
@Composable
private fun NextUp(store: Store, o: Row) {
  val b = rememberBackdrop(); val photo = o.photo(store); val left = daysLeft(o)
  Box(Modifier.size(252.dp, 318.dp).press { store.go("order:${o.id}") }.clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
    Box(Modifier.fillMaxSize().backdrop(b), Alignment.Center) {
      Wallpaper()
      if (photo.isBlank()) Icon(Icons.Rounded.ViewInAr, null, Modifier.padding(bottom = 60.dp).size(76.dp), MaterialTheme.colorScheme.outline) else AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    Glass(Modifier.align(Alignment.TopStart).padding(10.dp), elevation = 0.dp, behind = b) { Text(when { left < 0 -> "עבר הזמן"; left == 0 -> "היום"; left == 1 -> "נשאר יום"; else -> "נשארו $left ימים" }, Modifier.padding(13.dp, 6.dp), style = MaterialTheme.typography.titleSmall, color = if (left <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
    Glass(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth(), 23.dp, elevation = 0.dp, behind = b) {
      Column(Modifier.fillMaxWidth().padding(15.dp, 11.dp)) {
        Text(o.what(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${o.s("customer_name")} · ${if (o.needsQuote) "צריך הצעת מחיר" else money(o.n("final_price"))}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

@Composable
fun HomeScreen(store: Store, enablePush: () -> Unit) {
  val todo = store.orders.filter { it.canApprove || it.needsQuote }.sortedBy { it.s("created_at") }
  Page {
    item { Text(store.today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d בMMMM", java.util.Locale("he"))), Modifier.padding(horizontal = 4.dp).offset(y = (-14).dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium) }
    if (store.pushBusy || !store.pushOn && !store.loading) item { PushCard(store, enablePush) }
    (store.sale?.i("extra_days") ?: 0).let { extra -> if (extra > 0) item { Panel(onClick = { store.go("busy") }) { Row(verticalAlignment = Alignment.CenterVertically) { Bubble(Icons.Rounded.HourglassTop, Sun); Column(Modifier.weight(1f).padding(start = 14.dp)) { Text("מצב עמוס פועל", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold); Quiet("באתר מוצגים ${14 + extra} ימי עסקים") } } } } }
    val coming = store.orders.filter { it.s("pickup_at").isNotBlank() && it.s("picked_up_at").isBlank() && runCatching { OffsetDateTime.parse(it.s("pickup_at")).isAfter(OffsetDateTime.now().minusHours(3)) }.getOrDefault(false) }.sortedBy { OffsetDateTime.parse(it.s("pickup_at")).toInstant() }
    if (coming.isNotEmpty()) item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("באים לאסוף", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall); Visits(store, coming.take(5)) } }
    if (todo.isNotEmpty()) item {
      Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Text("להכין עכשיו", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall)
        // Runs to the edges of the screen, past the page's margins.
        LazyRow(Modifier.fillMaxWidth().layout { m, c -> val more = 32.dp.roundToPx(); val p = m.measure(c.copy(minWidth = c.maxWidth + more, maxWidth = c.maxWidth + more)); layout(c.maxWidth, p.height) { p.place(-more / 2, 0) } }, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(todo, { it.id }) { NextUp(store, it) } }
      }
    }
    item {
      val context = LocalContext.current
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Second("הזמנה חדשה", Modifier.weight(1f), Icons.Rounded.Add) { store.go("neworder") }
        Second("סריקת מדבקה", Modifier.weight(1f), Icons.Rounded.QrCodeScanner, !store.busy) { scan(context, store) }
      }
    }
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Widget("לטיפול", Icons.Rounded.ShoppingBag, Accent, { store.go("orders") }) { Count(todo.size); Quiet(if (todo.isEmpty()) "הכול טופל" else "הזמנות מחכות לך") }
        Widget("השבוע", Icons.Rounded.BarChart, MaterialTheme.colorScheme.onSurfaceVariant, { store.go("orders") }) { Week(store) }
      }
    }
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Widget("דירוג", Icons.Rounded.Star, Warn, { store.go("reviews") }) { Text(if (store.reviews.isEmpty()) "–" else String.format(java.util.Locale.US, "%.1f", store.reviews.map { it.i("rating") }.average()), style = MaterialTheme.typography.displayMedium); Quiet(if (store.reviews.size == 1) "תגובה אחת" else "${store.reviews.size} תגובות") }
        val out = store.products.count { !it.b("hidden") && (!it.b("in_stock") || it.i("stock_quantity") <= 0) }
        Widget("מלאי", Icons.Rounded.ViewInAr, if (out > 0) MaterialTheme.colorScheme.error else Good, { store.go("products") }) { Count(out); Quiet(if (out == 1) "מוצר שאזל" else "מוצרים שאזלו") }
      }
    }
    val unread = store.notes.filter { it.s("read_at").isBlank() }
    if (store.notes.isNotEmpty()) item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
          Text("מה חדש", style = MaterialTheme.typography.headlineSmall); if (unread.isNotEmpty()) TextButton({ store.markRead(unread.map { it.id }) }) { Text("סימון כנקרא") }
        }
        Group(store.notes.take(12).map { n -> {
          val new = n.s("read_at").isBlank()
          Cell({
            if (new) store.markRead(listOf(n.id))
            when (n.s("kind")) { "order", "quote", "pickup" -> store.go(if (store.orders.any { it.id == n.s("ref_id") }) "order:${n.s("ref_id")}" else "orders"); "review" -> store.go("reviews") }
          }, false) {
            Box(Modifier.size(9.dp).background(if (new) Accent else Color.Transparent, CircleShape)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(n.s("title"), style = MaterialTheme.typography.titleSmall, fontWeight = if (new) FontWeight.SemiBold else FontWeight.Normal); Text(n.s("body"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            Text(ago(n.s("created_at")), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        } }, 39)
      }
    }
  }
}

@Composable
private fun Stars(n: Int, size: Int = 18) = Row { repeat(5) { Icon(if (it < n) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(size.dp), if (it < n) Sun else MaterialTheme.colorScheme.outline) } }

/** Copies one review from the shop's Google page to the website, word for word. */
@Composable
private fun GoogleReviewSheet(store: Store, onDismiss: () -> Unit) = Sheet("ביקורת מגוגל", onDismiss) {
  var name by remember { mutableStateOf("") }; var stars by remember { mutableStateOf(5) }; var text by remember { mutableStateOf("") }; var ago by remember { mutableStateOf("") }
  val months = if (ago.isBlank()) 0 else ago.trim().toIntOrNull()?.takeIf { it in 0..240 }
  Row(Modifier.fillMaxWidth(), Arrangement.Center) { (1..5).forEach { n -> IconButton({ stars = n }) { Icon(if (n <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, "$n כוכבים", Modifier.size(32.dp), tint = Sun) } } }
  Group(listOf({ Input("שם הכותב", name) { name = it.take(100) } }, { Input("מה נכתב", text, lines = 3) { text = it.take(4000) } }, { Input("לפני כמה חודשים", ago, true, hint = "0", error = months == null) { ago = it.take(3) } }))
  Quiet("מעתיקים בדיוק כמו שנכתב בגוגל. הביקורת תופיע באתר בתוך כמה דקות.")
  Main("הוספה לאתר", !store.busy && name.isNotBlank() && months != null, Icons.Rounded.Check) {
    store.save("google_reviews", null, json("name" to name.trim(), "rating" to stars, "comment" to text.trim().ifBlank { null }, "written_on" to java.time.LocalDate.now().minusMonths(months!!.toLong()).toString()), "הביקורת נוספה לאתר", onDismiss) { store.loadReviews() }
  }
}

@Composable
fun ReviewsScreen(store: Store) {
  var remove by remember { mutableStateOf<Row?>(null) }; var photo by remember { mutableStateOf<String?>(null) }
  remove?.let { r -> Confirm("למחוק את התגובה של ${r.s("customer_name")}? אי אפשר לשחזר אותה.", "מחיקה", { remove = null }) { store.remove("customer_reviews", r.id, "התגובה נמחקה") { store.loadReviews(); store.loadNotes() } } }
  photo?.let { PhotoViewer(it) { photo = null } }
  var adding by remember { mutableStateOf(false) }; var drop by remember { mutableStateOf<Row?>(null) }
  if (adding) GoogleReviewSheet(store) { adding = false }
  drop?.let { r -> Confirm("להסיר מהאתר את הביקורת של ${r.s("name")}? בגוגל היא תישאר.", "הסרה", { drop = null }) { store.remove("google_reviews", r.id, "הביקורת הוסרה מהאתר") { store.loadReviews() } } }
  Page {
    item {
      val rows: List<@Composable () -> Unit> = store.googled.map<Row, @Composable () -> Unit> { r -> {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 10.dp, bottom = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) { Text(r.s("name"), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis); Stars(r.i("rating"), 14); if (r.s("comment").isNotBlank()) Quiet(r.s("comment")) }
          IconButton({ drop = r }, enabled = !store.busy) { Icon(Icons.Rounded.DeleteOutline, "הסרת הביקורת של ${r.s("name")}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
      } }
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading("ביקורות מגוגל שמופיעות באתר")
        if (rows.isNotEmpty()) Group(rows)
        Second("הוספת ביקורת מגוגל", Modifier.fillMaxWidth(), Icons.Rounded.Add, !store.busy) { adding = true }
      }
    }
    if (store.reviews.isNotEmpty()) item { Heading("תגובות שנכתבו באתר") }
    if (store.reviews.isEmpty() && !store.loading) item { Empty("עוד אין תגובות", Icons.Rounded.Star) }
    if (store.reviews.isNotEmpty()) item {
      val average = store.reviews.map { it.i("rating") }.average()
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(String.format(java.util.Locale.US, "%.1f", average), style = MaterialTheme.typography.displayLarge); Stars(Math.round(average).toInt(), 16); Text(if (store.reviews.size == 1) "תגובה אחת" else "${store.reviews.size} תגובות", style = MaterialTheme.typography.bodyMedium) }
          Spacer(Modifier.width(22.dp))
          Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
            (5 downTo 1).forEach { r ->
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$r", Modifier.width(18.dp), style = MaterialTheme.typography.labelMedium)
                Box(Modifier.weight(1f).height(8.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .12f), CircleShape)) { val part = store.reviews.count { it.i("rating") == r }.toFloat() / store.reviews.size; if (part > 0) Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(Sun, CircleShape)) }
              }
            }
          }
        }
      }
    }
    items(store.reviews, { it.id }) { r ->
      val image = r.s("image_url")
      val head: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Initial(r.s("customer_name"), 44); Spacer(Modifier.width(12.dp))
          Column(Modifier.weight(1f)) { Text(r.s("customer_name"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Stars(r.i("rating"), 17) }
          Text(ago(r.s("created_at")), style = MaterialTheme.typography.bodySmall)
        }
      }
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (image.isNotBlank()) Hero(image, 300.dp, { photo = image }) { head() }
        Panel {
          if (image.isBlank()) head()
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(r.s("comment").ifBlank { "דירוג בלי טקסט" }, Modifier.weight(1f).padding(bottom = 10.dp), style = MaterialTheme.typography.bodyLarge, color = if (r.s("comment").isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
            IconButton({ remove = r }, enabled = !store.busy) { Icon(Icons.Rounded.DeleteOutline, "מחיקת התגובה של ${r.s("customer_name")}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
          }
        }
      }
    }
  }
}

@Composable
fun ProductsScreen(store: Store) {
  var query by rememberSaveable { mutableStateOf("") }
  var filter by rememberSaveable { mutableStateOf("all") }
  val shown = store.products.filter { (query.isBlank() || query.trim().lowercase() in it.s("name").lowercase()) && when (filter) { "in" -> it.b("in_stock") && !it.b("hidden"); "out" -> !it.b("in_stock"); "hidden" -> it.b("hidden"); else -> true } }
  val state = rememberLazyGridState(); val chrome = LocalChrome.current; val edge = with(LocalDensity.current) { 44.dp.roundToPx() }
  LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > edge }.collect { chrome.collapsed = it } }
  var count by remember { mutableStateOf<Row?>(null) }
  count?.let { StockSheet(store, it) { count = null } }
  TopAction(Icons.Rounded.Add, "מוצר חדש") { store.go("product:") }
  Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    // As many columns as the screen has room for.
    LazyVerticalGrid(GridCells.Adaptive(155.dp), Modifier.widthIn(max = 1000.dp).fillMaxSize().imePadding(), state, pagePadding(), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      item(span = { GridItemSpan(maxLineSpan) }) { BigTitle() }
      item(span = { GridItemSpan(maxLineSpan) }) { SearchBox(query, "חיפוש") { query = it } }
      item(span = { GridItemSpan(maxLineSpan) }) { Filters(listOf("all" to "הכול", "in" to "זמין", "out" to "אזל", "hidden" to "מוסתר"), filter) { filter = it } }
      if (shown.isEmpty() && !store.loading) item(span = { GridItemSpan(maxLineSpan) }) { Empty("לא נמצאו מוצרים") }
      items(shown, { it.id }) { p ->
        val b = rememberBackdrop()
        Column(Modifier.press { store.go("product:${p.id}") }) {
          Box(Modifier.fillMaxWidth().aspectRatio(.86f).clip(RoundedCornerShape(26.dp))) {
            Box(Modifier.fillMaxSize().backdrop(b).background(MaterialTheme.colorScheme.surface), Alignment.Center) {
              Icon(Icons.Rounded.ViewInAr, null, Modifier.size(46.dp), MaterialTheme.colorScheme.outline)
              if (p.s("image_url").isNotBlank()) AsyncImage(p.s("image_url"), null, Modifier.fillMaxSize().graphicsLayer { alpha = if (p.b("in_stock") && !p.b("hidden")) 1f else .55f }, contentScale = ContentScale.Crop)
            }
            val mark = when { p.b("hidden") -> "מוסתר"; !p.b("in_stock") -> "אזל"; p.i("discount_percent") > 0 -> "${p.i("discount_percent")}% הנחה"; else -> "" }
            if (mark.isNotEmpty()) Glass(Modifier.align(Alignment.TopStart).padding(9.dp), elevation = 0.dp, behind = b) { Text(mark, Modifier.padding(11.dp, 5.dp), style = MaterialTheme.typography.labelMedium) }
          }
          Text(p.s("name"), Modifier.padding(start = 4.dp, end = 4.dp, top = 9.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(money(p.n("price")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Row(Modifier.press(amount = .94f) { count = p }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (p.i("stock_quantity") <= 0) "אין במלאי" else "נשארו ${p.i("stock_quantity")}", style = MaterialTheme.typography.bodyMedium, color = if (p.i("stock_quantity") <= 0) MaterialTheme.colorScheme.error else Accent); Icon(Icons.Rounded.Edit, "עדכון המלאי: ${p.s("name")}", Modifier.padding(start = 5.dp).size(15.dp), Accent) } }
            Knob(p.b("in_stock"), !store.busy, "זמין להזמנה: ${p.s("name")}") { v -> if (v && p.i("stock_quantity") <= 0) count = p else store.save("products", p.id, json("in_stock" to v), if (v) "סומן כזמין" else "סומן כאזל", reload = store::loadProducts) }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductScreen(store: Store, id: String) {
  val p = if (id.isBlank()) Row(json("in_stock" to true, "color_slots" to 1, "colors" to store.colors.map { it.s("hex") })) else store.products.find { it.id == id } ?: return Empty("המוצר לא נמצא")
  val context = LocalContext.current
  var name by remember { mutableStateOf(p.s("name")) }
  var description by remember { mutableStateOf(p.s("description")) }
  var price by remember { mutableStateOf(if (id.isBlank()) "" else num(p.n("price"))) }
  var cost by remember { mutableStateOf(if (id.isBlank()) "" else num(p.n("cost_price"))) }
  var stock by remember { mutableStateOf(if (id.isBlank()) "" else p.i("stock_quantity").toString()) }
  var discount by remember { mutableStateOf(p.i("discount_percent").toString()) }
  var link by remember { mutableStateOf(p.s("print_link")) }
  var hours by remember { mutableStateOf(store.hours[id]?.let(::num).orEmpty()) }; val vHours = hours.amount()
  var image by remember { mutableStateOf(p.s("image_url")) }
  var inStock by remember { mutableStateOf(p.b("in_stock")) }
  var hidden by remember { mutableStateOf(p.b("hidden")) }
  var text by remember { mutableStateOf(p.b("allow_custom_text")) }
  var picture by remember { mutableStateOf(p.b("allow_custom_image")) }
  var slots by remember { mutableIntStateOf(p.i("color_slots").coerceIn(1, 3)) }
  var chosen by remember { mutableStateOf(p.list("colors")) }
  var remove by remember { mutableStateOf(false) }
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) store.act("התמונה הועלתה. לחצו שמירה.") {
      val type = context.contentResolver.getType(uri) ?: "image/jpeg"
      val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
      if (type !in listOf("image/jpeg", "image/png", "image/webp")) throw ApiError(400, "אפשר להעלות JPG, PNG או WebP")
      if (bytes.size > 10 * 1024 * 1024) throw ApiError(400, "התמונה גדולה מ־10 מגה")
      image = store.api.uploadImage(bytes, type)
    }
  }
  if (remove) Confirm("למחוק את ${p.s("name")}? אי אפשר לשחזר. אפשר גם רק להסתיר אותו מהחנות.", "מחיקה", { remove = false }) { store.removeProduct(id) { store.back() } }
  var model by remember { mutableStateOf(false) }
  if (model) ModelViewer(p.s("name"), chosen.firstOrNull()?.let(::hexColor) ?: Color(0xFFB8BCC6), { model = false }) { store.productModel(id) }
  val vPrice = price.amount(); val vCost = cost.ifBlank { "0" }.amount(); val vStock = stock.ifBlank { "0" }.toIntOrNull(); val vDiscount = discount.ifBlank { "0" }.toIntOrNull()
  val valid = name.isNotBlank() && vPrice.ok() && vCost.ok() && vStock != null && vStock >= 0 && vDiscount != null && vDiscount in 0..100 && (hours.isBlank() || vHours != null && vHours > 0 && vHours <= 1000)
  val save = {
    val row = json("name" to name.trim(), "description" to description.ifBlank { null }, "price" to vPrice, "cost_price" to vCost, "stock_quantity" to vStock, "discount_percent" to vDiscount, "in_stock" to inStock, "hidden" to hidden,
      "colors" to chosen, "color_slots" to slots, "allow_custom_text" to text, "allow_custom_image" to picture, "print_link" to link.trim().ifBlank { null }, "image_url" to image.ifBlank { null })
    if (id.isBlank()) row.put("category", "general")
    store.act("המוצר נשמר", { store.back() }, { store.loadProducts(); store.loadPrivate() }) { if (id.isBlank()) store.api.insert("products", row) else { store.api.update("products", "id=eq.$id", row); store.saveHours(id, vHours) } }
  }
  val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
  TopAction(Icons.Rounded.Check, "שמירת המוצר", valid && !store.busy) { save() }
  Page {
    item {
      Hero(image, 380.dp, if (store.busy) null else choose, corner = { b ->
        Glass(Modifier.align(Alignment.TopStart).padding(12.dp), elevation = 0.dp, behind = b) {
          Row(Modifier.padding(15.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)); Text(if (image.isBlank()) "הוספת תמונה" else "החלפת תמונה", style = MaterialTheme.typography.titleSmall) }
        }
      }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) { Text(name.ifBlank { "שם המוצר" }, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(if (hidden) "מוסתר מהחנות" else if (inStock) "${vStock ?: 0} במלאי" else "לא זמין להזמנה", style = MaterialTheme.typography.bodyMedium) }
          if (vPrice.ok()) Text(money(vPrice!! * (100 - (vDiscount ?: 0)) / 100), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.headlineSmall)
        }
      }
    }
    if (p.b("has_stl")) item { Second("צפייה במודל התלת־ממד", Modifier.fillMaxWidth(), Icons.Rounded.ViewInAr) { model = true } }
    item { Group(listOf({ Input("שם", name, hint = "שם המוצר") { name = it } }, { Input("תיאור", description, lines = 3, hint = "מה מיוחד במוצר") { description = it } })) }
    item { Group(listOf(
      { Input("מחיר ללקוח ₪", price, true, error = price.isNotBlank() && !vPrice.ok(), hint = "0") { price = it } },
      { Input("עלות הכנה ₪", cost, true, error = !vCost.ok(), hint = "0") { cost = it } },
      *(if (id.isBlank()) emptyArray() else arrayOf<@Composable () -> Unit>({ Input("שעות הדפסה", hours, true, error = hours.isNotBlank() && (vHours == null || vHours <= 0), hint = "0") { hours = it } })),
      { Input("הנחה %", discount, true, error = vDiscount == null || vDiscount !in 0..100, hint = "0") { discount = it } })) }
    if (vPrice.ok() && vPrice!! > 0 && vCost.ok()) item { val profit = vPrice * (100 - (vDiscount ?: 0)) / 100 - vCost!!; Caption("רווח על כל יחידה: ${money(profit)}") }
    item { Group(listOf(
      { Input("כמות במלאי", stock, true, error = vStock == null || vStock < 0, hint = "0") { stock = it } },
      { Switch("זמין להזמנה", inStock) { inStock = it } }, { Switch("מוסתר מהחנות", hidden) { hidden = it } })) }
    item {
      Panel {
        Heading("צבעים")
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          store.colors.distinctBy { it.s("hex").lowercase() }.forEach { c ->
            val on = chosen.any { it.equals(c.s("hex"), true) }; val shade = hexColor(c.s("hex"))
            Column(Modifier.width(56.dp).press(amount = .9f) { chosen = if (on) chosen.filterNot { it.equals(c.s("hex"), true) } else chosen + c.s("hex") }.semantics(true) { selected = on }, Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
              Box(Modifier.size(52.dp).border(if (on) 3.dp else 0.dp, if (on) Accent else Color.Transparent, CircleShape).padding(if (on) 6.dp else 3.dp).background(shade, CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape), Alignment.Center) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), if (shade.luminance() > .55f) Color.Black else Color.White) }
              Text(c.s("name"), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
        Quiet("כמה צבעים הלקוח בוחר")
        Filters(listOf("1" to "1", "2" to "2", "3" to "3"), slots.toString()) { slots = it.toInt() }
      }
    }
    item { Group(listOf({ Switch("הלקוח מוסיף כיתוב", text) { text = it } }, { Switch("הלקוח מוסיף תמונה", picture) { picture = it } })) }
    item { Group(buildList<@Composable () -> Unit> { add { Input("קובץ הדפסה", link, hint = "https://", ltr = true) { link = it } }; if (link.startsWith("https://")) add { Cell({ context.open(link) }) { Icon(Icons.Rounded.Print, null, tint = Accent); Text("פתיחת הקובץ", Modifier.weight(1f).padding(start = 12.dp), color = Accent) } } }) }
    item { Main(if (store.busy) "שומר..." else "שמירה", valid && !store.busy, Icons.Rounded.Check) { save() } }
    if (id.isNotBlank()) item { Second("שכפול המוצר", Modifier.fillMaxWidth(), Icons.Rounded.ContentCopy, !store.busy) { store.copyProduct(p) } }
    if (id.isNotBlank()) item { Second("מחיקת המוצר", Modifier.fillMaxWidth(), Icons.Rounded.Delete, !store.busy, true) { remove = true } }
  }
}

@Composable
fun Swatch(hex: String, size: Int = 32) = Box(Modifier.size(size.dp).clip(CircleShape).background(hexColor(hex)).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))

@Composable
fun MoreScreen(store: Store) = Page {
  fun rows(vararg all: Triple<String, String, Pair<ImageVector, Color>>): List<@Composable () -> Unit> = all.map { (id, label, look) -> { Cell({ store.go(id) }) { Bubble(look.first, look.second); Text(label, Modifier.weight(1f).padding(start = 14.dp)) } } }
  item { Group(rows(Triple("customers", "לקוחות", Icons.Rounded.People to Sky), Triple("finance", "כספים", Icons.Rounded.Payments to Mint), Triple("promote", "מה כדאי לקדם", Icons.Rounded.TrendingUp to Violet), Triple("calculator", "מחשבון הדפסה", Icons.Rounded.Calculate to Steel)), 64) }
  item { Group(rows(Triple("pickup", "שעות איסוף", Icons.Rounded.Schedule to Sky), Triple("busy", "אני עמוס", Icons.Rounded.HourglassTop to Sun), Triple("printer", "מדפסת מדבקות", Icons.Rounded.Print to Steel)), 64) }
  item { Group(rows(Triple("colors", "צבעים", Icons.Rounded.Palette to Pink), Triple("materials", "חומרים", Icons.Rounded.Layers to Cyan), Triple("sale", "מבצע", Icons.Rounded.LocalOffer to Coral), Triple("suggestion", "הצעת היום", Icons.Rounded.Lightbulb to Sun)), 64) }
  item { Group(rows(Triple("settings", "הגדרות", Icons.Rounded.Settings to Steel)), 64) }
}

private val MONTHS = listOf("ינואר", "פברואר", "מרץ", "אפריל", "מאי", "יוני", "יולי", "אוגוסט", "ספטמבר", "אוקטובר", "נובמבר", "דצמבר")

@Composable
fun FinanceScreen(store: Store) {
  var month by remember { mutableStateOf(store.today.withDayOfMonth(1)) }
  var add by remember { mutableStateOf(false) }
  var remove by remember { mutableStateOf<Row?>(null) }
  remove?.let { t -> Confirm("למחוק את הרשומה ${t.s("description")}?", "מחיקה", { remove = null }) { store.remove("business_transactions", t.id, "הרשומה נמחקה", reload = store::loadTransactions) } }
  if (add) {
    var type by remember { mutableStateOf("expense") }; var what by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; val v = amount.amount()
    Sheet("${MONTHS[month.monthValue - 1]}: רשומה חדשה", { add = false }) {
      Filters(listOf("expense" to "הוצאה", "income" to "הכנסה"), type) { type = it }
      Group(listOf({ Input("על מה", what, hint = "גלילי חומר") { what = it } }, { Input("סכום ₪", amount, true, hint = "0") { amount = it } }))
      Main("הוספה", !store.busy && what.isNotBlank() && v != null && v > 0, Icons.Rounded.Add) {
        store.save("business_transactions", null, json("description" to what.trim(), "amount" to v, "type" to type, "month" to month.monthValue, "year" to month.year), "נוסף", { add = false }, store::loadTransactions)
      }
    }
  }
  TopAction(Icons.Rounded.Add, "רשומה חדשה") { add = true }
  // A deleted order that was really paid is still money; a deleted test order never was.
  val done = store.history.filter { it.done && (it.s("deleted_at").isBlank() || it.s("green_invoice_status") == "paid") }
  val income = done.sumOf { it.n("final_price") }
  val costs = done.sumOf { o -> o.rows("items").sumOf { i -> (store.products.find { it.id == i.s("productId") }?.n("cost_price") ?: 0.0) * maxOf(1, i.i("quantity")) } }
  fun sum(rows: List<Row>, kind: String) = rows.filter { it.s("type") == kind }.sumOf { it.n("amount") }
  val extra = sum(store.transactions, "income"); val spent = sum(store.transactions, "expense")
  val records = store.transactions.filter { it.i("month") == month.monthValue && it.i("year") == month.year }
  fun orders(m: java.time.LocalDate) = done.filter { o -> day(o.s("confirmed_at").ifBlank { o.s("created_at") })?.withDayOfMonth(1) == m }.sumOf { it.n("final_price") }
  val months = (5 downTo 0).map { store.today.withDayOfMonth(1).minusMonths(it.toLong()) }
  val bars = months.map { m -> orders(m) + sum(store.transactions.filter { it.i("month") == m.monthValue && it.i("year") == m.year }, "income") }
  Page {
    item {
      Panel {
        Column { Text("רווח נקי", style = MaterialTheme.typography.titleMedium); Text(money(income + extra - costs - spent), style = MaterialTheme.typography.displayMedium) }
        val top = maxOf(1.0, bars.max())
        Row(Modifier.fillMaxWidth().height(116.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
          months.forEachIndexed { i, m ->
            Column(Modifier.weight(1f).press(amount = .93f) { month = m }, Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
              Box(Modifier.fillMaxWidth().height((8 + 82 * bars[i] / top).dp).background(if (m == month) Good else MaterialTheme.colorScheme.onSurface.copy(alpha = .22f), RoundedCornerShape(10.dp)))
              Text(MONTHS[m.monthValue - 1].take(3) + if (MONTHS[m.monthValue - 1].length > 3) "׳" else "", style = MaterialTheme.typography.labelSmall, fontWeight = if (m == month) FontWeight.Bold else FontWeight.Normal)
            }
          }
        }
      }
    }
    item {
      Group(listOf<Pair<Triple<String, ImageVector, Color>, Double>>(Triple("הכנסות מהזמנות", Icons.Rounded.ShoppingBag, Mint) to income, Triple("הכנסות נוספות", Icons.Rounded.AddCard, Cyan) to extra, Triple("עלות ייצור", Icons.Rounded.ViewInAr, Sun) to -costs, Triple("הוצאות", Icons.Rounded.Payments, Coral) to -spent).map { (look, v) -> {
        Cell { Bubble(look.second, look.third); Text(look.first, Modifier.weight(1f).padding(start = 14.dp)); Text(money(v), fontWeight = FontWeight.SemiBold) }
      } }, 64)
    }
    if (done.any { it.s("green_invoice_status") == "sandbox_paid" }) item { Caption("הסכום כולל גם הזמנות בדיקה שלא חויבו באמת.") }
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        IconButton({ month = month.minusMonths(1) }) { Icon(Icons.Rounded.ChevronRight, "החודש הקודם") }
        Text("${MONTHS[month.monthValue - 1]} ${month.year}", style = MaterialTheme.typography.headlineSmall)
        IconButton({ month = month.plusMonths(1) }) { Icon(Icons.Rounded.ChevronLeft, "החודש הבא") }
      }
    }
    item { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Stat("הזמנות", money(orders(month)), Good); Stat("הכנסות", money(sum(records, "income"))); Stat("הוצאות", money(sum(records, "expense")), MaterialTheme.colorScheme.error) } }
    item { val context = LocalContext.current; Second("שליחת החודש כטבלה", Modifier.fillMaxWidth(), Icons.Rounded.Share) { exportMonth(context, store, month, "Magic 3D: ${MONTHS[month.monthValue - 1]} ${month.year}") } }
    if (records.isEmpty()) item { Second("הוספת הוצאה או הכנסה", Modifier.fillMaxWidth(), Icons.Rounded.Add) { add = true } }
    else item { Group(records.map { t -> {
      Cell {
        val plus = t.s("type") == "income"
        Bubble(if (plus) Icons.Rounded.SouthWest else Icons.Rounded.NorthEast, if (plus) Mint else Coral); Text(t.s("description"), Modifier.weight(1f).padding(start = 14.dp)); Text(money(if (plus) t.n("amount") else -t.n("amount")), color = if (plus) Good else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
        IconButton({ remove = t }) { Icon(Icons.Rounded.DeleteOutline, "מחיקת ${t.s("description")}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
      }
    } }, 64) }
  }
}

private val PALETTE = listOf("#FFFFFF", "#D9D9D6", "#8E9093", "#1A1A1A", "#7A4B2A", "#D8B589", "#E53E3E", "#B3162B", "#F28C28", "#F6C945", "#D4A017", "#38A169", "#1E7F43", "#4FD1C5", "#7CC4F5", "#3182CE", "#23408E", "#805AD5", "#ED64A6", "#F7B9D4")

@Composable
fun ColorsScreen(store: Store) {
  var edit by remember { mutableStateOf<Row?>(null) }
  var remove by remember { mutableStateOf<Row?>(null) }
  remove?.let { c -> Confirm("למחוק את הצבע ${c.s("name")}?", "מחיקה", { remove = null }) { store.remove("available_colors", c.id, "הצבע נמחק", reload = store::loadColors) } }
  edit?.let { c ->
    var name by remember(c) { mutableStateOf(c.s("name")) }; var en by remember(c) { mutableStateOf(c.s("name_en")) }; var hex by remember(c) { mutableStateOf(c.s("hex").ifBlank { "#3182CE" }) }
    var qty by remember(c) { mutableStateOf(if (c.id.isBlank()) "" else c.i("quantity").toString()) }; var material by remember(c) { mutableStateOf(c.s("material_type").ifBlank { "PLA" }) }
    val ok = name.isNotBlank() && Regex("#[0-9a-fA-F]{6}").matches(hex) && (qty.ifBlank { "0" }.toIntOrNull() ?: -1) >= 0
    Sheet(if (c.id.isBlank()) "צבע חדש" else c.s("name"), { edit = null }) {
      Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(28.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(hexColor(hex).copy(alpha = .82f).compositeOver(Color.White), hexColor(hex), hexColor(hex).copy(alpha = .86f).compositeOver(Color.Black)))).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp)))
      LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(PALETTE) { h -> Box(Modifier.size(44.dp).press(amount = .88f) { hex = h }.border(if (hex.equals(h, true)) 3.dp else 1.dp, if (hex.equals(h, true)) Accent else MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(5.dp).background(hexColor(h), CircleShape)) } }
      Group(listOf({ Input("שם", name, hint = "כחול") { name = it } }, { Input("שם באנגלית", en, hint = "Blue", ltr = true) { en = it } }, { Input("קוד צבע", hex, ltr = true, error = !Regex("#[0-9a-fA-F]{6}").matches(hex)) { hex = it.trim() } },
        { Input("גלילים במלאי", qty, true, hint = "0") { qty = it } }, { Input("חומר", material, ltr = true) { material = it } }))
      Main("שמירה", ok && !store.busy, Icons.Rounded.Check) {
        val row = json("name" to name.trim(), "name_en" to en.trim().ifBlank { name.trim() }, "hex" to hex, "quantity" to qty.ifBlank { "0" }.toInt(), "material_type" to material.trim())
        if (c.id.isBlank()) row.put("sort_order", (store.colors.maxOfOrNull { it.i("sort_order") } ?: 0) + 1)
        store.save("available_colors", c.id.ifBlank { null }, row, "הצבע נשמר", { edit = null }, store::loadColors)
      }
      if (c.id.isNotBlank()) Second("מחיקת הצבע", Modifier.fillMaxWidth(), Icons.Rounded.DeleteOutline, !store.busy, true) { edit = null; remove = c }
    }
  }
  TopAction(Icons.Rounded.Add, "צבע חדש") { edit = Row(json()) }
  Page {
    if (store.colors.isEmpty() && !store.loading) item { Empty("עוד אין צבעים", Icons.Rounded.Palette) }
    items(store.colors.chunked(2), { it.first().id }) { pair ->
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        pair.forEach { c ->
          val shade = hexColor(c.s("hex")); val b = rememberBackdrop()
          Box(Modifier.weight(1f).height(158.dp).press { edit = c }.clip(RoundedCornerShape(30.dp))) {
            Box(Modifier.fillMaxSize().backdrop(b).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(shade.copy(alpha = .78f).compositeOver(Color.White), shade, shade.copy(alpha = .84f).compositeOver(Color.Black)))))
            Glass(Modifier.align(Alignment.BottomCenter).padding(8.dp).fillMaxWidth(), 23.dp, tint = MaterialTheme.colorScheme.surface.copy(alpha = .62f), elevation = 0.dp, behind = b) {
              Column(Modifier.fillMaxWidth().padding(14.dp, 9.dp)) { Text(c.s("name"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (c.i("quantity") == 0) "אזל" else if (c.i("quantity") == 1) "גליל אחד" else "${c.i("quantity")} גלילים", style = MaterialTheme.typography.bodySmall, color = if (c.i("quantity") == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
            }
          }
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
      }
    }
  }
}

@Composable
fun MaterialsScreen(store: Store) {
  var edit by remember { mutableStateOf<Row?>(null) }
  edit?.let { m ->
    var name by remember(m) { mutableStateOf(m.s("name")) }; var description by remember(m) { mutableStateOf(m.s("description")) }; var rules by remember(m) { mutableStateOf(m.list("care_rules").joinToString("\n")) }
    Sheet(m.s("code"), { edit = null }) {
      Group(listOf({ Input("שם", name) { name = it } }, { Input("תיאור", description, lines = 3) { description = it } }, { Input("הוראות שימוש, אחת בכל שורה", rules, lines = 4) { rules = it } }))
      Main("שמירה", name.isNotBlank() && !store.busy, Icons.Rounded.Check) { store.save("materials", m.id, json("name" to name.trim(), "description" to description, "care_rules" to rules.lines().map { it.trim() }.filter { it.isNotEmpty() }), "החומר נשמר", { edit = null }, store::loadMaterials) }
    }
  }
  Page {
    if (store.materials.isEmpty() && !store.loading) item { Empty("אין חומרים", Icons.Rounded.Layers) }
    itemsIndexed(store.materials, { _, m -> m.id }) { i, m ->
      Box(Modifier.press(amount = .985f) { edit = m }) {
        Panel {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(m.s("code"), style = MaterialTheme.typography.headlineMedium); Text(m.s("name"), style = MaterialTheme.typography.titleSmall) }
            Knob(m.b("active"), !store.busy, "מוצג באתר: ${m.s("name")}") { v -> store.save("materials", m.id, json("active" to v), if (v) "החומר מוצג באתר" else "החומר הוסתר מהאתר", reload = store::loadMaterials) }
          }
          if (m.s("description").isNotBlank()) Text(m.s("description"), maxLines = 3, overflow = TextOverflow.Ellipsis)
          m.list("care_rules").take(3).forEach { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(17.dp), Good); Text(it, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium) } }
        }
      }
    }
  }
}

@Composable
private fun DateRow(label: String, iso: String, onChange: (String) -> Unit) {
  val context = LocalContext.current
  Cell({
    val now = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() }.getOrDefault(LocalDateTime.now())
    DatePickerDialog(context, { _, y, m, d -> TimePickerDialog(context, { _, h, min -> onChange(LocalDateTime.of(y, m + 1, d, h, min).atZone(ZoneId.systemDefault()).toOffsetDateTime().toString()) }, now.hour, now.minute, true).show() }, now.year, now.monthValue - 1, now.dayOfMonth).show()
  }, false) {
    Text(label, Modifier.weight(1f)); Text(time(iso).ifBlank { "ללא" }, color = Accent)
    if (iso.isNotBlank()) IconButton({ onChange("") }) { Icon(Icons.Rounded.Close, "ניקוי $label", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
  }
}

@Composable
fun SaleScreen(store: Store) {
  val s = store.sale ?: return if (store.loading) Unit else Empty("אין הגדרות מבצע")
  var on by remember { mutableStateOf(s.b("is_active")) }; var he by remember { mutableStateOf(s.s("sale_text_he")) }; var en by remember { mutableStateOf(s.s("sale_text_en")) }
  var percent by remember { mutableIntStateOf(s.i("discount_percent").coerceIn(0, 100)) }; var from by remember { mutableStateOf(s.s("start_date")) }; var to by remember { mutableStateOf(s.s("end_date")) }
  var sure by remember { mutableStateOf(false) }
  val save = { store.save("sale_settings", s.id, json("is_active" to on, "sale_text_he" to he, "sale_text_en" to en, "discount_percent" to percent, "start_date" to from.ifBlank { null }, "end_date" to to.ifBlank { null }), "המבצע נשמר", reload = store::loadSettings) }
  if (sure) Confirm("הנחה של $percent% על כל החנות. להפעיל?", "הפעלה", { sure = false }, save)
  Page {
    item {
      Panel {
        Text(if (on) "המבצע פעיל" else "המבצע כבוי", style = MaterialTheme.typography.titleMedium, color = if (on) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text(ltr("$percent%"), style = MaterialTheme.typography.displayLarge)
        Text(he.ifBlank { "הטקסט שיופיע באתר" }, style = MaterialTheme.typography.titleLarge)
        Slider(percent.toFloat(), { percent = Math.round(it / 5) * 5 }, Modifier.fillMaxWidth(), valueRange = 0f..90f)
      }
    }
    item { Group(listOf({ Switch("המבצע פעיל", on) { on = it } }, { Input("הנחה מדויקת %", percent.toString(), true) { v -> percent = (v.filter(Char::isDigit).take(3).toIntOrNull() ?: 0).coerceIn(0, 100) } })) }
    item { Group(listOf({ Input("טקסט בעברית", he) { he = it } }, { Input("טקסט באנגלית", en, ltr = true) { en = it } })) }
    item { Group(listOf({ DateRow("מתחיל", from) { from = it } }, { DateRow("נגמר", to) { to = it } })) }
    item { Main("שמירה", !store.busy, Icons.Rounded.Check) { if (on && percent >= 50) sure = true else save() } }
  }
}

@Composable
fun SuggestionScreen(store: Store) {
  val context = LocalContext.current
  var photo by remember { mutableStateOf<String?>(null) }
  photo?.let { PhotoViewer(it) { photo = null } }
  val s = store.suggestion?.let(::Row)
  Page {
    if (s == null) item {
      Panel {
        Icon(Icons.Rounded.Lightbulb, null, Modifier.size(52.dp), Warn)
        Text("רעיון חדש למוצר", style = MaterialTheme.typography.headlineSmall)
        Text("מחפשים מודל פופולרי שהמעצב שלו מתיר למכור, ומחשבים עלות ומחיר.")
      }
    } else {
      item { Hero(s.s("image_url"), 380.dp, s.s("image_url").ifBlank { null }?.let { url -> { photo = url } }) { Text(s.s("name"), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOf(s.s("kind_he"), s.s("author")).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium) } }
      item { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Stat("מחיר מומלץ", money(s.n("recommended_price")), Accent); Stat("עלות משוערת", money(s.n("estimated_cost"))); Stat("רווח", money(s.n("estimated_profit")), Good) } }
      item { Panel { Line("זמן הדפסה משוער", "${num(s.n("estimated_print_hours"))} שעות"); Line("חומר משוער", "${s.i("estimated_grams")} גרם"); Line("רישיון", ltr(s.s("license_name"))); if (s.s("reason").isNotBlank()) Quiet(s.s("reason"))
        s.s("source_url").takeIf { it.startsWith("https://") }?.let { url -> Second("המודל וההורדה באתר המקור", Modifier.fillMaxWidth(), Icons.Rounded.OpenInNew) { context.open(url) } } } }
      item { Main("הוספה כטיוטה מוסתרת", !store.busy, Icons.Rounded.Add) { store.importSuggestion() } }
    }
    item { if (s == null) Main(if (store.busy) "מחפש..." else "חיפוש הצעה", !store.busy, Icons.Rounded.Lightbulb) { store.suggest() } else Second(if (store.busy) "מחפש..." else "הצעה אחרת", Modifier.fillMaxWidth(), Icons.Rounded.Refresh, !store.busy) { store.suggest() } }
  }
}

@Composable
fun CalculatorScreen(store: Store) {
  var weight by rememberSaveable { mutableStateOf("") }; var hours by rememberSaveable { mutableStateOf("") }; var minutes by rememberSaveable { mutableStateOf("") }
  var query by remember { mutableStateOf("") }; var chosen by remember { mutableStateOf<Row?>(null) }
  fun n(v: String) = (v.amount() ?: 0.0).coerceAtLeast(0.0)
  // Same figures as the calculator on the website.
  val h = n(hours) + n(minutes) / 60; val material = 55.0 / 1000 * n(weight); val power = 0.2 * 0.65 * h; val risk = (material + power) * 0.15
  val cost = material + power + risk + 0.33; val price = ceil(cost * 1.3); val ready = n(weight) > 0
  val parts = listOf(Triple("חומר", material, Sky), Triple("חשמל", power, Sun), Triple("סיכון", risk, Coral), Triple("אריזה", 0.33, Steel))
  Page {
    item {
      Panel {
        Text("מחיר ללקוח", style = MaterialTheme.typography.titleMedium)
        if (ready) Text(money(price), style = MaterialTheme.typography.displayLarge)
        if (ready) {
          Row(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape)) { parts.filter { it.second > 0 }.forEach { (_, v, c) -> Box(Modifier.weight((v / cost).toFloat().coerceAtLeast(.02f)).fillMaxHeight().background(c)) } }
          parts.forEach { (label, v, c) -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(11.dp).background(c, CircleShape)); Text(label, Modifier.weight(1f).padding(start = 9.dp)); Text(money(v), fontWeight = FontWeight.Medium) } }
          Row(Modifier.fillMaxWidth()) { Text("עלות", Modifier.weight(1f), fontWeight = FontWeight.Bold); Text(money(cost), fontWeight = FontWeight.Bold) }
        } else Quiet("כותבים משקל וזמן, והמחיר מופיע כאן.")
      }
    }
    item { Group(listOf({ Input("משקל בגרם", weight, true, hint = "0") { weight = it } }, { Input("שעות הדפסה", hours, true, hint = "0") { hours = it } }, { Input("דקות", minutes, true, hint = "0") { minutes = it } })) }
    if (ready) item {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("שמירה במוצר", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall)
        SearchBox(chosen?.s("name") ?: query, "חיפוש מוצר") { query = it; chosen = null }
        val hits = if (chosen == null && query.isNotBlank()) store.products.filter { query.trim().lowercase() in it.s("name").lowercase() }.take(5) else emptyList()
        if (hits.isNotEmpty()) Group(hits.map { p -> { Cell({ chosen = p }, false) { Photo(p.s("image_url"), 46, 12); Text(p.s("name"), Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet(money(p.n("price"))) } } }, 78)
        chosen?.let { p -> Main("עדכון ל־${money(price)}", !store.busy, Icons.Rounded.Check) { store.act("המוצר עודכן", reload = { store.loadProducts(); store.loadPrivate() }) { store.api.update("products", "id=eq.${p.id}", json("cost_price" to Math.round(cost * 100) / 100.0, "price" to price)); if (h > 0) store.saveHours(p.id, Math.round(h * 100) / 100.0) } } }
      }
    }
  }
}

@Composable
fun SettingsScreen(store: Store, enablePush: () -> Unit) {
  var out by remember { mutableStateOf(false) }
  if (out) Confirm("אחרי יציאה תצטרכו להתחבר שוב עם מייל וסיסמה, ולא יגיעו התראות לטלפון הזה.", "יציאה", { out = false }) { store.signOut() }
  Page {
    if (store.pushOn && !store.pushBusy) item {
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(30.dp), Good); Spacer(Modifier.width(14.dp)); Column { Text("התראות", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Quiet("פעילות בטלפון הזה.") } }
        Second("שליחת התראת בדיקה", Modifier.fillMaxWidth(), Icons.Rounded.Notifications, !store.busy) { store.testPush() }
      }
    } else item { PushCard(store, enablePush) }
    item { Group(listOf<@Composable () -> Unit>({ Cell({ store.go("bin") }) { Bubble(Icons.Rounded.DeleteOutline, Coral); Text("סל ההזמנות", Modifier.weight(1f).padding(start = 14.dp)); if (store.bin.isNotEmpty()) Quiet("${store.bin.size}") } },
      { Cell { Bubble(Icons.Rounded.Email, if (store.mailOn == true) Mint else Steel); Column(Modifier.weight(1f).padding(start = 14.dp)) { Text("מיילים ללקוחות"); Quiet(when (store.mailOn) { true -> "מחובר ושולח"; false -> "תיבת המייל של העסק עוד לא מחוברת"; null -> "לא הצלחנו לבדוק" }) } } }), 64) }
    item { Panel { Heading("אבטחה"); Quiet("כניסה בטביעת אצבע בכל פתיחה, ואחרי 5 דקות מחוץ לאפליקציה."); Second("נעילה עכשיו", Modifier.fillMaxWidth(), Icons.Rounded.Lock) { store.lock() }; Second("יציאה מהחשבון", Modifier.fillMaxWidth(), danger = true) { out = true } } }
    item { Quiet("גרסה ${BuildConfig.VERSION_NAME}") }
  }
}
