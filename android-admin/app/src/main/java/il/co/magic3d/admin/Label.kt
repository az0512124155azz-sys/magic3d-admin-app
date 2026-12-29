package il.co.magic3d.admin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.oned.Code128Writer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** A Brother DK roll. Sizes are in printer dots, 300 to the inch; a height of 0 means the tape is cut to length. */
class Roll(val id: String, val label: String, val width: Int, val height: Int, val margin: Int, val mmWidth: Int, val mmLength: Int, val red: Boolean = false)
val ROLLS = listOf(
  Roll("DK-22205", "62 מ״מ רציף (DK-22205)", 696, 0, 12, 62, 0), Roll("DK-22251", "62 מ״מ שחור ואדום (DK-22251)", 696, 0, 12, 62, 0, true),
  Roll("DK-11209", "62×29 מ״מ (DK-11209)", 696, 271, 12, 62, 29), Roll("DK-11202", "62×100 מ״מ (DK-11202)", 696, 1109, 12, 62, 100),
  Roll("DK-22225", "38 מ״מ רציף (DK-22225)", 413, 0, 12, 38, 0), Roll("DK-11208", "38×90 מ״מ (DK-11208)", 413, 991, 12, 38, 90),
  Roll("DK-22210", "29 מ״מ רציף (DK-22210)", 306, 0, 6, 29, 0), Roll("DK-11201", "29×90 מ״מ (DK-11201)", 306, 991, 6, 29, 90))

/** P-touch tapes: width in mm to the dots the head can print on them (180 to the inch, centred on a head of 128). The printer calls 3.5 mm "4". */
val TAPES = mapOf(4 to 24, 6 to 32, 9 to 50, 12 to 70, 18 to 112, 24 to 128)
fun tapeName(mm: Int) = if (mm == 4) "3.5 מ״מ" else "$mm מ״מ"

object Label {
  private const val LINK = "magic3d://order/"
  /** The code holds only the order's id. It means nothing outside this app. */
  fun link(id: String) = LINK + id
  fun order(text: String?): String? = text?.trim()?.takeIf { it.startsWith(LINK) }?.removePrefix(LINK)?.takeIf { Regex("[0-9a-f-]{36}").matches(it) }

  /** The short code that goes on narrow tape: only the order's number. */
  fun short(o: Row) = "M3D" + o.number.filter { it.isLetterOrDigit() && it.code < 128 }.uppercase()
  fun isShort(text: String?, o: Row) = text?.trim() == short(o)

  /** One strip of tape, drawn the way it is read. Narrow tape gets a bar code and one line; from 12 mm there is room for a square code and more lines. */
  fun strip(c: Context, o: Row, mm: Int): Bitmap {
    val h = TAPES[mm] ?: 32; val square = h >= 63; val ink = Paint().apply { color = Color.BLACK; isAntiAlias = false }
    val code = if (square) QRCodeWriter().encode(short(o), BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
      else Code128Writer().encode(short(o), BarcodeFormat.CODE_128, 0, 1, mapOf(EncodeHintType.MARGIN to 0))
    val cell = if (square) h / code.height else 2; val size = code.width * cell; val quiet = if (square) 4 * cell else 20
    val heebo = ResourcesCompat.getFont(c, R.font.heebo); val bold = android.graphics.Typeface.create(heebo, android.graphics.Typeface.BOLD)
    fun line(s: String, px: Float, strong: Boolean): StaticLayout {
      val paint = TextPaint().apply { color = Color.BLACK; textSize = px; typeface = if (strong) bold else heebo; isAntiAlias = true }
      return StaticLayout.Builder.obtain(s, 0, s.length, paint, minOf(420, kotlin.math.ceil(paint.measureText(s)).toInt() + 4)).setTextDirection(TextDirectionHeuristics.RTL).setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
    }
    val who = o.s("customer_name").ifBlank { "הזמנה" }; val items = o.rows("items").map { i -> "${maxOf(1, i.i("quantity"))}× ${i.s("productName").ifBlank { i.s("name") }.ifBlank { "מוצר" }}" }
    val parts = if (!square) listOf(line("$who  ${ltr(o.number)}", minOf(34f, h * .74f), true)) else {
      val rows = if (h < 100) 0 else if (h < 120) 1 else 2
      val some = if (items.size <= rows) items else if (rows == 1) listOf("${items.size} פריטים") else items.take(maxOf(0, rows - 1)) + "ועוד ${items.size - maxOf(0, rows - 1)}"
      val px = h / (if (rows == 0) 3.15f else 1.5f * (2 + rows))
      listOf(line(who, px * 1.12f, true), line("הזמנה ${ltr(o.number)}", px, true)) + (if (rows > 0) some.map { line(it, px * .92f, false) } else emptyList())
    }
    val room = parts.maxOf { it.width }; val face = Bitmap.createBitmap(quiet + size + quiet + room, h, Bitmap.Config.ARGB_8888); val canvas = Canvas(face); canvas.drawColor(Color.WHITE)
    val top = if (square) (h - size) / 2 else 0
    for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) canvas.drawRect((quiet + x * cell).toFloat(), (top + y * cell).toFloat(), (quiet + (x + 1) * cell).toFloat(), if (square) (top + (y + 1) * cell).toFloat() else h.toFloat(), ink)
    var y = (h - parts.sumOf { it.height }) / 2f
    parts.forEach { p -> canvas.save(); canvas.translate((face.width - p.width).toFloat(), y); p.draw(canvas); canvas.restore(); y += p.height }
    return face
  }

