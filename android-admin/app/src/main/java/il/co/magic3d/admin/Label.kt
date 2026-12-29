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
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A Brother DK roll. Sizes are in printer dots, 300 to the inch; a height of 0 means the tape is cut to length. */
class Roll(val id: String, val label: String, val width: Int, val height: Int, val margin: Int, val mmWidth: Int, val mmLength: Int, val red: Boolean = false)
val ROLLS = listOf(
  Roll("DK-22205", "62 מ״מ רציף (DK-22205)", 696, 0, 12, 62, 0), Roll("DK-22251", "62 מ״מ שחור ואדום (DK-22251)", 696, 0, 12, 62, 0, true),
  Roll("DK-11209", "62×29 מ״מ (DK-11209)", 696, 271, 12, 62, 29), Roll("DK-11202", "62×100 מ״מ (DK-11202)", 696, 1109, 12, 62, 100),
  Roll("DK-22225", "38 מ״מ רציף (DK-22225)", 413, 0, 12, 38, 0), Roll("DK-11208", "38×90 מ״מ (DK-11208)", 413, 991, 12, 38, 90),
  Roll("DK-22210", "29 מ״מ רציף (DK-22210)", 306, 0, 6, 29, 0), Roll("DK-11201", "29×90 מ״מ (DK-11201)", 306, 991, 6, 29, 90))

object Label {
  private const val LINK = "magic3d://order/"
  /** The code holds only the order's id. It means nothing outside this app. */
  fun link(id: String) = LINK + id
  fun order(text: String?): String? = text?.trim()?.takeIf { it.startsWith(LINK) }?.removePrefix(LINK)?.takeIf { Regex("[0-9a-f-]{36}").matches(it) }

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

/** The label printer on the shop's own Wi-Fi. Its address stays on this phone. */
class Printer(private val c: Context) {
  private val p = c.getSharedPreferences("printer", Context.MODE_PRIVATE)
  var host: String get() = p.getString("host", "")!!; set(v) = p.edit().putString("host", v).apply()
  var name: String get() = p.getString("name", "")!!; set(v) = p.edit().putString("name", v).apply()
  var auto: Boolean get() = p.getBoolean("auto", true); set(v) = p.edit().putBoolean("auto", v).apply()
  var roll: Roll get() = ROLLS.find { it.id == p.getString("roll", "") } ?: ROLLS[0]; set(v) = p.edit().putString("roll", v.id).apply()
  /** The P-touch tape printers speak differently, so those go through the phone's own print window. */
  val direct get() = host.isNotBlank() && !Regex("(^|[ _-])(PT|P-?touch)", RegexOption.IGNORE_CASE).containsMatchIn(name)

  /** Those models print from the phone's print window. */
  val window get() = host.isNotBlank() && !direct

  /** Finds the printer by itself when none was chosen, or when the network gave it a new address. */
  suspend fun print(o: Row) = withContext(Dispatchers.IO) {
    if (host.isBlank() && !find()) throw ApiError(503, "לא נמצאה מדפסת מדבקות ברשת. בדקו שהיא דלוקה, ושהטלפון על אותו Wi‑Fi.")
    if (!direct) throw ApiError(503, "הדגם הזה מדפיס דרך חלון ההדפסה של הטלפון.")
    try { talk(o) } catch (e: ApiError) { throw e } catch (e: IOException) {
      val before = host
      try { if (!find() || host == before) throw e; talk(o) } catch (x: ApiError) { throw x } catch (x: IOException) { throw ApiError(503, "המדפסת לא ענתה. בדקו שהיא דלוקה, ושהטלפון על אותו Wi‑Fi.") }
    }
  }
  private fun talk(o: Row) = Socket().use { s ->
    s.connect(InetSocketAddress(host, 9100), 5000); val out = s.getOutputStream()
    // Asks what is inside. Some models never answer over the network; then the chosen roll is used.
    out.write(ByteArray(200) + byteArrayOf(0x1B, 0x40, 0x1B, 0x69, 0x53)); out.flush(); s.soTimeout = 1500
    val back = ByteArray(32); var n = 0
    try { while (n < 32) { val r = s.getInputStream().read(back, n, 32 - n); if (r < 0) break; n += r } } catch (_: java.net.SocketTimeoutException) { }
    if (n == 32 && back[0] == 0x80.toByte()) {
      fun b(i: Int) = back[i].toInt() and 255
      if (b(8) and 1 != 0 || b(10) == 0) throw ApiError(503, "אין גליל במדפסת, או שהוא נגמר.")
      if (b(9) and 16 != 0) throw ApiError(503, "המכסה של המדפסת פתוח.")
      if (roll.mmWidth != b(10) || roll.mmLength != b(17)) ROLLS.find { it.mmWidth == b(10) && it.mmLength == b(17) }?.let { roll = it } ?: throw ApiError(503, "הגליל שבמדפסת (${b(10)} מ״מ) לא מוכר לאפליקציה.")
    }
    out.write(Label.raster(Label.draw(c, o, roll), roll)); out.flush(); s.shutdownOutput(); s.soTimeout = 4000; runCatching { s.getInputStream().read() }
    Unit
  }
  /** The first Brother printer that answers on this network. */
  private suspend fun find(): Boolean {
    val hit = kotlinx.coroutines.CompletableDeferred<Pair<String, String>>()
    val stop = search { name, at -> if (Regex("brother|(^|[ _-])QL", RegexOption.IGNORE_CASE).containsMatchIn(name)) hit.complete(name to at) }
    val found = try { kotlinx.coroutines.withTimeoutOrNull(5000) { hit.await() } } finally { stop() }
    if (found != null) { name = found.first; host = found.second }
    return found != null
  }

  /** Looks for printers on the same network. Returns what stops the search. */
  @Suppress("DEPRECATION")
  fun search(found: (name: String, host: String) -> Unit): () -> Unit {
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
