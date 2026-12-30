package il.co.magic3d.admin

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

enum class Gate { SignIn, Locked, Open }

val Row.paid get() = s("green_invoice_status") in listOf("paid", "sandbox_paid")
val Row.verifying get() = s("green_invoice_status") in listOf("payment_pending", "sandbox_pending")
val Row.done get() = s("confirmation_status") == "confirmed"
/** Same rule as the server: a verified payment with its document, or a price the customer accepted. */
val Row.manual get() = s("green_invoice_status").isBlank()
val Row.canApprove get() = !done && (paid && s("green_invoice_document_id").isNotBlank() || manual && s("quote_status") == "accepted")
/** Made to order, so its receipt is not made by the shop. */
val Row.custom get() = s("order_type") != "catalog"
/** Money taken before the work began, and what is still to be collected. */
val Row.deposit get() = if (manual) n("deposit_amount") else 0.0
val Row.left get() = if (manual) cents(maxOf(0.0, n("final_price") - deposit)) else 0.0
/** What this customer was asked to pay by card and did not pay yet. */
val Row.charge get() = if (manual && custom) n("charge_amount") else 0.0
/** The receipts kept with the order: those the owner attached, and those of online payments. The shop's own receipt of a full payment is opened by itself. */
val Row.receipts: List<Paper> get() = (if (!manual) emptyList() else if (s("receipt_uploaded_at").isNotBlank()) listOf(Paper(0, s("receipt_uploaded_at"), "", "receipts/$id.pdf")) else emptyList()) +
  rows("receipt_files").map { Paper(it.i("n"), it.s("at"), it.s("what"), "receipts/$id-${it.i("n")}.pdf") }
class Paper(val n: Int, val at: String, val what: String, val path: String) { val title get() = when (what) { "deposit" -> "קבלה על המקדמה"; "rest" -> "קבלה על היתרה"; "all" -> "קבלה על כל הסכום"; else -> "קבלה" } }
/** Nobody has paid and no price was agreed yet. */
val Row.needsQuote get() = !done && manual && s("quote_status") != "accepted"
val Row.contact get() = s("customer_phone").filter { it.isDigit() }.let { if (it.startsWith("972")) "0" + it.drop(3) else it }.ifBlank { s("customer_email").lowercase() }

class Store(app: Application) : AndroidViewModel(app) {
  private val c: Context get() = getApplication()
  val vault = Vault(app)
  var api = Api(BuildConfig.API_URL, BuildConfig.API_KEY); private set
  var gate by mutableStateOf(if (vault.hasToken) Gate.Locked else Gate.SignIn)
  var busy by mutableStateOf(false)
  var loading by mutableStateOf(false)
  var offline by mutableStateOf<String?>(null)
  var message by mutableStateOf<String?>(null)
  /** The message reports a failure. */
  var bad by mutableStateOf(false)
  /** Goes up when an order is approved, to play the celebration. */
  var party by mutableStateOf(0)
  var lockError by mutableStateOf<String?>(null)

  /** Every order, including those in the bin: a customer's history is never lost. */
  var history by mutableStateOf(listOf<Row>())
  var orders by mutableStateOf(listOf<Row>())
  var bin by mutableStateOf(listOf<Row>())
  var mailOn by mutableStateOf<Boolean?>(null)
  var products by mutableStateOf(listOf<Row>())
  var reviews by mutableStateOf(listOf<Row>())
  /** Reviews copied from the shop's Google page; the website shows them. */
  var googled by mutableStateOf(listOf<Row>())
  var notes by mutableStateOf(listOf<Row>())
  var colors by mutableStateOf(listOf<Row>())
  var materials by mutableStateOf(listOf<Row>())
  var transactions by mutableStateOf(listOf<Row>())
  var sale by mutableStateOf<Row?>(null)
  var suggestion by mutableStateOf<JSONObject?>(null)
  var pushOn by mutableStateOf(false)
  var pushBusy by mutableStateOf(false)
  var pushError by mutableStateOf<String?>(null)
  /** Print hours of each product, and private notes on orders: tables only the admin can read. */
  var hours by mutableStateOf(mapOf<String, Double>())
  var notesOf by mutableStateOf(mapOf<String, String>())
  var pickup by mutableStateOf(JSONObject())
  /** An order whose label did not print: it waits for a decision before anything is marked or sent. */
  class Stuck(val o: Row, val note: String, val photo: android.net.Uri?, val why: String)
  var stuck by mutableStateOf<Stuck?>(null)
  /** For the phone's own print window. */
  /** The scanner was closed over this order. */
  var unscanned by mutableStateOf<Row?>(null)
  /** The only order whose checklist may be opened: its label was just scanned. */
  var handing by mutableStateOf(""); private set
  private var waiting: String? = null
  /** Whether receipts are real ones. Null until the server says. */
  var live by mutableStateOf<Boolean?>(null)
  val printer = Printer(app)
  var rollId by mutableStateOf(printer.inside)
  val stack = mutableStateListOf("home")
  val screen get() = stack.last()