  /** The strip in the language of the P-touch printers: 128 dots across the tape, one line for each column of the picture. */
  fun tape(image: Bitmap, mm: Int, known: Boolean): ByteArray = ByteArrayOutputStream().apply {
    fun send(vararg v: Int) = v.forEach { write(it) }
    val n = image.width; val first = (128 - image.height) / 2
    write(ByteArray(200)); send(0x1B, 0x40); send(0x1B, 0x69, 0x61, 1)
    // The width is stated only when the printer itself reported it, so a wrong guess never stops the print.
    send(0x1B, 0x69, 0x7A, if (known) 0x84 else 0x80, 0, if (known) mm else 0, 0, n and 255, n shr 8 and 255, 0, 0, 0, 0)
    send(0x1B, 0x69, 0x4D, 0x40); send(0x1B, 0x69, 0x41, 1); send(0x1B, 0x69, 0x4B, 0x08); send(0x1B, 0x69, 0x64, 14, 0)
    send(0x4D, 2) // This model cuts by itself only with packed lines.
    val column = IntArray(image.height)
    for (x in 0 until n) {
      image.getPixels(column, 0, 1, x, 0, 1, image.height); val bits = ByteArray(16)
      for (y in column.indices) { val p = column[y]; if ((Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100 < 140) { val at = first + y; bits[at shr 3] = (bits[at shr 3].toInt() or (0x80 shr (at and 7))).toByte() } }
      if (bits.all { it == 0.toByte() }) send(0x5A) else { send(0x47, 17, 0, 15); write(bits) }
    }
    send(0x1A)
  }.toByteArray()

  /** Draws the label the way it is read, then turns it to fit the roll. */
  fun draw(c: Context, o: Row, roll: Roll): Bitmap {
    val turned = roll.width < 500 || roll.height > roll.width
    val w = if (turned) (if (roll.height > 0) roll.height else 780) else roll.width
    val h = if (turned) roll.width else if (roll.height > 0) roll.height else 330
    val face = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val canvas = Canvas(face); canvas.drawColor(Color.WHITE)
    val pad = 14; val side = minOf(h - 2 * pad, w * 2 / 5); val ink = Paint().apply { color = Color.BLACK; isAntiAlias = false }
    val code = QRCodeWriter().encode(link(o.id), BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
    val cell = side / code.width; val size = cell * code.width; val top = (h - size) / 2
    for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) canvas.drawRect((pad + x * cell).toFloat(), (top + y * cell).toFloat(), (pad + (x + 1) * cell).toFloat(), (top + (y + 1) * cell).toFloat(), ink)
    val room = w - size - 3 * pad; val heebo = ResourcesCompat.getFont(c, R.font.heebo)
    fun text(s: String, px: Float, lines: Int, bold: Boolean) = StaticLayout.Builder.obtain(s, 0, s.length, TextPaint().apply { color = Color.BLACK; textSize = px; typeface = if (bold) android.graphics.Typeface.create(heebo, android.graphics.Typeface.BOLD) else heebo; isAntiAlias = true }, room)
      .setAlignment(Layout.Alignment.ALIGN_NORMAL).setTextDirection(TextDirectionHeuristics.RTL).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, .95f).build()
    val scale = h / 330f
    val parts = mutableListOf(text(o.s("customer_name"), 58 * scale, 1, true), text("הזמנה ${ltr(o.number)}", 40 * scale, 1, true))
    val rest = h - 2 * pad - parts.sumOf { it.height } - (14 * scale).toInt()
    val each = 33 * scale; val fit = (rest / (each * 1.42f)).toInt()
    val items = o.rows("items").map { i -> "${maxOf(1, i.i("quantity"))}× ${i.s("productName").ifBlank { i.s("name") }.ifBlank { "מוצר" }}" }
    if (fit > 0 && items.isNotEmpty()) (if (items.size <= fit) items else items.take(maxOf(0, fit - 1)) + "ועוד ${items.size - maxOf(0, fit - 1)}").forEach { parts += text(it, each, 1, false) }
    var y = (h - parts.sumOf { it.height }) / 2f
    parts.forEach { p -> canvas.save(); canvas.translate((size + 2 * pad).toFloat(), y); p.draw(canvas); canvas.restore(); y += p.height }
    return if (turned) Bitmap.createBitmap(face, 0, 0, w, h, Matrix().apply { postRotate(90f) }, false) else face
  }

