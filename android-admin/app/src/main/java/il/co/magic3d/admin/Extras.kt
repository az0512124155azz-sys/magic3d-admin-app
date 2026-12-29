package il.co.magic3d.admin

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Puts several values into an object that already has others. */
fun JSONObject.with(vararg p: Pair<String, Any?>) = apply { val more = json(*p); more.keys().forEach { put(it, more.get(it)) } }
/** The price of one, from an ordered line or from the shop. */
fun unitOf(i: Row): Double = listOf(i.n("unitPrice"), i.n("price"), i.n("lineTotal") / maxOf(1, i.i("quantity"))).firstOrNull { it > 0 } ?: 0.0
fun shelf(p: Row): Double = cents(p.n("price") * (100 - p.i("discount_percent")) / 100)
private val HE = Locale("he")
private val zone = ZoneId.of("Asia/Jerusalem")
/** "Today at 18:00", or the day of the week. */
fun visit(iso: String): String = runCatching {
  val t = OffsetDateTime.parse(iso).atZoneSameInstant(zone); val d = t.toLocalDate(); val today = LocalDate.now(zone)
  (when (d) { today -> "היום"; today.plusDays(1) -> "מחר"; else -> t.format(DateTimeFormatter.ofPattern("EEEE d.M", HE)) }) + " ב־" + ltr(t.format(DateTimeFormatter.ofPattern("HH:mm")))
}.getOrDefault("")

fun Context.shared(name: String): File = File(cacheDir, "shared").apply { mkdirs() }.resolve(name)
fun Context.uriOf(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", f)

/** Turns any picture into an upright JPEG that is small enough for an email. */
fun jpeg(c: Context, uri: Uri): ByteArray {
  val most = 1400
  val image = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val k = most.toFloat() / maxOf(info.size.width, info.size.height); if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
  } else c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }.let { b -> val k = most.toFloat() / maxOf(b.width, b.height); if (k < 1) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b }
  return ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 84, it) }.toByteArray()
}

/** Opens the camera at once. [none] is called when no picture was taken. */
@Composable
fun rememberCamera(orderId: String, none: () -> Unit, taken: (Uri) -> Unit): () -> Unit {
  val context = LocalContext.current; var shot by rememberSaveable { mutableStateOf<String?>(null) }
  val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val uri = shot?.let(Uri::parse); if (ok && uri != null) taken(uri) else none() }
  return {
    val uri = context.uriOf(context.shared("ready-$orderId-${System.currentTimeMillis()}.jpg")); shot = uri.toString()
    runCatching { camera.launch(uri) }.onFailure { none() }
  }
}

/** Takes or picks a photo of the finished item. */
@Composable
fun PhotoPick(orderId: String, value: Uri?, enabled: Boolean, onChange: (Uri?) -> Unit) {
  val camera = rememberCamera(orderId, {}) { onChange(it) }
  val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) onChange(it) }
  if (value != null) Box(Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(20.dp))) {
    AsyncImage(value, "התמונה של המוצר המוכן", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    IconButton({ onChange(null) }, Modifier.align(Alignment.TopStart).padding(8.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = .8f), CircleShape)) { Icon(Icons.Rounded.Close, "הסרת התמונה") }
  }
  Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    Second(if (value == null) "צילום המוצר" else "צילום חדש", Modifier.weight(1f), Icons.Rounded.PhotoCamera, enabled, onClick = camera)
    Second("מהגלריה", Modifier.weight(1f), Icons.Rounded.PhotoLibrary, enabled) { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
  }
}

/** Opens Google's own scanner, which needs no camera permission. For an order, giving up offers its list without a label. */
fun scan(context: Context, store: Store, order: Row? = null) {
  val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE, Barcode.FORMAT_CODE_128).enableAutoZoom().build()
  GmsBarcodeScanning.getClient(context, options).startScan().addOnSuccessListener { store.scanned(it.rawValue) }.addOnCanceledListener { store.unscanned = order }.addOnFailureListener { if (order != null) store.unscanned = order else { store.bad = true; store.message = "הסורק לא נפתח. בדקו אינטרנט ונסו שוב." } }
}

