package il.co.magic3d.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val TYPES = mapOf("catalog" to "קטלוג", "custom" to "מותאם אישית", "birthday" to "יום הולדת", "repair" to "תיקון")
fun digits(phone: String) = phone.filter { it.isDigit() }.let { if (it.startsWith("0")) "972" + it.drop(1) else it }
fun Row.itemName() = s("productName").ifBlank { s("name") }.ifBlank { "מוצר" }

@Composable
private fun state(o: Row): Pair<String, Color> = when {
  o.s("picked_up_at").isNotBlank() -> "נמסרה" to Good
  o.done -> "מוכנה" to Good
  o.s("green_invoice_status") == "sandbox_paid" -> "תשלום בדיקה" to Warn
  o.paid -> "שולם" to Good
  o.verifying -> "בבדיקה" to Warn
  o.charge > 0 -> "מחכה לתשלום" to Accent
  o.deposit > 0 -> (if (o.left > 0 || o.n("final_price") <= 0) "שולמה מקדמה" else "שולם") to Good
  o.s("quote_status") == "accepted" -> "ההצעה אושרה" to Good
  o.s("quote_status") == "sent" -> "מחכה ללקוח" to Accent
  o.s("quote_status") == "declined" -> "ההצעה נדחתה" to MaterialTheme.colorScheme.error
  o.manual -> "צריך הצעת מחיר" to Warn
  else -> "לא אומת" to Warn
}

fun Row.picture(store: Store): String = store.products.find { it.id.isNotEmpty() && it.id == s("productId") }?.s("image_url").orEmpty().ifBlank { s("imageUrl") }
fun Row.photo(store: Store): String = rows("items").firstNotNullOfOrNull { i -> i.picture(store).ifBlank { null } }.orEmpty()
fun Row.colors(store: Store): List<String> = j.optJSONArray("colors")?.let { a -> List(a.length()) { a.optJSONObject(it)?.optString("name") ?: colorName(store, a.optString(it)) } }.orEmpty().filter { it.isNotBlank() }
val Row.number get() = s("order_number").ifBlank { id.take(8) }
private val Row.files get() = s("file_url").lines().map { it.trim() }.filter { it.isNotEmpty() }
fun Row.what(): String = rows("items").let { all -> if (all.isEmpty()) "" else all.first().itemName() + (maxOf(1, all.first().i("quantity")).let { if (it > 1) " ${ltr("×$it")}" else "" }) + if (all.size > 1) " ועוד ${all.size - 1}" else "" }