  /** The picture in the language of Brother's QL label printers (raster mode, 720 dots across). */
  fun raster(image: Bitmap, roll: Roll): ByteArray = ByteArrayOutputStream().apply {
    fun send(vararg v: Int) = v.forEach { write(it) }
    val line = 90; val endless = roll.height == 0
    write(ByteArray(400)); send(0x1B, 0x40); send(0x1B, 0x69, 0x61, 1)
    val n = image.height
    send(0x1B, 0x69, 0x7A, 0xCE, if (endless) 0x0A else 0x0B, roll.mmWidth, roll.mmLength, n and 255, n shr 8 and 255, n shr 16 and 255, n shr 24 and 255, 0, 0)
    send(0x1B, 0x69, 0x4D, 0x40); send(0x1B, 0x69, 0x41, 1); send(0x1B, 0x69, 0x4B, if (roll.red) 0x09 else 0x08)
    val feed = if (endless) 35 else 0; send(0x1B, 0x69, 0x64, feed, 0)
    val row = IntArray(image.width); val start = line * 8 - image.width - roll.margin
    for (y in 0 until n) {
      image.getPixels(row, 0, image.width, 0, y, image.width, 1)
      val bits = ByteArray(line)
      for (x in row.indices) {
        val p = row[x]; val dark = (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100 < 140
        // The head prints from the other side, so each line is mirrored.
        if (dark) { val at = line * 8 - 1 - (start + x); bits[at shr 3] = (bits[at shr 3].toInt() or (0x80 shr (at and 7))).toByte() }
      }
      if (roll.red) { send(0x77, 1, line); write(bits); send(0x77, 2, line); write(ByteArray(line)) } else { send(0x67, 0, line); write(bits) }
    }
    send(0x1A)
  }.toByteArray()
}

/** The label printer on the shop's own Wi-Fi. Its address stays on this phone. Ordinary printers on the network are never offered or used. */
class Printer(private val c: Context) {
  private val p = c.getSharedPreferences("printer", Context.MODE_PRIVATE)
  var name: String get() = p.getString("name", "")!!; set(v) = p.edit().putString("name", v).apply()
  // An ordinary printer that an earlier version let in is forgotten.
  var host: String get() = if (name.isBlank() || isLabel(name)) p.getString("host", "")!! else ""; set(v) = p.edit().putString("host", v).apply()
  var auto: Boolean get() = p.getBoolean("auto", true); set(v) = p.edit().putBoolean("auto", v).apply()
  var roll: Roll get() = ROLLS.find { it.id == p.getString("roll", "") } ?: ROLLS[0]; set(v) = p.edit().putString("roll", v.id).apply()
  /** The width of the tape in a P-touch, or 0 for a printer with DK rolls. A strip drawn for 6 mm also comes out whole on wider tape. */
  var tape: Int get() = p.getInt("tape", if (Regex("QL", RegexOption.IGNORE_CASE).containsMatchIn(name)) 0 else 6); set(v) = p.edit().putInt("tape", v).apply()
  /** Whether the printer itself said what is inside. */
  var told: Boolean get() = p.getBoolean("told", false); set(v) = p.edit().putBoolean("told", v).apply()
  val inside get() = if (tape > 0) "סרט ${tapeName(tape)}" else "גליל ${roll.label}"
  fun picture(o: Row) = if (tape > 0) Label.strip(c, o, tape) else Label.draw(c, o, roll)
  fun choose(title: String, at: String) { name = title; host = at; told = false; p.edit().remove("tape").apply() }