  init { api.onToken = vault::save }

  /** Debug builds only: a pretend shop for automatic checks. */
  fun demo(url: String, unlocked: Boolean) {
    if (!BuildConfig.CHECK) return
    api = Api(url, "demo").also { if (!unlocked) it.onToken = vault::save }
    if (unlocked) gate = Gate.SignIn // no fingerprint window over the screens being checked
    if (unlocked) viewModelScope.launch { api.signIn("demo@example.com", "demo"); gate = Gate.Open; reload() }
  }

  fun go(to: String) { if (to in listOf("home", "orders", "reviews", "products", "more")) { stack.clear(); if (to != "home") stack.add("home") }; if (stack.lastOrNull() != to) stack.add(to) }
  fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

  private fun explain(e: Exception) = when {
    e is ApiError && e.message == "Invalid login credentials" -> "המייל או הסיסמה לא נכונים"
    e is ApiError -> e.message ?: "הפעולה נכשלה"
    e is IOException -> "אין חיבור לאינטרנט. נסו שוב."
    else -> "הפעולה נכשלה. נסו שוב."
  }

  /** Runs one change, shows the outcome, and reloads what it touched. */
  fun act(success: String?, then: () -> Unit = {}, reload: suspend () -> Unit = {}, task: suspend () -> Unit) {
    if (busy) return
    busy = true; bad = false
    viewModelScope.launch {
      try { task(); if (success != null) message = success; then(); runCatching { reload() } }
      catch (e: CancellationException) { throw e }
      catch (e: SignedOut) { signedOut() }
      catch (e: Exception) { bad = true; message = explain(e) }
      finally { busy = false }
    }
  }

  private fun signedOut() { vault.clear(); api.forget(); gate = Gate.SignIn; lockError = "פג תוקף ההתחברות. התחברו פעם אחת מחדש." }

  fun signIn(email: String, password: String) = act(null) {
    vault.clear()
    api.signIn(email.trim(), password)
    lockError = null
    gate = Gate.Locked
  }

  fun unlocked(result: Vault.Result) {
    when (result) {
      is Vault.Result.Cancelled, is Vault.Result.Unsupported, is Vault.Result.Quiet -> lockError = null
      is Vault.Result.Failed -> lockError = result.message
      is Vault.Result.SignInAgain -> { gate = Gate.SignIn; lockError = "צריך להתחבר פעם אחת מחדש, כי טביעות האצבע בטלפון השתנו." }
      is Vault.Result.Token -> {
        lockError = null
        if (api.signedIn) { gate = Gate.Open; reload(); return }
        busy = true
        viewModelScope.launch {
          try { api.resume(result.value); gate = Gate.Open; reload() }
          catch (e: SignedOut) { signedOut() }
          catch (e: CancellationException) { throw e }
          catch (e: Exception) { lockError = explain(e) }
          finally { busy = false }
        }
      }
    }
  }

  fun lock() { if (gate == Gate.Open) gate = Gate.Locked }

  fun signOut() = act(null) {
    val e = Push.endpoint(c)?.optString("endpoint")
    if (e != null) runCatching { api.delete("admin_push_subscriptions", "endpoint=eq.${enc(e)}") }
    Push.unregister(c); vault.clear(); api.forget()
    history = emptyList(); orders = emptyList(); bin = emptyList(); products = emptyList(); reviews = emptyList(); notes = emptyList(); transactions = emptyList()
    stack.clear(); stack.add("home"); gate = Gate.SignIn
  }

