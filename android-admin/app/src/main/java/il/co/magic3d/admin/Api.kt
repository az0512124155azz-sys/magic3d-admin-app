package il.co.magic3d.admin

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** One database row. Missing and null values read as empty. */
class Row(val j: JSONObject) {
  val id get() = s("id")
  fun s(k: String): String = if (j.isNull(k)) "" else j.optString(k)
  fun n(k: String): Double = j.optDouble(k, 0.0).let { if (it.isNaN()) 0.0 else it }
  fun i(k: String): Int = n(k).toInt()
  fun b(k: String): Boolean = j.optBoolean(k, false)
  fun list(k: String): List<String> = j.optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
  fun rows(k: String): List<Row> = j.optJSONArray(k)?.let { rowsOf(it) } ?: emptyList()
}

fun rowsOf(a: JSONArray): List<Row> = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::Row) }
fun json(vararg p: Pair<String, Any?>) = JSONObject().apply {
  p.forEach { (k, v) -> put(k, when (v) { null -> JSONObject.NULL; is List<*> -> JSONArray(v); else -> v }) }
}
fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

class ApiError(val code: Int, message: String) : IOException(message)
class SignedOut : IOException("signed out")

class Api(private val base: String, private val key: String) {
  private val http = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
  private val lock = Mutex()
  @Volatile private var access: String? = null
  @Volatile private var refresh: String? = null
  var userId: String = ""; private set
  /** The server replaces the long-lived token on each use, so it must be stored again. */
  var onToken: (String) -> Unit = {}

  @Volatile var note = ""
  val signedIn get() = access != null
  fun forget() { access = null; refresh = null; userId = "" }

  private suspend fun raw(method: String, path: String, body: RequestBody?, token: String?, prefer: String?): String =
    withContext(Dispatchers.IO) {
      val r = Request.Builder().url(base + path).header("apikey", key).header("Accept", "application/json")
        .header("User-Agent", "Magic3dAdmin/${BuildConfig.VERSION_NAME} (Android ${android.os.Build.VERSION.SDK_INT}${if (note.isEmpty()) "" else "; push=$note"})")
      if (token != null) r.header("Authorization", "Bearer $token")
      if (prefer != null) r.header("Prefer", prefer)
      if (path.startsWith("/storage/v1/object/order-files/")) r.header("x-upsert", "true")
      http.newCall(r.method(method, body ?: if (method == "POST" || method == "PATCH") ByteArray(0).toRequestBody() else null).build()).execute().use {
        val text = it.body?.string().orEmpty()
        if (!it.isSuccessful) {
          val msg = runCatching { JSONObject(text) }.getOrNull()
          throw ApiError(it.code, msg?.let { m -> listOf("message", "error_description", "msg", "error").firstNotNullOfOrNull { k -> m.optString(k).ifBlank { null } } } ?: "HTTP ${it.code}")
        }
        text
      }
    }

  private fun JSONObject.body() = toString().toRequestBody("application/json; charset=utf-8".toMediaType())

  private fun accept(text: String) {
    val o = JSONObject(text)
    access = o.getString("access_token")
    refresh = o.getString("refresh_token")
    userId = o.getJSONObject("user").getString("id")
    onToken(refresh!!)
  }

  suspend fun signIn(email: String, password: String) {
    accept(raw("POST", "/auth/v1/token?grant_type=password", json("email" to email, "password" to password).body(), null, null))
    if (get("user_roles?select=role&role=eq.admin&user_id=eq.$userId").isEmpty()) {
      forget()
      throw ApiError(403, "אין לחשבון הזה הרשאת ניהול")
    }
  }

  suspend fun resume(token: String) = lock.withLock {
    refresh = token
    renew()
  }

  private suspend fun renew() {
    val t = refresh ?: throw SignedOut()
    try {
      accept(raw("POST", "/auth/v1/token?grant_type=refresh_token", json("refresh_token" to t).body(), null, null))
    } catch (e: ApiError) {
      if (e.code in 400..403) { forget(); throw SignedOut() }
      throw e
    }
  }

  private suspend fun call(method: String, path: String, body: RequestBody? = null, prefer: String? = null): String {
    val used = access ?: throw SignedOut()
    return try {
      raw(method, path, body, used, prefer)
    } catch (e: ApiError) {
      if (e.code != 401) throw e
      lock.withLock { if (access == used) renew() }
      raw(method, path, body, access, prefer)
    }
  }

  suspend fun get(query: String): List<Row> = rowsOf(JSONArray(call("GET", "/rest/v1/$query")))
  suspend fun all(query: String): List<Row> {
    val out = mutableListOf<Row>()
    while (true) {
      val page = get("$query&limit=500&offset=${out.size}")
      out += page
      if (page.size < 500) return out
    }
  }
  suspend fun insert(table: String, row: JSONObject) { call("POST", "/rest/v1/$table", row.body(), "return=minimal") }
  suspend fun upsert(table: String, row: JSONObject) { call("POST", "/rest/v1/$table", row.body(), "resolution=merge-duplicates,return=minimal") }
  suspend fun update(table: String, filter: String, row: JSONObject) {
    // An empty answer means nothing was changed, which must not look like success.
    if (JSONArray(call("PATCH", "/rest/v1/$table?$filter&select=id", row.body(), "return=representation")).length() == 0) throw ApiError(404, "השינוי לא נשמר")
  }
  suspend fun delete(table: String, filter: String) { call("DELETE", "/rest/v1/$table?$filter", null, "return=minimal") }
  suspend fun rpc(name: String, args: JSONObject) { call("POST", "/rest/v1/rpc/$name", args.body()) }
  suspend fun function(name: String, args: JSONObject): JSONObject {
    val o = JSONObject(call("POST", "/functions/v1/$name", args.body()).ifBlank { "{}" })
    o.optString("error").takeIf { it.isNotBlank() && !o.isNull("error") }?.let { throw ApiError(500, it) }
    return o
  }
  /** Fetches a file from an address the server signed. No sign-in goes with it. */
  suspend fun bytes(url: String): ByteArray = withContext(Dispatchers.IO) {
    http.newCall(Request.Builder().url(url).build()).execute().use { if (!it.isSuccessful) throw ApiError(it.code, "הקובץ לא זמין"); it.body!!.bytes() }
  }
  /** The photo of a finished order, in the private store. Returns its path there. */
  suspend fun uploadReady(orderId: String, bytes: ByteArray): String { val path = "ready/$orderId.jpg"; call("POST", "/storage/v1/object/order-files/$path", bytes.toRequestBody("image/jpeg".toMediaType())); return path }
  /** A receipt made elsewhere, kept next to the ones the shop makes. */
  suspend fun uploadReceipt(orderId: String, bytes: ByteArray) { call("POST", "/storage/v1/object/order-files/receipts/$orderId.pdf", bytes.toRequestBody("application/pdf".toMediaType())) }
  suspend fun readyUrl(path: String): String = base + "/storage/v1" + JSONObject(call("POST", "/storage/v1/object/sign/order-files/$path", json("expiresIn" to 3600).body())).getString("signedURL")
  suspend fun uploadImage(bytes: ByteArray, type: String): String {
    val ext = when (type) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
    val path = "product-images/${java.util.UUID.randomUUID()}.$ext"
    call("POST", "/storage/v1/object/$path", bytes.toRequestBody(type.toMediaType()))
    return "$base/storage/v1/object/public/$path"
  }
}