  /** Finds the printer by itself when none was chosen, or when the network gave it a new address. */
  suspend fun print(o: Row) = withContext(Dispatchers.IO) {
    if (host.isBlank() && !find()) throw ApiError(503, LOST)
    try { talk(o) } catch (e: ApiError) { throw e } catch (e: IOException) {
      val before = host
      try { if (!find() || host == before) throw e; talk(o) } catch (x: ApiError) { throw x } catch (x: IOException) { throw ApiError(503, "מדפסת המדבקות לא ענתה. בדקו שהיא דלוקה, ושהיא והטלפון על אותו Wi‑Fi.") }
    }
  }
  /** Asks what is inside, without printing. True when the printer answered. */
  suspend fun look(): Boolean = withContext(Dispatchers.IO) { host.isNotBlank() && ask(host, 1500).firstOrNull()?.let { learn(it.second, false); true } ?: false }

  private fun talk(o: Row) {
    // The network printers answer about themselves here even when the printing line stays silent.
    var known = ask(host, 1200).firstOrNull()?.let { learn(it.second, true); true } ?: false
    Socket().use { s ->
      s.connect(InetSocketAddress(host, 9100), 5000); val out = s.getOutputStream()
      if (!known) {
        out.write(ByteArray(200) + byteArrayOf(0x1B, 0x40, 0x1B, 0x69, 0x53)); out.flush(); s.soTimeout = 1500
        // When the printer stays silent the tape may have been changed since, so the narrow strip is used: it fits any.
        val back = ByteArray(32); var n = 0
        try { while (n < 32) { val r = s.getInputStream().read(back, n, 32 - n); if (r < 0) break; n += r } } catch (_: java.net.SocketTimeoutException) { }
        if (n == 32 && isStatus(back, 0)) { learn(back, true); known = true } else if (told) { told = false; if (tape > 0) tape = 6 }
      }
      out.write(if (tape > 0) Label.tape(Label.strip(c, o, tape), tape, known) else Label.raster(Label.draw(c, o, roll), roll))
      out.flush(); s.shutdownOutput(); s.soTimeout = 4000; runCatching { s.getInputStream().read() }
    }
  }
  /** Reads the printer's 32 bytes about itself: what is wrong and what is loaded. */
  private fun learn(r: ByteArray, strict: Boolean) {
    fun b(i: Int) = r[i].toInt() and 255
    val dk = b(3) == 0x34 || b(11) == 0x0A || b(11) == 0x0B
    if (strict) {
      if (b(8) and 1 != 0 || b(10) == 0) throw ApiError(503, if (dk) "אין גליל במדפסת, או שהוא נגמר." else "אין סרט במדפסת, או שהוא נגמר.")
      if (b(9) and 16 != 0) throw ApiError(503, "המכסה של המדפסת פתוח.")
      if (b(8) and 4 != 0) throw ApiError(503, "החותך של המדפסת תקוע.")
      if (!dk && b(8) and 8 != 0) throw ApiError(503, "הסוללה של המדפסת חלשה.")
      if (!dk && b(9) and 32 != 0) throw ApiError(503, "המדפסת התחממה. חכו כמה דקות.")
    }
    if (b(10) == 0) return
    if (!dk) { if (b(10) in TAPES) { tape = b(10); told = true } else if (strict) throw ApiError(503, "הסרט שבמדפסת (${b(10)} מ״מ) לא מוכר לאפליקציה.") }
    else { val r = ROLLS.find { it.mmWidth == b(10) && it.mmLength == b(17) }; if (r != null) { roll = r; tape = 0; told = true } else if (strict) throw ApiError(503, "הגליל שבמדפסת (${b(10)} מ״מ) לא מוכר לאפליקציה.") }
  }

  /** The first label printer that answers on this network. */
  private suspend fun find(): Boolean {
    val hit = kotlinx.coroutines.CompletableDeferred<Pair<String, String>>()
    val stop = search { name, at -> hit.complete(name to at) }
    val found = try { kotlinx.coroutines.withTimeoutOrNull(6000) { hit.await() } } finally { stop() }
    if (found != null && found.second != host) choose(found.first, found.second)
    return found != null
  }