@Composable
fun LabelPanel(store: Store, o: Row, close: () -> Unit) {
  val image = remember(o, store.rollId) { store.printer.picture(o) }
  Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    androidx.compose.foundation.Image(image.asImageBitmap(), "תצוגה של המדבקה", Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.White).padding(6.dp), contentScale = ContentScale.Fit)
    Main("הדפסת המדבקה", !store.busy, Icons.Rounded.Print) { close(); store.printLabel(o) }
    if (store.printer.host.isBlank()) TextButton({ close(); store.go("printer") }) { Text("חיבור מדפסת המדבקות") }
  }
}

@Composable
fun PrinterScreen(store: Store) {
  val printer = store.printer; val found = remember { mutableStateMapOf<String, String>() }
  var host by remember { mutableStateOf(printer.host) }; var auto by remember { mutableStateOf(printer.auto) }
  var inside by remember { mutableStateOf(if (printer.told) printer.inside else "") }; var tape by remember { mutableStateOf(printer.tape) }; var asked by remember { mutableStateOf(false) }; var byHand by remember { mutableStateOf(false) }
  // One label printer on the network is simply the printer: nothing to choose.
  DisposableEffect(Unit) { val stop = printer.search { name, at -> android.os.Handler(android.os.Looper.getMainLooper()).post { found[at] = name; if (host.isBlank()) { printer.choose(name, at); host = at } } }; onDispose { stop() } }
  LaunchedEffect(host) { asked = false; if (host.isNotBlank()) { val ok = printer.look(); inside = if (ok && printer.told) printer.inside else ""; tape = printer.tape; store.rollId = printer.inside; asked = true } }
  Page {
    item { Panel {
      if (host.isBlank()) { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp); Text("מחפש את מדפסת המדבקות", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleMedium) } }
      else Row(verticalAlignment = Alignment.CenterVertically) { Bubble(Icons.Rounded.Print, Sky); Column(Modifier.weight(1f).padding(start = 14.dp)) { Text(ltr(printer.name.ifBlank { host }), style = MaterialTheme.typography.titleMedium, maxLines = 2); Quiet(if (inside.isNotBlank()) "מחוברת, $inside" else if (asked) "נבחרה. היא לא ענתה כרגע" else "בודק מה יש בה...") }; if (inside.isNotBlank()) Icon(Icons.Rounded.Check, "מחוברת", tint = Accent) }
    } }
    if (inside.isBlank() && (host.isBlank() || asked)) item { Panel { Heading("לא מתחברת?"); Quiet("המדפסת צריכה להיות על ה‑Wi‑Fi של העסק, אותו אחד של הטלפון. במדפסת:"); listOf("לוחצים על מקש ה‑Wi‑Fi", ltr("Menu > WLAN > Network Setting"), ltr("Infrastructure Mode > Setup Wizard"), "בוחרים את הרשת ומקלידים את הסיסמה שלה").forEachIndexed { i, t -> Text("${i + 1}. $t", Modifier.padding(top = 6.dp)) } } }
    if (found.size > 1) item { Group(found.toList().map { (at, name) -> { Cell({ printer.choose(name, at); host = at }, false) { Text(ltr(name), Modifier.weight(1f), maxLines = 2); if (host == at) Icon(Icons.Rounded.Check, "נבחרה", tint = Accent) } } }) }
    if (host.isNotBlank() && asked && inside.isBlank() && printer.tape > 0) { item { Text("רוחב הסרט במדפסת", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }
      item { Group(TAPES.keys.map { mm -> { Cell({ printer.tape = mm; tape = mm; store.rollId = printer.inside }, false) { Text(tapeName(mm), Modifier.weight(1f)); if (tape == mm) Icon(Icons.Rounded.Check, "נבחר", tint = Accent) } } }) } }
    item { Group(listOf { Switch("מדבקה יוצאת לבד כשמסיימים הזמנה", auto) { auto = it; printer.auto = it } }) }
    store.orders.firstOrNull()?.let { o -> item { Second("הדפסת מדבקת ניסיון", Modifier.fillMaxWidth(), Icons.Rounded.Print, !store.busy && host.isNotBlank()) { store.printLabel(o) } } }
    item { if (!byHand) TextButton({ byHand = true }) { Text("הקלדת כתובת המדפסת") } else Group(listOf { var typed by remember { mutableStateOf(host) }; Input("כתובת המדפסת", typed, hint = "192.168.1.50", ltr = true) { typed = it.trim(); if (Regex("\\d{1,3}(\\.\\d{1,3}){3}").matches(typed)) { printer.choose("", typed); host = typed } } }) }
  }
}