@Composable
fun OrderCell(store: Store, o: Row) = Cell({ store.go("order:${o.id}") }) {
  Photo(o.photo(store), 58)
  Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
    Text(o.s("customer_name"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(o.what(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(ago(o.s("created_at")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
  Column(horizontalAlignment = Alignment.End) { if (o.n("final_price") > 0) Text(money(o.n("final_price")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); val (text, color) = state(o); Text(text, color = color, style = MaterialTheme.typography.bodySmall) }
}

@Composable
fun OrdersScreen(store: Store) {
  var filter by rememberSaveable { mutableStateOf("open") }
  var query by rememberSaveable { mutableStateOf("") }
  val shown = store.orders.filter { o ->
    when (filter) { "open" -> !o.done && !o.verifying; "verifying" -> !o.done && o.verifying; else -> o.done } &&
      (query.isBlank() || listOf("customer_name", "customer_phone", "customer_email", "order_number").any { query.trim().lowercase() in o.s(it).lowercase() })
  }.let { if (filter == "open") it.sortedBy { o -> o.s("created_at") } else it }
  TopAction(Icons.Rounded.Add, "הזמנה חדשה") { store.go("neworder") }
  Page {
    item { SearchBox(query, "חיפוש") { query = it } }
    item { Filters(listOf("open" to "לטיפול", "verifying" to "בבדיקה", "done" to "הושלמו"), filter) { filter = it } }
    if (shown.isEmpty() && !store.loading) item { Empty(if (filter == "open") "הכול טופל" else "אין כאן הזמנות", if (filter == "open") Icons.Rounded.TaskAlt else Icons.Rounded.Search) }
    if (shown.isNotEmpty()) item { Group(shown.map { o -> { OrderCell(store, o) } }, 90) }
    if (filter == "verifying" && shown.isNotEmpty()) item { Caption("התשלום עוד לא אומת. אל תתחילו להכין.") }
  }
}

/** One of the round buttons under a name. */
@Composable
private fun RowScope.Reach(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) = Column(Modifier.weight(1f).press(enabled, onClick = onClick).background(MaterialTheme.colorScheme.surface.copy(alpha = .86f), RoundedCornerShape(20.dp)).padding(vertical = 11.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
  Icon(icon, null, Modifier.size(24.dp), Accent); Text(label, color = Accent, style = MaterialTheme.typography.labelMedium, maxLines = 1)
}

@Composable
fun OrderScreen(store: Store, id: String) {
  val o = store.orders.find { it.id == id } ?: return if (store.loading) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() } else Empty("ההזמנה לא נמצאה. אולי היא בסל, בהגדרות.")
  val context = LocalContext.current
  var note by remember { mutableStateOf(o.s("admin_confirmation_note")) }
  var ask by remember { mutableStateOf("") }
  var email by remember(o.s("customer_email")) { mutableStateOf(o.s("customer_email")) }
  val phone = o.s("customer_phone")
  val photo = o.photo(store)
  var sheet by remember { mutableStateOf<String?>(null) }
  when (ask) {
    "bin" -> Confirm("למחוק את ההזמנה? אפשר לשחזר אותה שבוע מההגדרות. ההיסטוריה והקבלה של הלקוח נשמרות.", "מחיקה", { ask = "" }) { store.toBin(o) }
    "deposit" -> DepositSheet(store, o) { ask = "" }
    "charge" -> ChargeSheet(store, o, email, { email = it }) { ask = "" }
    "undo" -> Confirm("ההזמנה לא נמסרה? היא תחזור למצב מוכנה.", "החזרה", { ask = "" }) { store.uncollect(o) }
    "bare" -> Confirm("להמשיך בלי תמונה? המדבקה תודפס, ההזמנה תסומן כמוכנה והלקוח יקבל מייל.", "להמשיך בלי", { ask = "" }) { store.ready(o, note, null) }
  }
  val camera = rememberCamera(o.id, { ask = "bare" }) { store.ready(o, note, it) }
  val gallery = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { if (it != null) store.ready(o, note, it) }
  LaunchedEffect(ask) { if (ask == "gallery") { ask = ""; gallery.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
  var file by remember { mutableStateOf<android.net.Uri?>(null) }
  val pdf = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { if (it != null) { if (o.n("final_price") > 0 && (o.left > 0 || o.receipts.any { p -> p.what == "deposit" })) file = it else store.attach(o, it, "") } }
  file?.let { f -> androidx.compose.ui.window.Dialog({ file = null }) {
    Column(Modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surface).padding(22.dp), Arrangement.spacedBy(12.dp)) {
      fun pick(what: String) { file = null; store.attach(o, f, what) }
      Text("על מה הקבלה?", style = MaterialTheme.typography.titleLarge)
      if (o.deposit > 0 || o.receipts.any { it.what == "deposit" }) {
        val first = o.receipts.none { it.what == "deposit" }
        if (first) Main("על המקדמה") { pick("deposit") } else Main("על היתרה, הכול שולם") { pick("rest") }
        if (first) Second("על היתרה, הכול שולם", Modifier.fillMaxWidth()) { pick("rest") } else Second("קבלה נוספת על חלק", Modifier.fillMaxWidth()) { pick("") }
      } else { Main("על כל הסכום, הכול שולם") { pick("all") }; Second("רק על חלק", Modifier.fillMaxWidth()) { pick("") } }
      Second("ביטול", Modifier.fillMaxWidth()) { file = null }
    }
  } }
  store.stuck?.let { s -> Unprinted(s.why, { store.stuck = null }, { store.stuck = null; store.ready(s.o, s.note, s.photo) }) { store.stuck = null; store.ready(s.o, s.note, s.photo, false) } }
  store.unscanned?.let { u -> Confirm("לפתוח את רשימת הבדיקה בלי לסרוק מדבקה?", "פתיחה", { store.unscanned = null }) { store.open(u) } }
  TopAction(Icons.Rounded.DeleteOutline, "מחיקת ההזמנה", danger = true) { ask = "bin" }
  sheet?.let { which -> OrderSheet(store, o, which, note, { note = it }, email, { email = it }, { sheet = null }, { sheet = null; ask = it }, { sheet = null; pdf.launch(arrayOf("application/pdf")) }) }
  LaunchedEffect(o.id, o.charge > 0) { if (o.charge > 0) store.lookForPayment(o) }
  val waiting = o.done && o.s("picked_up_at").isBlank()
  Page {
    item {
      Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          if (photo.isNotBlank()) Photo(photo, 66, 18) else Initial(o.s("customer_name"), 60)
          Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(o.s("customer_name"), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Quiet(listOf(ltr(o.number), TYPES[o.s("order_type")] ?: o.s("order_type"), ago(o.s("created_at"))).joinToString(" · "))
          }
        }
        Steps(o)
        if (o.canApprove) { val left = daysLeft(o); Line("נשאר להכנה", when { left < 0 -> "עבר הזמן"; left == 0 -> "היום"; left == 1 -> "יום עסקים אחד"; else -> "$left ימי עסקים" }, if (left <= 3) MaterialTheme.colorScheme.error else Color.Unspecified) }
        if (waiting && o.s("pickup_at").isNotBlank()) Line("הלקוח בא", visit(o.s("pickup_at")), Accent)
        if (o.s("picked_up_at").isNotBlank()) Line("נמסרה", time(o.s("picked_up_at")))
      }
    }
    // The next step, and only it.
    if (o.canApprove) item { Main(if (store.busy) "רגע..." else "סיימתי, לצלם ולהדפיס", !store.busy, Icons.Rounded.PhotoCamera, camera) }
    if (waiting) item { Main("הלקוח כאן, סריקת המדבקה", !store.busy, Icons.Rounded.QrCodeScanner) { scan(context, store, o) } }
    if (o.verifying && !o.done) item {
      Panel {
        Text("נוצר קישור תשלום, אבל התשלום עוד לא אומת. אל תתחילו להכין.", color = Warn)
        Second("בדיקת התשלום עכשיו", Modifier.fillMaxWidth(), Icons.Rounded.Refresh, !store.busy) { store.syncPayment(o) }
      }
    }
    item {
      val lines: List<@Composable () -> Unit> = o.rows("items").mapIndexed { i, item -> {
        Cell({ store.go("item:${o.id}:$i") }) {
          Photo(item.picture(store), 50)
          Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(item.itemName(), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text((listOf("כמות ${maxOf(1, item.i("quantity"))}") + item.colors(store) + listOf(item.s("size"), item.s("customText"))).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
          }
        }
      } }
      val notes: List<@Composable () -> Unit> = if (o.s("notes").isBlank()) emptyList() else listOf({ Text(o.s("notes"), Modifier.fillMaxWidth().padding(18.dp, 14.dp)) })
      Group(lines + notes + listOf<@Composable () -> Unit>({
        Column(Modifier.padding(18.dp, 14.dp), Arrangement.spacedBy(6.dp)) {
          if (o.i("participants") > 0) Line("משתתפים", o.i("participants").toString())
          if (o.i("discount_percent") > 0) Line("הנחה", "${o.i("discount_percent")}%")
          Line("סה״כ", if (o.n("final_price") > 0) money(o.n("final_price")) else "עוד לא נקבע", Accent)
          if (o.deposit > 0 && o.n("final_price") > 0) Line(if (o.left > 0) "נשאר לתשלום" else "שולם הכול", if (o.left > 0) money(o.left) else "", if (o.left > 0) Warn else Good)
        }
      }), 18)
    }
    if (o.needsQuote) item { QuotePanel(store, o, email) { email = it } }
    val receipt = o.paid && o.s("green_invoice_document_id").isNotBlank()
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (phone.isNotBlank()) { Reach("וואטסאפ", Icons.AutoMirrored.Rounded.Chat) { context.open("https://wa.me/${digits(phone)}" + if (o.done) "?text=${enc(summary(o)).replace("+", "%20")}" else "") }; Reach("חיוג", Icons.Rounded.Call) { context.open("tel:+${digits(phone)}") } }
        Reach("עריכה", Icons.Rounded.Edit, !store.busy) { store.go("edit:${o.id}") }
      }
    }
    // Everything else waits behind one line each.
    item {
      Group(listOfNotNull<@Composable () -> Unit>(
        if (o.manual && o.custom && (o.left > 0 || o.n("final_price") <= 0)) { { More("חיוב הלקוח", Icons.Rounded.CreditCard, Sky, if (o.charge > 0) "מחכה ל־${ltr(money(o.charge))}" else "") { ask = "charge" } } } else null,
        if (o.manual && o.s("picked_up_at").isBlank()) { { More("מקדמה", Icons.Rounded.Payments, Mint, if (o.deposit > 0) money(o.deposit) else "") { ask = "deposit" } } } else null,
        if (o.manual || o.receipts.isNotEmpty()) { { More("קבלה", Icons.AutoMirrored.Rounded.ReceiptLong, Violet, when (o.receipts.size + (if (receipt) 1 else 0)) { 0 -> ""; 1 -> "מצורפת"; else -> "${o.receipts.size + (if (receipt) 1 else 0)} מצורפות" }) { sheet = "receipt" } } } else if (receipt) { { More("קבלה", Icons.AutoMirrored.Rounded.ReceiptLong, Violet, "") { store.receipt(o) { context.open(it) } } } } else null,
        if (o.canApprove || o.done) { { More("מדבקה לשקית", Icons.Rounded.Print, Sky, "") { sheet = "label" } } } else null,
        if (o.canApprove) { { More("הודעה ללקוח", Icons.Rounded.Email, Sun, note.ifBlank { if (o.s("customer_email").isBlank()) "אין מייל" else "" }) { sheet = "message" } } } else null,
        if (o.done) { { More("מייל ותמונה", Icons.Rounded.Email, Sun, if (o.s("ready_email_at").isBlank()) "לא נשלח" else "נשלח") { sheet = "mail" } } } else null,
        { More("הערה פרטית", Icons.Rounded.Lock, Steel, store.notesOf[o.id].orEmpty()) { sheet = "note" } },
        if (o.s("picked_up_at").isNotBlank()) { { More("ביטול המסירה", Icons.Rounded.Restore, Steel, "") { ask = "undo" } } } else null), 64)
    }
  }
}

/** One line that opens a sheet, with what is already there at its end. */
@Composable
private fun More(label: String, icon: ImageVector, color: Color, value: String, onClick: () -> Unit) = Cell(onClick) {
  Bubble(icon, color); Text(label, Modifier.padding(start = 14.dp), maxLines = 1)
  Text(value.lineSequence().first(), Modifier.weight(1f).padding(start = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun OrderSheet(store: Store, o: Row, which: String, note: String, onNote: (String) -> Unit, email: String, onEmail: (String) -> Unit, close: () -> Unit, ask: (String) -> Unit, pdf: () -> Unit) {
  val context = LocalContext.current; var gone by remember { mutableStateOf<Paper?>(null) }
  Sheet(when (which) { "receipt" -> "קבלה"; "label" -> "מדבקה לשקית"; "message" -> "הודעה ללקוח"; "mail" -> "מייל ותמונה"; else -> "הערה פרטית" }, close) {
    when (which) {
      "receipt" -> {
        if (o.receipts.isNotEmpty()) {
          Group(o.receipts.map<Paper, @Composable () -> Unit> { p -> {
            Cell({ store.showReceipt(p) { context.open(it) } }, false) {
              Column(Modifier.weight(1f)) { Text(p.title, fontWeight = FontWeight.Medium); Quiet(time(p.at)) }
              if (o.manual) IconButton({ gone = p }, enabled = !store.busy) { Icon(Icons.Rounded.DeleteOutline, "הסרת הקבלה", tint = MaterialTheme.colorScheme.error) }
            }
          } } + if (o.manual) emptyList() else listOf<@Composable () -> Unit>({ Cell({ store.receipt(o) { context.open(it) } }, false) { Text("קבלה על היתרה", Modifier.weight(1f), fontWeight = FontWeight.Medium) } }))
          Quiet("נשלחות ללקוח עם המיילים. לחיצה פותחת את הקובץ.")
        }
        if (o.manual) Second(if (o.receipts.isEmpty()) "צירוף קבלה כ־PDF" else "צירוף קבלה נוספת", Modifier.fillMaxWidth(), Icons.Rounded.UploadFile, !store.busy, onClick = pdf)
        if (o.custom && o.receipts.isEmpty()) Second("הכנת קבלה", Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.ReceiptLong, !store.busy) { close(); store.go("receipt:${o.id}") }
        gone?.let { p -> Confirm("להסיר את \"${p.title}\"? הלקוח לא יראה אותה יותר.", "הסרה", { gone = null }) { store.detach(o, p) } }
      }
      "label" -> LabelPanel(store, o, close)
      "message" -> {
        Field("נכנסת למייל \"ההזמנה מוכנה\"", note, lines = 3) { onNote(it) }
        if (o.s("customer_email").isBlank()) Quiet("להזמנה אין מייל, ולכן לא תישלח הודעה. מוסיפים מייל בעריכה.")
        Second("לסיים עם תמונה מהגלריה", Modifier.fillMaxWidth(), Icons.Rounded.PhotoLibrary, !store.busy) { ask("gallery") }
        Main("אישור", onClick = close)
      }
      "mail" -> {
        Line("מייל ללקוח", if (o.s("ready_email_at").isBlank()) "לא נשלח" else time(o.s("ready_email_at")), if (o.s("ready_email_at").isBlank()) Warn else Color.Unspecified)
        if (o.s("ready_email_at").isBlank()) Field("המייל של הלקוח", email) { onEmail(it) }
        var made by remember(o.s("ready_photo")) { mutableStateOf("") }
        LaunchedEffect(o.s("ready_photo")) { if (o.s("ready_photo").isNotBlank()) made = runCatching { store.api.readyUrl(o.s("ready_photo")) }.getOrDefault("") }
        if (made.isNotBlank()) coil.compose.AsyncImage(made, "התמונה של המוצר המוכן", Modifier.fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop)
        if (o.s("ready_photo").isBlank()) PhotoPick(o.id, null, !store.busy) { if (it != null) store.photoAfter(o, it) }
        Main(if (o.s("ready_email_at").isBlank()) "שליחת המייל ללקוח" else "שליחה חוזרת של המייל", !store.busy && "@" in email, Icons.Rounded.Email) { close(); store.mailAgain(o, email) }
      }
      else -> PrivateNote(store, o, close)
    }
  }
}

/** The part the customer paid in advance. */
@Composable
private fun DepositSheet(store: Store, o: Row, onDismiss: () -> Unit) = Sheet("מקדמה", onDismiss) {
  var text by remember { mutableStateOf(o.deposit.takeIf { it > 0 }?.let(::num).orEmpty()) }; val price = o.n("final_price")
  val v = text.amount()?.let(::cents); val wrong = text.isNotBlank() && (v == null || v < 0 || price > 0 && v > price)
  Group(listOf({ Input("כמה שולם ₪", text, true, hint = "0", error = wrong) { text = it.take(12) } }))
  if (price > 0) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { listOf(25, 30, 50).forEach { k -> Second(ltr("$k%"), Modifier.weight(1f)) { text = num(cents(price * k / 100)) } } }
  if (wrong) Text("המקדמה גבוהה ממחיר ההזמנה.", color = MaterialTheme.colorScheme.error) else if (price > 0) Line("יישאר לתשלום", money(cents(price - (v ?: 0.0))), Accent)
  Main("שמירה", !store.busy && !wrong && (v ?: 0.0) > 0, Icons.Rounded.Check) { store.saveDeposit(o, v!!, onDismiss) }
  if (o.deposit > 0) Second("הסרת המקדמה", Modifier.fillMaxWidth(), enabled = !store.busy, danger = true) { store.saveDeposit(o, 0.0, onDismiss) }
}

/** Asks this customer to pay by card, or shows the request that is already waiting. */
@Composable
private fun ChargeSheet(store: Store, o: Row, email: String, onEmail: (String) -> Unit, onDismiss: () -> Unit) = Sheet("חיוב הלקוח", onDismiss) {
  val agreed = o.s("quote_status") == "accepted" && o.n("final_price") > 0
  var ask by remember { mutableStateOf("") }; var
  var price by remember { mutableStateOf(listOf(o.n("final_price"), o.n("quote_price")).firstOrNull { it > 0 }?.let(::num).orEmpty()) }
  var part by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf("") }
  val total = if (agreed) o.n("final_price") else price.amount()?.let(::cents)?.takeIf { it > 0 }
  // After a deposit only all the rest can be asked for.
  val left = total?.let { cents(it - o.deposit) }; val typed = part; val sum = if (typed == null) left else typed.amount()?.let(::cents)
  val wrong = if (sum == null) !typed.isNullOrBlank() else left != null && (sum < 1 || sum > left || sum > 5000)
  val send = { v: Double -> store.charge(o, total ?: v, v, note, email, onDismiss) }
  val good = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email.trim())
  if (ask == "send") Confirm("לשלוח ל־${ltr(email.trim())} בקשת תשלום של ${money(sum ?: 0.0)}?", "שליחה", { ask = "" }) { ask = ""; send(sum!!) }
  if (ask == "again") Confirm("לשלוח שוב ל־${ltr(email.trim())} את בקשת התשלום של ${money(o.charge)}?", "שליחה", { ask = "" }) { ask = ""; send(o.charge) }
  if (ask == "cancel") Confirm("לבטל את בקשת התשלום? הלקוח לא יוכל לשלם אותה.", "ביטול הבקשה", { ask = "" }) { ask = ""; store.uncharge(o, onDismiss) }
  if (o.charge > 0) {
    Line("מחכים לתשלום", money(o.charge), Accent)
    Line("נשלחה", time(o.s("charge_at")))
    Quiet("כשהלקוח ישלם תגיע אליך התראה, והקבלה תתווסף להזמנה.")
    Main("בדיקה אם שולם", !store.busy, Icons.Rounded.Refresh) { store.syncPayment(o) }
    Second("שליחה חוזרת של המייל", Modifier.fillMaxWidth(), Icons.Rounded.Email, !store.busy && good) { ask = "again" }
    Second("ביטול הבקשה", Modifier.fillMaxWidth(), enabled = !store.busy, danger = true) { ask = "cancel" }
  } else {
    if (!agreed) Group(listOf({ Input("מחיר ההזמנה ₪", price, true, hint = "0", error = price.isNotBlank() && total == null) { price = it.take(12) } }))
    if (o.deposit > 0) Line("כבר שולם", money(o.deposit), Good)
    Group(listOfNotNull<@Composable () -> Unit>(
      if (o.deposit > 0) null else { { Input("כמה לחייב ₪", part ?: left?.let(::num).orEmpty(), true, hint = "0", error = wrong) { part = it.take(12) } } },
      { Input("המייל של הלקוח", email, ltr = true, error = email.isNotBlank() && !good) { onEmail(it) } },
      { Input("הודעה ללקוח, לא חובה", note, lines = 2) { note = it.take(1000) } }))
    if (o.deposit <= 0 && left != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Second("הכול", Modifier.weight(1f)) { part = null }; Second("חצי", Modifier.weight(1f)) { part = num(cents(left / 2)) } }
    if (wrong) Text(if (sum == null) "הסכום לא תקין." else if (sum > 5000) "אפשר לחייב עד 5,000 ₪ בתשלום אחד." else if (left != null && sum > left) "הסכום גבוה ממה שנשאר לתשלום." else "הסכום נמוך מדי.", color = MaterialTheme.colorScheme.error)
    else Quiet("הלקוח יקבל מייל עם כפתור לתשלום בכרטיס. אחרי התשלום הקבלה תישלח אליו ותתווסף להזמנה.")
    Main(if (store.busy) "רגע..." else "חיוב" + (sum?.takeIf { it > 0 }?.let { " של " + money(it) } ?: ""), !store.busy && good && sum != null && left != null && !wrong, Icons.Rounded.CreditCard) { ask = "send" }
  }
}

/** The label did not come out, so nothing was marked or sent yet. */
@Composable
private fun Unprinted(why: String, onDismiss: () -> Unit, again: () -> Unit, without: () -> Unit) = androidx.compose.ui.window.Dialog(onDismiss) {
  Column(Modifier.widthIn(max = 340.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surface).padding(22.dp), Arrangement.spacedBy(12.dp)) {
    Text("המדבקה לא הודפסה", style = MaterialTheme.typography.titleLarge); Text(why); Quiet("ההזמנה עוד לא סומנה כמוכנה, והלקוח עוד לא קיבל מייל.")
    Main("ניסיון נוסף", icon = Icons.Rounded.Print, onClick = again); Second("להמשיך בלי מדבקה", Modifier.fillMaxWidth(), onClick = without); Second("ביטול", Modifier.fillMaxWidth(), onClick = onDismiss)
  }
}

/** Sets a price for a custom job and sends it to the customer. */
@Composable
private fun QuotePanel(store: Store, o: Row, email: String, onEmail: (String) -> Unit) {
  var price by remember(o.n("quote_price")) { mutableStateOf(listOf(o.n("quote_price"), o.n("final_price")).firstOrNull { it > 0 }?.let(::num).orEmpty()) }
  var text by remember(o.s("quote_note")) { mutableStateOf(o.s("quote_note")) }
  var ask by remember { mutableStateOf("") }
  val p = price.amount()?.takeIf { it > 0 }
  if (ask == "send") Confirm("לשלוח ל־${ltr(email.trim())} הצעת מחיר של ${money(p ?: 0.0)}?", "שליחה", { ask = "" }) { store.quote(o, p!!, text, email) }
  if (ask == "agreed") Confirm("הלקוח אישר לך מחיר של ${money(p ?: 0.0)}? ההזמנה תעבור להכנה בלי מייל.", "אישר", { ask = "" }) { store.agreed(o, p!!, text) }
  Panel {
    Heading("הצעת מחיר")
    when (o.s("quote_status")) {
      "sent" -> Text("נשלחה ${time(o.s("quote_sent_at"))}. מחכים לתשובה של הלקוח.", color = Accent)
      "declined" -> Text("הלקוח דחה את ההצעה. אפשר לשלוח הצעה חדשה.", color = MaterialTheme.colorScheme.error)
      else -> Quiet("הלקוח יקבל מייל מעוצב עם המחיר, הפרטים וכפתור לאישור.")
    }
    Field("מחיר ב־₪", price, number = true, error = price.isNotBlank() && p == null) { price = it }
    Field("מה כולל המחיר וכל מידע נוסף", text, lines = 4) { text = it }
    Field("המייל של הלקוח", email) { onEmail(it) }
    Main("אישור הצעת מחיר", !store.busy && p != null && Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(email.trim()), Icons.Rounded.Email) { ask = "send" }
    Second("הלקוח כבר אישר לי", Modifier.fillMaxWidth(), Icons.Rounded.Check, !store.busy && p != null) { ask = "agreed" }
  }
}

private fun isPicture(path: String) = Regex("\\.(png|jpe?g|webp|heic|gif)$", RegexOption.IGNORE_CASE).containsMatchIn(path.substringBefore("?"))

/** Everything about one thing that was ordered: photo, model, the customer's wishes, and a prompt for making it. */
@Composable
fun ItemScreen(store: Store, orderId: String, index: Int) {
  val o = store.history.find { it.id == orderId } ?: return if (store.loading) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() } else Empty("הפריט לא נמצא")
  val item = o.rows("items").getOrNull(index) ?: return Empty("הפריט לא נמצא")
  val context = LocalContext.current
  val product = store.products.find { it.id.isNotEmpty() && it.id == item.s("productId") }
  var photo by remember { mutableStateOf<String?>(null) }; var model by remember { mutableStateOf<(suspend () -> ByteArray)?>(null) }
  val picture = item.picture(store); val colors = item.colors(store)
  val tint = colors.firstNotNullOfOrNull { c -> store.colors.find { it.s("name") == c }?.s("hex")?.ifBlank { null } }?.let(::hexColor) ?: Color(0xFFB8BCC6)
  photo?.let { PhotoViewer(it) { photo = null } }
  model?.let { load -> ModelViewer(item.itemName(), tint, { model = null }, load) }
  Page {
    item {
      Hero(picture, 360.dp, if (picture.isBlank()) null else { { photo = picture } }) {
        Text(item.itemName(), style = MaterialTheme.typography.titleLarge)
        Text(listOfNotNull("כמות ${maxOf(1, item.i("quantity"))}", item.n("lineTotal").takeIf { it > 0 }?.let(::money)).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
      }
    }
    if (product?.b("has_stl") == true || picture.isNotBlank()) item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (product?.b("has_stl") == true) Reach("מודל תלת־ממד", Icons.Rounded.ViewInAr) { model = { store.productModel(product.id) } }
        if (picture.isNotBlank()) Reach("הגדלת התמונה", Icons.Rounded.ZoomIn) { photo = picture }
        product?.s("print_link")?.takeIf { it.startsWith("https://") }?.let { link -> Reach("קובץ הדפסה", Icons.Rounded.Print) { context.open(link) } }
      }
    }
    item {
      Panel {
        Heading("מה הלקוח בחר")
        Line("כמות", maxOf(1, item.i("quantity")).toString())
        if (colors.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text("צבעים", Modifier.weight(1f)); colors.forEach { c -> store.colors.find { it.s("name") == c }?.let { Swatch(it.s("hex"), 22); Spacer(Modifier.width(6.dp)) }; Text(c, Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium) }
        }
        if (item.s("size").isNotBlank()) Line("מידה", item.s("size"))
        if (item.s("variant").isNotBlank()) Line("סוג", item.s("variant"))
        if (item.n("unitPrice") > 0) Line("מחיר ליחידה", money(item.n("unitPrice")))
        if (item.s("customText").isNotBlank()) { Quiet("כיתוב"); Text(item.s("customText"), style = MaterialTheme.typography.titleMedium) }
      }
    }
    if (o.s("notes").isNotBlank()) item { Panel { Heading("הערות הלקוח"); Text(o.s("notes")) } }
    if (o.files.isNotEmpty()) item {
      Panel {
        Heading("קבצים מהלקוח")
        o.files.forEachIndexed { i, path ->
          val shown = isPicture(path); var url by remember(path) { mutableStateOf("") }
          LaunchedEffect(path) { if (shown) url = runCatching { store.fileUrl(path) }.getOrDefault("") }
          Cell({
            if (path.substringBefore("?").endsWith(".stl", true)) model = { store.api.bytes(store.fileUrl(path)) }
            else if (shown && url.isNotBlank()) photo = url
            else store.act(null) { context.open(store.fileUrl(path)) }
          }) { if (shown) Photo(url, 46, 12) else Bubble(Icons.Rounded.ViewInAr, Steel, 46); Text("קובץ ${i + 1}", Modifier.weight(1f).padding(start = 14.dp)) }
        }
      }
    }
    if (product == null) item { PromptPanel(o, item, colors, picture.isNotBlank() || o.files.any(::isPicture)) }
  }
}

/** Builds the prompt from the order itself, with fixed wording. Nothing is sent anywhere until the owner copies it. */
@Composable
private fun PromptPanel(o: Row, item: Row, colors: List<String>, hasPhoto: Boolean) {
  var english by rememberSaveable { mutableStateOf("en") }; var style by rememberSaveable { mutableStateOf("real") }; var supports by rememberSaveable { mutableStateOf(true) }; var parts by rememberSaveable { mutableStateOf(colors.size > 1) }; var attach by rememberSaveable { mutableStateOf(hasPhoto) }
  val made = remember(english, style, supports, parts, attach, item, o) { prompt(o, item, colors, english == "en", style, supports, parts, attach) }
  var text by remember(made) { mutableStateOf(made) }
  val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current; val context = LocalContext.current; var copied by remember(text) { mutableStateOf(false) }
  Panel {
    Heading("פרומפט ליצירת המודל")
    Quiet("נבנה מפרטי ההזמנה. מעתיקים ומדביקים בכל AI שיוצר מודלים.")
    Filters(listOf("en" to "אנגלית", "he" to "עברית"), english) { english = it }
    Filters(listOf("real" to "מציאותי", "cute" to "חמוד", "clean" to "נקי", "geo" to "גאומטרי"), style) { style = it }
    Toggle("להדפיס בלי תמיכות", supports) { supports = it }
    if (colors.size > 1) Toggle("כל צבע כחלק נפרד", parts) { parts = it }
    if (hasPhoto) Toggle("לפי התמונה של הלקוח", attach) { attach = it }
    Field("הפרומפט", text, lines = 6) { text = it }
    Main(if (copied) "הועתק" else "העתקת הפרומפט", icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy) { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)); copied = true }
    Second("שליחה לאפליקציה אחרת", Modifier.fillMaxWidth(), Icons.Rounded.Share) { context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null)) }
    if (attach) Quiet("צרפו לפרומפט גם את התמונה. פותחים אותה מלמעלה.")
  }
}