  suspend fun loadOrders() {
    history = api.all("orders?select=*&order=created_at.desc,id.desc")
    orders = history.filter { it.s("deleted_at").isBlank() }
    bin = history.filter { o -> binDays(o) > 0 }.sortedByDescending { it.s("deleted_at") }
  }
  /** Days left to bring an order back; 0 when it is not in the bin any more. */
  fun binDays(o: Row): Int = runCatching { java.time.OffsetDateTime.parse(o.s("deleted_at")).plusDays(7) }.getOrNull()?.let { end ->
    val h = java.time.Duration.between(java.time.OffsetDateTime.now(), end).toMinutes(); if (h <= 0) 0 else ((h + 1439) / 1440).toInt()
  } ?: 0
  suspend fun loadProducts() { products = api.all("products?select=$PRODUCT_COLUMNS&order=created_at.desc,id.desc") }
  suspend fun loadPrivate() {
    hours = api.all("product_private?select=product_id,print_hours&order=product_id").filter { it.n("print_hours") > 0 }.associate { it.s("product_id") to it.n("print_hours") }
    notesOf = api.all("order_private?select=order_id,note&order=order_id").associate { it.s("order_id") to it.s("note") }
  }
  suspend fun loadReviews() {
    reviews = api.all("customer_reviews?select=*&order=created_at.desc,id.desc")
    googled = api.all("google_reviews?select=*&order=written_on.desc,id.desc")
  }
  suspend fun loadNotes() { notes = api.get("admin_notifications?select=*&order=created_at.desc&limit=50") }
  suspend fun loadColors() { colors = api.all("available_colors?select=*&order=sort_order.asc,id.asc") }
  suspend fun loadMaterials() { materials = api.all("materials?select=*&order=sort_order.asc,id.asc") }
  suspend fun loadTransactions() { transactions = api.all("business_transactions?select=*&order=created_at.desc,id.desc") }
  suspend fun loadSettings() {
    sale = api.get("sale_settings?select=*&limit=1").firstOrNull()
    pickup = runCatching { JSONObject(api.get("admin_settings?select=value&key=eq.pickup_hours").firstOrNull()?.s("value").orEmpty()) }.getOrDefault(JSONObject())
    mailOn = runCatching { api.function("customer-orders", json("action" to "status")).optBoolean("mail") }.getOrNull()
  }

  fun reload() {
    if (loading || gate != Gate.Open) return
    loading = true
    viewModelScope.launch {
      try {
        coroutineScope {
          listOf(async { loadNotes() }, async { loadOrders() }, async { loadProducts() }, async { loadReviews() },
            async { loadColors() }, async { loadMaterials() }, async { loadTransactions() }, async { loadSettings() }, async { loadPrivate() }).forEach { it.await() }
        }
        offline = null
        waiting?.let { waiting = null; scanned(it) }
        syncPush()
      } catch (e: CancellationException) { throw e
      } catch (e: SignedOut) { signedOut()
      } catch (e: Exception) { offline = explain(e)
      } finally { loading = false }
    }
  }

  /** The light check while the app is open. */
  suspend fun poll() {
    if (gate != Gate.Open || !api.signedIn) return
    try { val before = notes.firstOrNull()?.id; loadNotes(); if (notes.firstOrNull()?.id != before) { loadOrders(); loadReviews() }; offline = null }
    catch (e: SignedOut) { signedOut() } catch (e: CancellationException) { throw e } catch (e: Exception) { offline = explain(e) }
  }

  suspend fun syncPush() {
    val e = Push.endpoint(c)
    if (e == null || !Push.shown(c)) { pushOn = false; return }
    try { api.upsert("admin_push_subscriptions", e); pushOn = true; pushError = null }
    catch (x: CancellationException) { throw x }
    catch (x: Exception) { pushOn = false; pushError = "הטלפון לא נשמר ברשימת ההתראות. ${explain(x)}" }
  }