/** Which products are worth pushing: what an hour of printing earns, next to how much of each was sold. */
@Composable
fun PromoteScreen(store: Store) {
  class Line(val p: Row, val profit: Double, val hours: Double, val sold: Int) { val rate = if (hours > 0) profit / hours else 0.0 }
  val since = store.today.minusDays(90)
  val lines = remember(store.products, store.history, store.hours) {
    val sold = HashMap<String, Int>()
    store.history.filter { !it.verifying && it.s("deleted_at").isBlank() && (it.paid || it.done || it.s("quote_status") == "accepted") && (day(it.s("created_at")) ?: since) >= since }.forEach { o -> o.rows("items").forEach { i -> sold.merge(i.s("productId"), maxOf(1, i.i("quantity")), Int::plus) } }
    store.products.filter { !it.b("hidden") }.map { p -> Line(p, p.n("price") * (100 - p.i("discount_percent")) / 100 - p.n("cost_price"), store.hours[p.id] ?: 0.0, sold[p.id] ?: 0) }
  }
  val ranked = lines.filter { it.hours > 0 && it.p.n("cost_price") > 0 }.sortedByDescending { it.rate }; val missing = lines.filter { it.hours <= 0 || it.p.n("cost_price") <= 0 }
  val middle = ranked.map { it.rate }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }; val usual = ranked.map { it.sold }.average().let { if (it.isNaN()) 0.0 else it }
  fun advice(l: Line): Pair<String, Int> = when {
    l.profit <= 0 -> "מפסיד כסף. כדאי להעלות מחיר" to 2
    !l.p.b("in_stock") -> "אזל. כדאי להחזיר למלאי אם הוא רווחי" to 0
    ranked.size < 2 -> "" to 0
    l.rate >= middle && l.sold <= usual -> "רווחי ונמכר מעט. שווה לקדם" to 1
    l.rate < middle && l.sold > usual -> "נמכר הרבה ומרוויח מעט. שווה לבדוק מחיר" to 2
    l.rate >= middle -> "רווחי ונמכר טוב" to 0
    else -> "" to 0
  }
  Page {
    ranked.firstOrNull { advice(it).second == 1 }?.let { best -> item { Hero(best.p.s("image_url"), 330.dp, { store.go("product:${best.p.id}") }) {
      Text("הכי כדאי לקדם עכשיו", style = MaterialTheme.typography.titleSmall, color = Accent); Text(best.p.s("name"), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text("${money(best.rate)} רווח לשעת הדפסה · נמכרו ${best.sold}", style = MaterialTheme.typography.bodyMedium) } } }
    if (ranked.isNotEmpty()) {
      item { Group(ranked.map { l -> {
        Cell({ store.go("product:${l.p.id}") }) {
          Photo(l.p.s("image_url"), 58)
          Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(l.p.s("name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Quiet("${money(l.profit)} רווח · ${num(l.hours)} שעות · נמכרו ${l.sold}")
            val (text, tone) = advice(l); if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = when (tone) { 1 -> Good; 2 -> Warn; else -> MaterialTheme.colorScheme.onSurfaceVariant })
          }
          Column(horizontalAlignment = Alignment.End) { Text(money(l.rate), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text("לשעה", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
      } }, 90) }
      item { Caption("הרווח הוא המחיר אחרי הנחה, פחות עלות ההכנה. המכירות הן מ־90 הימים האחרונים.") }
    }
    if (missing.isNotEmpty()) {
      item { Text("חסרים פרטים", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }
      item { Group(missing.map { l -> { Cell({ store.go("product:${l.p.id}") }) { Photo(l.p.s("image_url"), 46, 12); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(l.p.s("name"), maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet(listOfNotNull("זמן הדפסה".takeIf { l.hours <= 0 }, "עלות הכנה".takeIf { l.p.n("cost_price") <= 0 }).joinToString(" ו", "חסר: ")) } } } }, 78) }
    }
    if (lines.isEmpty() && !store.loading) item { Empty("אין מוצרים מוצגים", Icons.Rounded.TrendingUp) }
  }
}

/** Tells the site that orders take longer for now. */
@Composable
fun BusyScreen(store: Store) {
  val now = store.sale?.i("extra_days") ?: 0; var extra by remember(now) { mutableIntStateOf(if (now > 0) now else 7) }
  fun save(v: Int, text: String) { val id = store.sale?.id ?: return; store.save("sale_settings", id, json("extra_days" to v), text, reload = store::loadSettings) }
  Page {
    item {
      Panel {
        Text(if (now > 0) "מצב עמוס פועל" else "זמן ההכנה רגיל", style = MaterialTheme.typography.titleMedium)
        Text("${14 + now}", style = MaterialTheme.typography.displayLarge); Text("ימי עסקים להזמנה חדשה")
      }
    }
    item { Panel { Heading("כמה ימים להוסיף"); Filters(listOf("3" to "3", "7" to "7", "14" to "14", "21" to "21"), extra.toString()) { extra = it.toInt() }; Quiet("באתר יופיע: יש עכשיו עומס. הזמנות חדשות יהיו מוכנות בתוך ${14 + extra} ימי עסקים לכל היותר.") } }
    item { Main(if (now > 0) "עדכון" else "אני עמוס", !store.busy && store.sale != null && extra != now, Icons.Rounded.HourglassTop) { save(extra, "האתר מציג עכשיו ${14 + extra} ימי עסקים") } }
    if (now > 0) item { Second("חזרה לזמן הרגיל", Modifier.fillMaxWidth(), Icons.Rounded.Check, !store.busy) { save(0, "האתר חזר ל־14 ימי עסקים") } }
    item { Caption("הזמנות שכבר התקבלו נשארות עם הזמן שהובטח להן.") }
  }
}

private val DAYS = listOf("ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת")
/** The hours customers can choose from when they come to collect. */
@Composable
fun PickupScreen(store: Store) {
  val context = LocalContext.current; val saved = store.pickup
  var on by remember(saved) { mutableStateOf(saved.optBoolean("on")) }
  val days = remember(saved) { mutableStateMapOf<Int, Pair<String, String>>().apply { saved.optJSONObject("days")?.let { d -> d.keys().forEach { k -> d.optJSONArray(k)?.let { put(k.toInt(), it.optString(0) to it.optString(1)) } } } } }
  val closed = remember(saved) { mutableStateListOf<String>().apply { saved.optJSONArray("closed")?.let { a -> repeat(a.length()) { add(a.optString(it)) } } } }
  fun time(at: String, set: (String) -> Unit) { val (h, m) = at.split(":").map { it.toInt() }; TimePickerDialog(context, { _, x, y -> set(String.format(Locale.US, "%02d:%02d", x, y / 30 * 30)) }, h, m, true).show() }
  val wrong = days.values.any { it.first >= it.second }
  val coming = store.orders.filter { it.s("pickup_at").isNotBlank() && it.s("picked_up_at").isBlank() }.sortedBy { OffsetDateTime.parse(it.s("pickup_at")).toInstant() }
  Page {
    if (coming.isNotEmpty()) { item { Text("מי בא", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }; item { Visits(store, coming) } }
    item { Group(listOf({ Switch("לקוחות בוחרים שעת איסוף", on) { on = it } })) }
    item { Caption(if (on) "במייל \"ההזמנה מוכנה\" יהיה כפתור לבחירת שעה, מתוך השעות שכאן." else "כבוי. במייל כתוב ללקוח לתאם איתכם שעה.") }
    if (on) {
      item { Group(DAYS.mapIndexed { i, name -> {
        val h = days[i]
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(name, Modifier.weight(1f)); if (h != null) { val color = if (h.first >= h.second) MaterialTheme.colorScheme.error else Accent; TextButton({ time(h.first) { days[i] = it to h.second } }) { Text(ltr(h.first), color = color) }; Text("עד"); TextButton({ time(h.second) { days[i] = h.first to it } }) { Text(ltr(h.second), color = color) } }
          Knob(h != null, true, name) { if (it) days[i] = (days.values.firstOrNull() ?: ("17:00" to "20:00")) else days.remove(i) }
        }
      } }) }
      item { Text("ימים סגורים בשבוע הקרוב", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }
      item { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items((0..7).map { LocalDate.now(zone).plusDays(it.toLong()) }) { d -> val off = d.toString() in closed
        FilterChip(off, { if (off) closed.remove(d.toString()) else closed.add(d.toString()) }, { Text(d.format(DateTimeFormatter.ofPattern("EEEE d.M", HE))) }, leadingIcon = if (off) { { Icon(Icons.Rounded.Block, "סגור", Modifier.size(18.dp)) } } else null) } } }
    }
    if (wrong) item { Text("שעת הסיום צריכה להיות אחרי שעת ההתחלה.", color = MaterialTheme.colorScheme.error) }
    item { Main("שמירה", !store.busy && !(on && (wrong || days.isEmpty())), Icons.Rounded.Check) {
      val today = LocalDate.now(zone).toString()
      store.savePickup(JSONObject().put("on", on).put("days", JSONObject().apply { days.forEach { (k, v) -> put("$k", JSONArray(listOf(v.first, v.second))) } }).put("closed", JSONArray(closed.filter { it >= today }.sorted())))
    } }
  }
}

@Composable
fun Visits(store: Store, orders: List<Row>) = Group(orders.map { o -> { Cell({ store.go("order:${o.id}") }) { Photo(o.photo(store), 46, 12); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(o.s("customer_name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet("הזמנה ${ltr(o.number)}") }; Text(visit(o.s("pickup_at")), color = Accent, style = MaterialTheme.typography.titleSmall) } } }, 78)

/** [old] is the line as it was saved; whatever this form does not show stays as it was. */
private class Pick(val product: Row?, val name: String, val price: String, val count: Int, val detail: String, val old: Row? = null)
/** An order that came by phone, WhatsApp or in person, or a change to an order that is already here. */
@Composable
fun NewOrderScreen(store: Store, edit: Row? = null) {
  var name by rememberSaveable { mutableStateOf(edit?.s("customer_name").orEmpty()) }; var phone by rememberSaveable { mutableStateOf(edit?.s("customer_phone").orEmpty()) }; var email by rememberSaveable { mutableStateOf(edit?.s("customer_email").orEmpty()) }; var notes by rememberSaveable { mutableStateOf(edit?.s("notes").orEmpty()) }
  // A receipt or a payment fixes what was bought and for how much.
  val fixed = edit != null && !edit.manual
  val lines = remember { mutableStateListOf<Pick>().apply { edit?.rows("items")?.forEach { i -> add(Pick(store.products.find { it.id == i.s("productId") }, i.itemName(), unitOf(i).takeIf { it > 0 }?.let(::num).orEmpty(), maxOf(1, i.i("quantity")), i.s("customText"), i)) } } }
  val start = remember { cents(lines.sumOf { cents(it.price.amount() ?: 0.0) * it.count }) }
  var total by remember { mutableStateOf(edit?.n("final_price")?.takeIf { it > 0 }?.let(::num).orEmpty()) }; var touched by remember { mutableStateOf(edit != null && edit.n("final_price") > 0 && cents(edit.n("final_price")) != start) }
  var advance by remember { mutableStateOf(edit?.deposit?.takeIf { it > 0 }?.let(::num).orEmpty()) }; val paidNow = if (advance.isBlank()) 0.0 else advance.amount()?.let(::cents) ?: -1.0
  var agreed by remember { mutableStateOf(edit == null || edit.s("quote_status") == "accepted") }; var query by remember { mutableStateOf("") }
  val sum = cents(lines.sumOf { cents(it.price.amount() ?: 0.0) * it.count }); val price = if (touched) total.amount()?.let(::cents) else sum
  val people = remember(store.history) { store.history.filter { it.s("customer_name").isNotBlank() && it.contact.isNotBlank() }.distinctBy { it.contact } }
  val guess = if (name.trim().length >= 2 && phone.isBlank()) people.filter { name.trim().lowercase() in it.s("customer_name").lowercase() }.take(3) else emptyList()
  val phoneOk = phone.isBlank() || phone.count { it.isDigit() } in 9..15; val emailOk = email.isBlank() || Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email.trim())
  val ok = name.isNotBlank() && lines.isNotEmpty() && lines.all { it.name.isNotBlank() } && phoneOk && emailOk && price != null && price >= 0 && (!agreed || price > 0 || fixed) && (fixed || paidNow >= 0 && (paidNow == 0.0 || paidNow <= price || !agreed))
  fun change(i: Int, count: Int = lines[i].count, price: String = lines[i].price, name: String = lines[i].name, detail: String = lines[i].detail) { lines[i] = Pick(lines[i].product, name, price, count, detail, lines[i].old) }
  Page {
    item { Group(listOf({ Input("שם הלקוח", name, hint = "דני כהן") { name = it.take(200) } }, { Input("טלפון", phone, hint = "050-1234567", ltr = true, error = !phoneOk) { phone = it.take(30) } }, { Input("מייל", email, hint = "לא חובה", ltr = true, error = !emailOk) { email = it } })) }
    if (guess.isNotEmpty() && edit == null) item { Group(guess.map { g -> { Cell({ name = g.s("customer_name"); phone = g.s("customer_phone"); email = g.s("customer_email") }, false) { Initial(g.s("customer_name"), 38); Column(Modifier.padding(start = 12.dp)) { Text(g.s("customer_name")); Quiet(ltr(g.contact)) } } } }, 68) }
    item { Text("מה הוזמן", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }
    items(lines.size) { i -> val l = lines[i]
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Photo(l.product?.s("image_url").orEmpty().ifBlank { l.old?.s("imageUrl").orEmpty() }, 46, 12)
          if (l.product != null) Text(l.name, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2) else Spacer(Modifier.weight(1f))
          if (fixed) Quiet("כמות ${l.count}") else Quantity(l.count, { lines.removeAt(i) }) { change(i, it) }
        }
        if (l.product == null) Field("מה להכין", l.name) { change(i, name = it.take(200)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (!fixed) Field("מחיר ליחידה ₪", l.price, Modifier.weight(1f), number = true) { change(i, price = it) }; Field(if (l.old?.colors(store).isNullOrEmpty()) "צבע או כיתוב" else "כיתוב", l.detail, Modifier.weight(1.4f)) { change(i, detail = it.take(300)) } }
      }
    }
    if (fixed) item { Caption("ההזמנה כבר שולמה, ולכן אי אפשר לשנות כמות או מחיר.") } else item { SearchBox(query, "הוספת מוצר מהחנות") { query = it } }
    val hits = if (query.isBlank() || fixed) emptyList() else store.products.filter { query.trim().lowercase() in it.s("name").lowercase() }.take(6)
    if (hits.isNotEmpty()) item { Group(hits.map { p -> { Cell({ lines.add(Pick(p, p.s("name"), num(shelf(p)), 1, "")); query = "" }, false) { Photo(p.s("image_url"), 46, 12); Text(p.s("name"), Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis); Column(horizontalAlignment = Alignment.End) { Text(money(shelf(p))); Text(if (p.i("stock_quantity") > 0 && p.b("in_stock")) "נשארו ${p.i("stock_quantity")}" else "אזל", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } } }, 78) }
    if (!fixed) item { Second("עבודה מותאמת אישית", Modifier.fillMaxWidth(), Icons.Rounded.Edit) { lines.add(Pick(null, "", "", 1, "")) } }
    if (fixed) item { Group(listOf({ Input("הערות", notes, lines = 2) { notes = it.take(5000) } })) }
    else item { Group(listOf({ Input("סה״כ ₪", if (touched) total else if (sum > 0) num(sum) else "", true, hint = "0", error = touched && price == null) { touched = true; total = it } }, { Input("מקדמה ששולמה ₪", advance, true, hint = "אין", error = paidNow < 0 || agreed && price != null && paidNow > price) { advance = it.take(12) } }, { Switch("המחיר סוכם עם הלקוח", agreed) { agreed = it } }, { Input("הערות", notes, lines = 2, hint = "מתי צריך, איך להכין") { notes = it.take(5000) } })) }
    if (!agreed && !fixed) item { Caption("ההזמנה תחכה להצעת מחיר, ותוכלו לשלוח אותה ללקוח במייל.") }
    item { Main(if (store.busy) "שומר..." else if (edit != null) "שמירת השינויים" else "שמירת ההזמנה", ok && !store.busy, Icons.Rounded.Check) {
      val items = JSONArray(lines.map { l -> val unit = cents(l.price.amount() ?: 0.0); (l.old?.let { JSONObject(it.j.toString()) } ?: JSONObject()).with("productId" to (l.product?.id ?: l.old?.s("productId")?.ifBlank { null }), "productName" to l.name.trim(), "imageUrl" to (l.product?.s("image_url")?.ifBlank { null } ?: l.old?.s("imageUrl")?.ifBlank { null }), "customText" to l.detail.trim().ifBlank { null }).apply { if (!fixed) with("quantity" to l.count, "unitPrice" to unit, "lineTotal" to cents(unit * l.count)) } })
      if (edit != null) {
        val row = json("customer_name" to name.trim(), "customer_phone" to phone.trim(), "customer_email" to email.trim().lowercase().ifBlank { null }, "notes" to notes.trim().ifBlank { null }).put("items", items)
        if (!fixed) {
          row.with("total_price" to price, "final_price" to price, "discount_percent" to 0, "deposit_amount" to paidNow, "deposit_at" to if (paidNow > 0) edit.s("deposit_at").ifBlank { java.time.Instant.now().toString() } else null)
          if (edit.s("order_type") == "catalog" && lines.any { it.product == null && it.old == null }) row.put("order_type", "custom")
          // A new price for something the customer was only offered goes out again as a new offer.
          if (agreed) row.with("quote_status" to "accepted", "quote_price" to price, "quote_answered_at" to java.time.Instant.now().toString()) else if (edit.s("quote_status") == "accepted") row.with("quote_status" to null, "quote_price" to null)
        }
        store.save("orders", edit.id, row, "השינויים נשמרו", { store.back() }, store::loadOrders)
        return@Main
      }
      val row = json("customer_name" to name.trim(), "customer_phone" to phone.trim(), "customer_email" to email.trim().lowercase().ifBlank { null }, "order_type" to if (lines.all { it.product != null }) "catalog" else "custom", "notes" to notes.trim().ifBlank { null }, "total_price" to price, "final_price" to price, "discount_percent" to 0).put("items", items)
      if (paidNow > 0) row.put("deposit_amount", paidNow).put("deposit_at", java.time.Instant.now().toString())
      if (agreed) row.put("quote_status", "accepted").put("quote_price", price).put("quote_answered_at", java.time.Instant.now().toString())
      store.save("orders", null, row, "ההזמנה נשמרה", { store.go("orders") }, store::loadOrders)
    } }
  }
}

/** Notes that only the owner sees. */
@Composable
fun PrivateNote(store: Store, o: Row, close: () -> Unit) {
  val saved = store.notesOf[o.id].orEmpty(); var text by remember(saved) { mutableStateOf(saved) }
  Field("רק אתם רואים את זה", text, lines = 4) { text = it.take(5000) }
  Main("שמירת ההערה", !store.busy && text != saved, Icons.Rounded.Check) { close(); store.saveNote(o, text) }
}

/** One month as a table that Excel and Google Sheets open. */
fun exportMonth(context: Context, store: Store, month: LocalDate, title: String) {
  // A cell that starts like a formula is kept as plain text.
  fun cell(v: String) = "\"" + (if (v.firstOrNull() in listOf('=', '+', '-', '@') && v.toDoubleOrNull() == null) "'$v" else v).replace("\"", "\"\"") + "\""
  val rows = mutableListOf(listOf("תאריך", "סוג", "תיאור", "מספר הזמנה", "סכום", "הערה"))
  store.history.filter { it.done && (it.s("deleted_at").isBlank() || it.s("green_invoice_status") == "paid") && day(it.s("confirmed_at").ifBlank { it.s("created_at") })?.withDayOfMonth(1) == month }.sortedBy { it.s("confirmed_at") }.forEach { o ->
    rows += listOf(day(o.s("confirmed_at").ifBlank { o.s("created_at") }).toString(), "הזמנה", o.s("customer_name"), o.number, num(o.n("final_price")), if (o.s("green_invoice_status") == "sandbox_paid") "תשלום בדיקה, לא חויב" else "") }
  store.transactions.filter { it.i("month") == month.monthValue && it.i("year") == month.year }.forEach { t -> rows += listOf(day(t.s("created_at"))?.toString().orEmpty(), if (t.s("type") == "income") "הכנסה" else "הוצאה", t.s("description"), "", num(if (t.s("type") == "income") t.n("amount") else -t.n("amount")), "") }
  val file = context.shared("Magic3D-${month.year}-${month.monthValue}.csv"); file.writeText("\uFEFF" + rows.joinToString("\r\n") { r -> r.joinToString(",") { cell(it) } })
  context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, context.uriOf(file)).putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
}

/** How many are left. Any number above zero puts the product back on sale, and zero marks it as sold out. */
@Composable
fun StockSheet(store: Store, p: Row, onDismiss: () -> Unit) = Sheet("כמה נשאר?", onDismiss) {
  var text by remember { mutableStateOf(p.i("stock_quantity").coerceAtLeast(0).toString()) }; val n = text.toIntOrNull()
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Photo(p.s("image_url"), 58); Text(p.s("name"), Modifier.weight(1f).padding(start = 14.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
  Group(listOf({ Input("כמות במלאי", text, true, hint = "0") { text = it.filter(Char::isDigit).take(6) } }))
  Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { listOf(1, 5, 10, 50).forEach { k -> Second(ltr("+$k"), Modifier.weight(1f)) { text = ((n ?: 0) + k).coerceAtMost(999999).toString() } } }
  Quiet(if ((n ?: 0) > 0) "המוצר יוצג באתר כזמין להזמנה." else "המוצר יסומן באתר כאזל.")
  Main("שמירה", !store.busy && n != null, Icons.Rounded.Check) { onDismiss(); store.save("products", p.id, json("stock_quantity" to n, "in_stock" to (n!! > 0)), if (n > 0) "נשארו $n במלאי" else "סומן כאזל", reload = store::loadProducts) }
}