private fun prompt(o: Row, item: Row, colors: List<String>, en: Boolean, style: String, supports: Boolean, parts: Boolean, attach: Boolean): String = buildList {
  val name = item.itemName(); val text = item.s("customText"); val notes = o.s("notes").trim()
  if (en) {
    add("Create one 3D model that is ready for FDM 3D printing.")
    add("What to make (described in Hebrew): $name")
    if (attach) add("Use the attached photo as the reference for the shape, proportions and recognisable details.")
    if (item.s("size").isNotBlank()) add("Real size: ${item.s("size")}. Work in millimetres.") else add("Work in millimetres.")
    if (item.s("variant").isNotBlank()) add("Version requested: ${item.s("variant")}")
    if (text.isNotBlank()) add("Text on the model. Copy it exactly as written, Hebrew runs right to left, do not translate or mirror it: \"$text\"")
    if (colors.isNotEmpty()) add("Colours: ${colors.joinToString(", ")}." + if (parts) " Make every colour a separate part that fits together exactly." else "")
    if (notes.isNotBlank()) add("The customer's notes on the whole order (use only what concerns this item): \"$notes\"")
    add("Style: " + when (style) { "cute" -> "cute and friendly, soft rounded shapes, slightly large features."; "clean" -> "clean and minimal, smooth surfaces, few details."; "geo" -> "geometric, flat facets and crisp edges."; else -> "realistic, true proportions and natural detail." })
    add("Printing rules:\n- one closed, watertight mesh with no holes, loose pieces or inside faces\n- a flat, stable base\n- walls at least 1.2 mm thick, and raised or engraved details at least 0.8 mm\n" + (if (supports) "- no overhang steeper than 45 degrees, so it prints without supports\n" else "- keep supports away from visible surfaces\n") + "- no thin parts that would snap")
    add("Deliver an STL file.")
  } else {
    add("צור מודל תלת־ממד אחד שמוכן להדפסת FDM.")
    add("מה ליצור: $name")
    if (attach) add("התמונה המצורפת היא הבסיס לצורה, לפרופורציות ולפרטים המזוהים.")
    if (item.s("size").isNotBlank()) add("מידה אמיתית: ${item.s("size")}. עבוד במילימטרים.") else add("עבוד במילימטרים.")
    if (item.s("variant").isNotBlank()) add("סוג: ${item.s("variant")}")
    if (text.isNotBlank()) add("הכיתוב על המודל. להעתיק בדיוק, מימין לשמאל, בלי לתרגם ובלי להפוך: \"$text\"")
    if (colors.isNotEmpty()) add("צבעים: ${colors.joinToString(", ")}." + if (parts) " כל צבע הוא חלק נפרד שמתחבר בדיוק לאחרים." else "")
    if (notes.isNotBlank()) add("ההערות של הלקוח על כל ההזמנה (להשתמש רק במה שנוגע לפריט הזה): \"$notes\"")
    add("סגנון: " + when (style) { "cute" -> "חמוד וידידותי, צורות רכות ומעוגלות."; "clean" -> "נקי ומינימלי, משטחים חלקים ומעט פרטים."; "geo" -> "גאומטרי, משטחים ישרים וקצוות חדים."; else -> "מציאותי, פרופורציות נכונות ופרטים טבעיים." })
    add("כללי הדפסה:\n- גוף אחד סגור ואטום, בלי חורים, חלקים מנותקים או משטחים פנימיים\n- בסיס שטוח ויציב\n- דפנות בעובי 1.2 מ״מ לפחות, ופרטים בולטים או חרוטים של 0.8 מ״מ לפחות\n" + (if (supports) "- בלי שיפוע של יותר מ־45 מעלות, כדי להדפיס בלי תמיכות\n" else "- לשמור את התמיכות הרחק מהמשטחים הגלויים\n") + "- בלי חלקים דקים שיישברו")
    add("לספק קובץ STL.")
  }
}.joinToString("\n\n")