  /** Turns alerts on, and ends with either a real test alert or a plain reason. */
  fun enablePush(quiet: Boolean = false) {
    if (pushBusy) return
    pushBusy = true; pushError = null
    viewModelScope.launch {
      try {
        val key = api.function("admin-push", json("action" to "key")).getString("publicKey")
        var reason: String? = null
        for (attempt in 1..3) {
          Push.saved(c, null, null)
          Push.register(c, key)
          withTimeoutOrNull(12_000) { while (Push.endpoint(c) == null && Push.failure(c) == null) delay(200) }
          if (Push.endpoint(c) != null) break
          reason = Push.failure(c) ?: "TIMEOUT"
          delay(1500)
        }
        if (Push.endpoint(c) == null) {
          pushError = when (reason) {
            "SERVICE_NOT_AVAILABLE", "TIMEOUT", "NO_ANSWER" -> "שירותי Google בטלפון לא ענו. בדקו אינטרנט, כבו VPN או חוסם פרסומות, ונסו שוב."
            "ACTION_REQUIRED" -> "בטלפון חסרים או כבויים שירותי Google Play, ובלעדיהם אין התראות."
            else -> "Google סירבה לרשום את הטלפון להתראות."
          } + " (קוד: $reason)"
        } else {
          syncPush()
          if (pushOn && !quiet) {
            // "On" is only said once an alert really landed on this phone. Google can refuse a new address for a minute.
            var landed = false
            for (attempt in 1..3) {
              val before = Push.received.value
              api.function("admin-push", json("action" to "test"))
              landed = withTimeoutOrNull(18_000) { Push.received.first { it > before } } != null
              if (landed) break
            }
            loadNotes()
            if (landed) { bad = false; message = "ההתראות פועלות! התראת הניסיון הגיעה" }
            else pushError = "הטלפון נרשם, אבל התראת הניסיון לא הגיעה. נסו שוב בעוד כמה דקות. (קוד: NOT_DELIVERED)"
          }
        }
      } catch (e: CancellationException) { throw e
      } catch (e: SignedOut) { signedOut()
      } catch (e: Exception) { pushError = explain(e)
      } finally {
        pushBusy = false
        pushError?.let { api.note = it.substringAfter("קוד: ", "OTHER").take(40).filter { ch -> ch.isLetterOrDigit() && ch.code < 128 || ch == '_' }; if (!quiet) { bad = true; message = "ההתראות לא הופעלו" } }
      }
    }
  }
  fun testPush() = act("נשלחה התראת בדיקה", reload = ::loadNotes) { api.function("admin-push", json("action" to "test")) }

  fun markRead(ids: List<String>) {
    if (ids.isEmpty()) return
    viewModelScope.launch { runCatching { api.update("admin_notifications", "id=in.(${ids.joinToString(",")})", json("read_at" to java.time.Instant.now().toString())); loadNotes() } }
  }