  /** Finds label printers in two ways at once: by the name they announce, and by a question that only a Brother label printer answers. */
  fun search(found: (name: String, host: String) -> Unit): () -> Unit {
    val named = java.util.concurrent.ConcurrentHashMap<String, String>()
    val stop = announced { name, at -> if (isLabel(name)) { val n = name.substringBefore(" [").trim(); named[at] = n; found(n, at) } }
    val job = Thread { repeat(3) { if (Thread.interrupted()) return@Thread; runCatching { ask("255.255.255.255", 1500).forEach { (at, _) -> if (named[at] == null) found("מדפסת מדבקות Brother", at) } } } }.apply { isDaemon = true; start() }
    return { stop(); job.interrupt() }
  }

  companion object {
    const val LOST = "לא נמצאה מדפסת מדבקות ברשת. בדקו שהיא דלוקה, ושהיא והטלפון על אותו Wi‑Fi."
    /** Label printers only: P-touch and QL. Office printers of the same maker have other names. */
    fun isLabel(name: String) = name.startsWith("מדפסת מדבקות") || Regex("(^|[^A-Za-z])((PT|QL)-?[A-Z]{0,2}\\d|P-?touch)", RegexOption.IGNORE_CASE).containsMatchIn(name)
    private fun isStatus(b: ByteArray, at: Int) = b.size >= at + 32 && b[at] == 0x80.toByte() && b[at + 1] == 0x20.toByte() && b[at + 2] == 0x42.toByte()
    /** Brother's own question for the status of a label printer over the network (SNMP, 1.3.6.1.4.1.2435.3.3.9.1.6.1.0). */
    private val QUESTION = byteArrayOf(0x30, 0x2C, 2, 1, 0, 4, 6) + "public".toByteArray() + byteArrayOf(0xA0.toByte(), 0x1F, 2, 1, 1, 2, 1, 0, 2, 1, 0, 0x30, 0x14, 0x30, 0x12, 6, 0x0E, 0x2B, 6, 1, 4, 1, 0x93.toByte(), 3, 3, 3, 9, 1, 6, 1, 0, 5, 0)
    private fun ask(where: String, wait: Int): List<Pair<String, ByteArray>> = runCatching { DatagramSocket().use { s ->
      val all = where.endsWith(".255"); s.broadcast = all; s.send(DatagramPacket(QUESTION, QUESTION.size, InetAddress.getByName(where), 161))
      val got = mutableListOf<Pair<String, ByteArray>>(); val end = System.currentTimeMillis() + wait
      while (true) {
        val left = end - System.currentTimeMillis(); if (left <= 0) break
        s.soTimeout = left.toInt(); val pack = DatagramPacket(ByteArray(600), 600)
        try { s.receive(pack) } catch (_: IOException) { break }
        val bytes = pack.data.copyOf(pack.length); val at = bytes.indices.firstOrNull { isStatus(bytes, it) } ?: continue
        got += (pack.address.hostAddress ?: continue) to bytes.copyOfRange(at, at + 32); if (!all) break
      }
      got
    } }.getOrDefault(emptyList())
  }

  /** Looks for printers on the same network. Returns what stops the search. */
  @Suppress("DEPRECATION")
  private fun announced(found: (name: String, host: String) -> Unit): () -> Unit {
    val nsd = c.getSystemService(NsdManager::class.java); val waiting = ArrayDeque<NsdServiceInfo>(); var busy = false
    // The system resolves one address at a time.
    fun next() {
      if (busy) return; val s = waiting.removeFirstOrNull() ?: return; busy = true
      runCatching { nsd.resolveService(s, object : NsdManager.ResolveListener {
        override fun onResolveFailed(i: NsdServiceInfo, code: Int) { synchronized(waiting) { busy = false; next() } }
        override fun onServiceResolved(i: NsdServiceInfo) { i.host?.hostAddress?.let { found(i.serviceName, it) }; synchronized(waiting) { busy = false; next() } }
      }) }.onFailure { busy = false }
    }
    val listener = object : NsdManager.DiscoveryListener {
      override fun onDiscoveryStarted(t: String) {}
      override fun onDiscoveryStopped(t: String) {}
      override fun onStartDiscoveryFailed(t: String, code: Int) {}
      override fun onStopDiscoveryFailed(t: String, code: Int) {}
      override fun onServiceLost(s: NsdServiceInfo) {}
      override fun onServiceFound(s: NsdServiceInfo) { synchronized(waiting) { waiting.addLast(s); next() } }
    }
    runCatching { nsd.discoverServices("_pdl-datastream._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
    return { runCatching { nsd.stopServiceDiscovery(listener) } }
  }
}