/** Orders that were deleted in the last week. */
@Composable
fun BinScreen(store: Store) = Page {
  if (store.bin.isEmpty()) item { Empty("הסל ריק", Icons.Rounded.DeleteOutline) }
  else {
    item { Caption("הזמנה שנמחקה נשארת כאן שבוע. אחרי זה היא יורדת מהאפליקציה, ונשמרת רק בהיסטוריה של הלקוח.") }
    items(store.bin.size, { store.bin[it].id }) { i ->
      val o = store.bin[i]; val left = store.binDays(o)
      Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Photo(o.photo(store), 58)
          Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(o.s("customer_name"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet("הזמנה ${ltr(o.number)} · ${money(o.n("final_price"))}"); Text(if (left == 1) "נשאר יום אחד" else "נשארו $left ימים", style = MaterialTheme.typography.bodySmall, color = if (left <= 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Second("שחזור ההזמנה", Modifier.fillMaxWidth(), Icons.Rounded.Restore, !store.busy) { store.restore(o) }
      }
    }
  }
}

/** Where the order stands: received, paid, approved. */
@Composable
private fun Steps(o: Row) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
  val steps = listOf("התקבלה" to true, if (o.manual) "סוכם מחיר" to (o.done || o.s("quote_status") == "accepted") else "שולמה" to o.paid, "מוכנה" to o.done, "נמסרה" to o.s("picked_up_at").isNotBlank())
  steps.forEachIndexed { i, (label, on) ->
    if (i > 0) Box(Modifier.weight(1f).height(3.dp).background(if (on) Mint else MaterialTheme.colorScheme.surfaceVariant, CircleShape))
    Column(Modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      Box(Modifier.size(28.dp).background(if (on) Mint else MaterialTheme.colorScheme.surfaceVariant, CircleShape), Alignment.Center) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), Color.White) }
      Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Good else MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

private fun colorName(store: Store, hex: String) = store.colors.find { it.s("hex").equals(hex, true) }?.s("name") ?: hex
private fun summary(o: Row) = buildString {
  appendLine("✅ ההזמנה שלך ב־Magic 3D מוכנה לאיסוף"); appendLine()
  o.rows("items").forEach { appendLine("• ${it.itemName()} ×${maxOf(1, it.i("quantity"))}") }
  appendLine(); appendLine("סה״כ: ${money(o.n("final_price"))}")
  if (o.deposit > 0) appendLine("שולמה מקדמה: ${money(o.deposit)}, נשאר לתשלום: ${money(o.left)}")
  if (o.s("admin_confirmation_note").isNotBlank()) appendLine(o.s("admin_confirmation_note"))
  append("📍 איסוף עצמי: דרך המלך 10, גני תקווה. תאמו איתנו שעה לפני שיוצאים.")
}

@Composable
fun CustomersScreen(store: Store) {
  var query by rememberSaveable { mutableStateOf("") }
  val customers = remember(store.history) { store.history.filter { it.contact.isNotBlank() && !it.verifying }.groupBy { it.contact }.toList().sortedByDescending { (_, all) -> all.first().s("created_at") } }
  val shown = customers.filter { (contact, orders) -> query.isBlank() || query.trim().lowercase() in "$contact ${orders.first().s("customer_name")} ${orders.first().s("customer_email")}".lowercase() }
  Page {
    item {
      Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) { Text("${customers.size}", style = MaterialTheme.typography.displayMedium); Text(if (customers.size == 1) "לקוח אחד" else "לקוחות") }
          Column(horizontalAlignment = Alignment.End) { Text("${customers.count { it.second.size > 1 }}", style = MaterialTheme.typography.headlineMedium); Text("חזרו להזמין שוב", style = MaterialTheme.typography.bodyMedium) }
        }
      }
    }
    item { SearchBox(query, "שם, טלפון או מייל") { query = it } }
    if (shown.isEmpty() && !store.loading) item { Empty("לא נמצאו לקוחות") }
    if (shown.isNotEmpty()) item { Group(shown.map { (contact, orders) -> {
      Cell({ store.go("customer:$contact") }) {
        Initial(orders.first().s("customer_name"), 50); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(orders.first().s("customer_name"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet(ltr(contact)) }
        Column(horizontalAlignment = Alignment.End) { Text(money(orders.filter { it.done }.sumOf { it.n("final_price") }), style = MaterialTheme.typography.titleSmall); Text(if (orders.size == 1) "הזמנה אחת" else "${orders.size} הזמנות", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
      }
    } }, 82) }
  }
}

@Composable
fun CustomerScreen(store: Store, contact: String) {
  val orders = store.history.filter { it.contact == contact && !it.verifying }
  val first = orders.firstOrNull() ?: return Empty("הלקוח לא נמצא")
  val context = LocalContext.current
  val phone = orders.firstNotNullOfOrNull { it.s("customer_phone").ifBlank { null } }; val email = orders.firstNotNullOfOrNull { it.s("customer_email").ifBlank { null } }
  var edit by remember { mutableStateOf(false) }
  if (edit) Sheet("פרטי הלקוח", { edit = false }) {
    var n by remember { mutableStateOf(first.s("customer_name")) }; var p by remember { mutableStateOf(phone.orEmpty()) }; var e by remember { mutableStateOf(email.orEmpty()) }
    val pOk = p.isBlank() || p.count { it.isDigit() } in 9..15; val eOk = e.isBlank() || Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+").matches(e.trim())
    Group(listOf({ Input("שם", n) { n = it.take(200) } }, { Input("טלפון", p, ltr = true, error = !pOk) { p = it.take(30) } }, { Input("מייל", e, ltr = true, error = !eOk) { e = it } }))
    Quiet("השינוי נשמר בכל ${orders.size} ההזמנות של הלקוח." + if (e.trim().lowercase() != email.orEmpty()) " קישורים אישיים שנשלחו למייל הקודם יפסיקו לעבוד." else "")
    Main("שמירה", !store.busy && n.isNotBlank() && pOk && eOk && (p.isNotBlank() || e.isNotBlank()), Icons.Rounded.Check) { store.saveCustomer(orders, n.trim(), p.trim(), e.trim().lowercase()) { edit = false } }
  }
  TopAction(Icons.Rounded.Edit, "עריכת הלקוח") { edit = true }
  Page {
    item { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { Initial(first.s("customer_name"), 96); Text(first.s("customer_name"), style = MaterialTheme.typography.headlineMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center); if (phone != null) Quiet(ltr(phone)); if (email != null) Quiet(ltr(email)) } }
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (phone != null) { Reach("וואטסאפ", Icons.AutoMirrored.Rounded.Chat) { context.open("https://wa.me/${digits(phone)}") }; Reach("חיוג", Icons.Rounded.Call) { context.open("tel:+${digits(phone)}") } }
        if (email != null) Reach("מייל", Icons.Rounded.Email) { context.open("mailto:$email") }
      }
    }
    // Unpaid and test payments are not money received.
    item { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { Stat("הזמנות", "${orders.size}"); Stat("שהושלמו", money(orders.filter { it.done }.sumOf { it.n("final_price") }), Accent); Stat("לקוח מאז", day(orders.last().s("created_at"))?.let { ltr("${it.monthValue}.${it.year}") } ?: "") } }
    item { Text("כל ההזמנות", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.headlineSmall) }
    item { Group(orders.map { o -> {
      if (o.s("deleted_at").isBlank()) OrderCell(store, o)
      else Cell { Photo(o.photo(store), 58); Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(o.what(), maxLines = 1, overflow = TextOverflow.Ellipsis); Quiet("נמחקה מהרשימה · ${time(o.s("created_at"))}") }; Text(money(o.n("final_price")), style = MaterialTheme.typography.titleSmall) }
    } }, 90) }
  }
}
