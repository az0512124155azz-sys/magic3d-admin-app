package il.co.magic3d.admin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import androidx.core.app.NotificationCompat
import com.google.android.gms.cloudmessaging.Rpc
import org.unifiedpush.android.embedded_fcm_distributor.EmbeddedDistributorReceiver
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

object Push {
  /** Goes up with each message, so an open app reloads at once. */
  val received = MutableStateFlow(0)
  val changed = MutableStateFlow(0)

  private fun prefs(c: Context) = c.getSharedPreferences("push", Context.MODE_PRIVATE)
  fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 ||
    ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
  fun endpoint(c: Context): JSONObject? = prefs(c).getString("endpoint", null)?.let(::JSONObject)
  fun failure(c: Context): String? = prefs(c).getString("failure", null)
  fun saved(c: Context, e: JSONObject?, failure: String?) {
    prefs(c).edit().putString("endpoint", e?.toString()).putString("failure", failure).apply()
    changed.value++
  }

  fun register(c: Context, vapid: String) {
    UnifiedPush.saveDistributor(c, c.packageName)
    UnifiedPush.register(c, vapid = vapid)
  }
  /** False when alerts for the app, or the shop channel, were switched off in the phone settings. */
  fun shown(c: Context): Boolean = allowed(c) && NotificationManagerCompat.from(c).areNotificationsEnabled() &&
    c.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
  /** Still waiting to be read; a dismissed alert must not come back. */
  fun visible(c: Context, id: String) = c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == id.hashCode() }
  fun unregister(c: Context) { runCatching { UnifiedPush.unregister(c) }; saved(c, null, null) }

  fun show(c: Context, title: String, body: String, tab: String, id: String, picture: android.graphics.Bitmap? = null) {
    val manager = c.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "הזמנות ותגובות", NotificationManager.IMPORTANCE_HIGH))
    val open = Intent(c, MainActivity::class.java).putExtra("tab", tab).setAction(id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification).setColor(0xFF0066D6.toInt())
      .setContentTitle(title).setContentText(body.lineSequence().take(2).joinToString("  ")).setStyle(NotificationCompat.BigTextStyle().bigText(body)).setAutoCancel(true).setLargeIcon(picture).setOnlyAlertOnce(true)
      .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
      .setContentIntent(PendingIntent.getActivity(c, id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
    if (allowed(c)) try { NotificationManagerCompat.from(c).notify(id.hashCode(), n) } catch (_: SecurityException) { }
  }
  /** The product's photo, small. The alert is already on the screen, so a slow network costs nothing. */
  fun picture(url: String): android.graphics.Bitmap? = runCatching {
    val link = java.net.URL(url).openConnection().apply { connectTimeout = 6000; readTimeout = 8000 }
    val b = link.getInputStream().use { it.readBytes() }
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
    o.inSampleSize = maxOf(1, minOf(o.outWidth, o.outHeight) / 256); o.inJustDecodeBounds = false
    val full = android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o); val side = minOf(full.width, full.height)
    android.graphics.Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
  }.getOrNull()
  private const val CHANNEL = "shop"
}

/** Asks Google for this phone's push address and reports exactly what went wrong when there is none. */
class PushRegistrar : EmbeddedDistributorReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val token = intent.getStringExtra("token") ?: return
    val vapid = intent.getStringExtra("vapid")
    if (intent.action != "org.unifiedpush.android.distributor.REGISTER" || vapid == null) return super.onReceive(context, intent)
    val c = context.applicationContext
    val ask = Bundle().apply {
      putString("scope", "GCM"); putString("sender", vapid); putString("subscription", vapid); putString("X-subscription", vapid)
      putString("subtype", "wp:$token"); putString("X-subtype", "wp:$token")
    }
    Rpc(c).send(ask).addOnCompleteListener { task ->
      val id = if (task.isSuccessful) task.result?.getString("registration_id") else null
      if (id != null) c.sendBroadcast(Intent("org.unifiedpush.android.connector.NEW_ENDPOINT").setPackage(c.packageName).putExtra("token", token).putExtra("endpoint", "https://fcm.googleapis.com/fcm/send/$id"))
      else Push.saved(c, null, (if (task.isSuccessful) task.result?.getString("error") else task.exception?.message) ?: "NO_ANSWER")
    }
  }
}

class AdminPushService : PushService() {
  override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
    val keys = endpoint.pubKeySet ?: return Push.saved(this, null, "missing keys")
    Push.saved(this, json("endpoint" to endpoint.url, "p256dh" to keys.pubKey, "auth" to keys.auth), null)
  }
  override fun onMessage(message: PushMessage, instance: String) {
    if (!message.decrypted) return
    val o = runCatching { JSONObject(String(message.content)) }.getOrNull() ?: return
    val ref = o.optString("ref")
    val tab = when { o.optString("kind") in listOf("order", "quote", "pickup") && ref.length == 36 -> "order:$ref"; "reviews" in o.optString("url") -> "reviews"; "confirmations" in o.optString("url") -> "orders"; else -> "home" }
    val title = o.optString("title", "Magic 3D"); val body = o.optString("body"); val id = o.optString("id", "magic3d"); val image = o.optString("image")
    Push.show(this, title, body, tab, id)
    if (image.startsWith("https://")) { val c = applicationContext; kotlin.concurrent.thread { Push.picture(image)?.let { if (Push.visible(c, id)) Push.show(c, title, body, tab, id, it) } } }
    Push.received.value++
  }
  override fun onRegistrationFailed(reason: FailedReason, instance: String) = Push.saved(this, null, reason.toString())
  override fun onUnregistered(instance: String) = Push.saved(this, null, null)
}