  /** The one button at the end of a job: the photo, the label, and only then the order is marked and the customer hears. */
  fun ready(o: Row, note: String, photo: android.net.Uri?, label: Boolean = true) = act(null, reload = { loadOrders(); loadProducts() }) {
    if (photo != null) addPhoto(o, photo)
    if (label && printer.auto) try { printer.print(o); rollId = printer.inside } catch (e: IOException) { stuck = Stuck(o, note, null, explain(e)); return@act }
    api.rpc("admin_confirm_order", json("_order_id" to o.id, "_note" to note.trim().ifBlank { null }))
    party++
    message = "ההזמנה מוכנה. " + try { mailed(api.function("customer-orders", json("action" to "ready", "order_id" to o.id))) } catch (e: ApiError) { bad = true; "המייל לא נשלח: ${e.message}" } catch (e: IOException) { bad = true; "המייל לא נשלח, כי אין חיבור." }
  }
  private suspend fun addPhoto(o: Row, photo: android.net.Uri) {
    val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { jpeg(c, photo) }.getOrElse { throw ApiError(400, "התמונה לא נפתחה. צלמו שוב.") } }
    api.update("orders", "id=eq.${o.id}", json("ready_photo" to api.uploadReady(o.id, bytes)))
  }
  fun photoAfter(o: Row, photo: android.net.Uri) = act("התמונה נשמרה. היא תיכנס למייל הבא", reload = ::loadOrders) { addPhoto(o, photo) }
  fun printLabel(o: Row) = act("המדבקה נשלחה למדפסת") { printer.print(o); rollId = printer.inside }
  fun saveDeposit(o: Row, amount: Double, then: () -> Unit) = act(if (amount > 0) "סומנה מקדמה של ${money(amount)}" else "המקדמה הוסרה", then, ::loadOrders) {
    api.update("orders", "id=eq.${o.id}&green_invoice_status=is.null", json("deposit_amount" to amount, "deposit_at" to if (amount > 0) o.s("deposit_at").ifBlank { java.time.Instant.now().toString() } else null))
  }
  /** Attaches a PDF receipt. One for the balance or for everything means that nothing is left to collect. */
  fun attach(o: Row, file: android.net.Uri, what: String) = act("הקבלה צורפה. היא תישלח ללקוח עם המיילים", reload = ::loadOrders) {
    val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { c.contentResolver.openInputStream(file)!!.use { it.readBytes() } }.getOrElse { throw ApiError(400, "הקובץ לא נפתח. בחרו אותו שוב.") } }
    if (bytes.size < 5 || String(bytes, 0, 5, Charsets.US_ASCII) != "%PDF-") throw ApiError(400, "זה לא קובץ PDF.")
    if (bytes.size > 8_000_000) throw ApiError(400, "הקובץ גדול מדי. אפשר עד 8 מגה.")
    val had = o.rows("receipt_files"); val n = (1..9).firstOrNull { k -> had.none { it.i("n") == k } } ?: throw ApiError(400, "אפשר לצרף עד 9 קבלות.")
    val now = java.time.Instant.now().toString(); api.uploadReceipt("receipts/${o.id}-$n.pdf", bytes)
    val row = JSONObject().put("receipt_files", org.json.JSONArray(had.map { it.j } + json("n" to n, "at" to now, "what" to what)))
    if (what in listOf("rest", "all") && o.n("final_price") > 0) { row.with("deposit_amount" to o.n("final_price"), "deposit_at" to o.s("deposit_at").ifBlank { now }); if (o.s("quote_status") != "accepted") row.with("quote_status" to "accepted", "quote_price" to o.n("final_price"), "quote_answered_at" to now) }
    api.update("orders", "id=eq.${o.id}&green_invoice_status=is.null", row)
  }
  fun detach(o: Row, p: Paper) = act("הקבלה הוסרה מההזמנה", reload = ::loadOrders) {
    api.update("orders", "id=eq.${o.id}", if (p.n == 0) json("receipt_uploaded_at" to null) else JSONObject().put("receipt_files", org.json.JSONArray(o.rows("receipt_files").filter { it.i("n") != p.n }.map { it.j })))
  }
  fun showReceipt(p: Paper, open: (String) -> Unit) = act(null) { open(api.readyUrl(p.path)) }
  fun uncollect(o: Row) = act("ההזמנה חזרה למצב מוכנה", reload = ::loadOrders) { api.update("orders", "id=eq.${o.id}", json("picked_up_at" to null)) }
  /** Everything on the list was checked: the order is the customer's now, and a thank-you goes out. */
  fun handed(o: Row) = act(null, reload = ::loadOrders) {
    api.update("orders", "id=eq.${o.id}", json("picked_up_at" to java.time.Instant.now().toString()))
    handing = ""; if (screen == "handover:${o.id}") back(); party++
    message = "ההזמנה נמסרה. " + try { mailed(api.function("customer-orders", json("action" to "thanks", "order_id" to o.id))).replace("קיבל מייל", "קיבל מייל תודה") } catch (e: ApiError) { bad = true; "מייל התודה לא נשלח: ${e.message}" } catch (e: IOException) { bad = true; "מייל התודה לא נשלח, כי אין חיבור." }
  }
  fun open(o: Row) { handing = o.id; if (screen != "order:${o.id}") go("order:${o.id}"); go("handover:${o.id}") }
  /** What to do with a label that was just scanned. A label scanned from outside waits for the finger and the orders. */
  fun scanned(text: String?) {
    if (gate != Gate.Open || orders.isEmpty()) { waiting = text; return }
    val o = Label.order(text)?.let { id -> orders.find { it.id == id } } ?: orders.find { Label.isShort(text, it) }
    bad = o == null || !o.done
    if (o == null) { message = "זו לא מדבקה של הזמנה מהרשימה"; return }
    if (o.done && o.s("picked_up_at").isBlank()) return open(o)
    go("order:${o.id}"); message = if (!o.done) "ההזמנה הזאת עוד לא סומנה כמוכנה" else "ההזמנה כבר נמסרה"
  }
  /** One set of details for all of a customer's orders. */
  fun saveCustomer(all: List<Row>, name: String, phone: String, email: String, then: () -> Unit) = act("פרטי הלקוח נשמרו", then, ::loadOrders) {
    api.update("orders", "id=in.(${all.joinToString(",") { it.id }})", json("customer_name" to name, "customer_phone" to phone, "customer_email" to email.ifBlank { null }))
    val at = "customer:" + Row(json("customer_phone" to phone, "customer_email" to email)).contact
    stack.indexOfLast { it.startsWith("customer:") }.takeIf { it >= 0 }?.let { stack[it] = at }
  }
  suspend fun loadLive() { live = runCatching { api.function("custom-receipt", json("action" to "mode")).getBoolean("live") }.getOrNull() }
  fun makeReceipt(o: Row, body: JSONObject, open: (String) -> Unit) = act(null, reload = ::loadOrders) {
    val r = api.function("custom-receipt", body.with("action" to "create", "order_id" to o.id))
    if (r.optBoolean("test")) message = "זו קבלת ניסיון. היא לא נשמרה ולא נשלחה ללקוח" else { party++; message = "קבלה ${r.optString("number")} יצאה"; if (screen == "receipt:${o.id}") back() }
    r.optString("url").takeIf { it.startsWith("https://") }?.let(open)
  }
  fun savePickup(v: JSONObject) = act("שעות האיסוף נשמרו", reload = ::loadSettings) { api.update("admin_settings", "key=eq.pickup_hours", json("value" to v.toString())) }
  fun saveNote(o: Row, text: String) = act("ההערה נשמרה", reload = ::loadPrivate) { api.upsert("order_private", json("order_id" to o.id, "note" to text.trim())) }
  suspend fun saveHours(id: String, value: Double?) { if (value != hours[id]) api.upsert("product_private", json("product_id" to id, "print_hours" to value)) }
  /** A hidden copy to change into something new. */
  fun copyProduct(p: Row) = act("נוצר עותק מוסתר", { back() }, ::loadProducts) {
    api.insert("products", json("name" to p.s("name") + " (עותק)", "description" to p.s("description").ifBlank { null }, "price" to p.n("price"), "cost_price" to p.n("cost_price"), "image_url" to p.s("image_url").ifBlank { null }, "print_link" to p.s("print_link").ifBlank { null }, "category" to p.s("category").ifBlank { "general" },
      "discount_percent" to p.i("discount_percent"), "in_stock" to false, "stock_quantity" to 0, "hidden" to true, "color_slots" to p.i("color_slots").coerceIn(1, 3), "colors" to p.list("colors"), "allow_custom_text" to p.b("allow_custom_text"), "allow_custom_image" to p.b("allow_custom_image")))
  }
  fun mailAgain(o: Row, email: String) = act(null, reload = ::loadOrders) { message = mailed(api.function("customer-orders", json("action" to "ready", "order_id" to o.id, "email" to email.trim()))) }
  private fun mailed(r: JSONObject) = if (r.optBoolean("sent")) "הלקוח קיבל מייל" else { bad = true; when (r.optString("reason")) {
    "not_configured" -> "המייל לא נשלח, כי תיבת המייל של העסק עוד לא מחוברת."
    "no_email" -> "המייל לא נשלח, כי אין להזמנה כתובת מייל."
    "demo" -> { bad = false; "זו הזמנת דמה, ולכן לא נשלח מייל." }
    else -> "המייל לא נשלח." } }
  fun quote(o: Row, price: Double, note: String, email: String) = act(null, reload = ::loadOrders) {
    message = mailed(api.function("customer-orders", json("action" to "quote", "order_id" to o.id, "price" to price, "note" to note.trim(), "email" to email.trim())))
  }
  /** The customer agreed by phone or WhatsApp. */
  fun agreed(o: Row, price: Double, note: String) = act("המחיר נקבע. אפשר להתחיל להכין", reload = ::loadOrders) {
    api.update("orders", "id=eq.${o.id}&green_invoice_status=is.null", json("quote_status" to "accepted", "quote_price" to price, "quote_note" to note.trim().ifBlank { null }, "quote_answered_at" to java.time.Instant.now().toString(), "total_price" to price, "final_price" to price, "discount_percent" to 0))
  }
  fun toBin(o: Row) = act("ההזמנה עברה לסל. אפשר לשחזר אותה שבוע מההגדרות", { back() }, { loadOrders(); loadNotes() }) { api.rpc("admin_bin_order", json("_order_id" to o.id)) }
  fun restore(o: Row) = act("ההזמנה חזרה", reload = ::loadOrders) { api.rpc("admin_bin_order", json("_order_id" to o.id, "_restore" to true)) }
  /** A customer's file: a public address as it is, a private one with a short-lived signature. */
  suspend fun fileUrl(path: String): String = if (path.startsWith("https://") || path.startsWith("http://")) path else
    api.function("order-file-access", json("action" to "read", "path" to path)).optString("signedUrl").ifBlank { throw ApiError(404, "הקובץ לא זמין") }
  suspend fun productModel(id: String): ByteArray = api.bytes(api.function("get-stl-url", json("productId" to id)).optString("signedUrl").ifBlank { throw ApiError(404, "אין קובץ מודל") })
  private suspend fun isPaid(o: Row) = try { api.function("morning-checkout", json("action" to "admin_sync", "order_id" to o.id)).optString("status") == "paid" }
    catch (e: ApiError) { if (e.code == 404) false else throw e }
  fun syncPayment(o: Row) = act(null, reload = ::loadOrders) { message = if (isPaid(o)) "התשלום אומת" else "עדיין לא נמצא תשלום מאומת" }
  /** Looks for the payment without a word, when an order that waits for one is opened. */
  suspend fun lookForPayment(o: Row) { runCatching { if (isPaid(o)) loadOrders() } }
  /** Asks one customer to pay by card. The server checks the amount, emails the customer, and files the receipt after the payment. */
  fun charge(o: Row, price: Double, amount: Double, note: String, email: String, then: () -> Unit) = act(null, then, ::loadOrders) {
    val r = api.function("customer-orders", json("action" to "charge", "order_id" to o.id, "price" to price, "amount" to amount, "note" to note.trim(), "email" to email.trim()))
    message = if (r.optBoolean("sent")) "בקשת תשלום של ${money(amount)} נשלחה ללקוח" else mailed(r)
  }
  fun uncharge(o: Row, then: () -> Unit) = act("בקשת התשלום בוטלה", then, ::loadOrders) { api.function("customer-orders", json("action" to "uncharge", "order_id" to o.id)) }
  fun receipt(o: Row, open: (String) -> Unit) = act(null) {
    val url = api.function("morning-checkout", json("action" to "admin_receipt", "order_id" to o.id)).optString("url")
    if (!url.startsWith("https://")) throw ApiError(404, "הקבלה עדיין לא זמינה")
    open(url)
  }

  fun save(table: String, id: String?, row: JSONObject, success: String, then: () -> Unit = {}, reload: suspend () -> Unit) = act(success, then, reload) {
    if (id == null) api.insert(table, row) else api.update(table, "id=eq.$id", row)
  }
  fun remove(table: String, id: String, success: String, then: () -> Unit = {}, reload: suspend () -> Unit) = act(success, then, reload) { api.delete(table, "id=eq.$id") }
  fun removeProduct(id: String, then: () -> Unit) = act("המוצר נמחק", then, ::loadProducts) { api.function("admin-delete-product", json("id" to id)) }
  fun suggest() = act(null) { suggestion = api.function("daily-model-suggestion", json("nonce" to System.currentTimeMillis())).optJSONObject("suggestion") ?: throw ApiError(404, "לא התקבלה הצעה") }
  fun importSuggestion() = act("המוצר נוסף כטיוטה מוסתרת", { suggestion = null }, ::loadProducts) {
    val s = Row(suggestion ?: throw ApiError(404, "אין הצעה"))
    api.insert("products", json("name" to s.s("name"), "description" to s.s("description"), "price" to s.n("recommended_price"), "cost_price" to s.n("estimated_cost"), "image_url" to s.s("image_url").ifBlank { null }, "print_link" to s.s("source_url"),
      "category" to "general", "in_stock" to false, "stock_quantity" to 0, "hidden" to true, "color_slots" to 1, "colors" to colors.map { it.s("hex") }))
  }

  val today: LocalDate get() = LocalDate.now()

  private companion object {
    const val PRODUCT_COLUMNS = "id,name,description,price,image_url,category,in_stock,stock_quantity,discount_percent,colors,created_at,print_link,allow_custom_text,allow_custom_image,color_slots,cost_price,has_stl,hidden"
  }
}
