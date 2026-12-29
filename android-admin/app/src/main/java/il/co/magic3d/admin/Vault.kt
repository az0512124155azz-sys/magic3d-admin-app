package il.co.magic3d.admin

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.hardware.fingerprint.FingerprintManager
import android.os.CancellationSignal
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Keeps the sign-in token encrypted. Only the phone's secure hardware can decrypt
 * it, and only right after a fingerprint, so the lock is not just a screen.
 * A newly added fingerprint cancels the key and asks for the password again.
 */
class Vault(private val context: Context) {
  private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
  private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
  private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

  val hasToken get() = prefs.contains("token") && store.containsAlias(ALIAS)
  fun clear() { prefs.edit().clear().apply(); runCatching { store.deleteEntry(ALIAS) } }

  /** 0 = ready, otherwise the reason from BiometricManager. */
  fun status(): Int = BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)

  private fun createKey() {
    val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
      .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
      .setKeySize(2048)
      .setUserAuthenticationRequired(true)
      .setInvalidatedByBiometricEnrollment(true)
    if (Build.VERSION.SDK_INT >= 30) spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").run { initialize(spec.build()); generateKeyPair() }
  }

  @Synchronized fun save(token: String) {
    if (!store.containsAlias(ALIAS)) createKey()
    val public = store.getCertificate(ALIAS).publicKey
    // Encrypting needs no fingerprint, so the public half is used outside the keystore.
    val free = KeyFactory.getInstance(public.algorithm).generatePublic(X509EncodedKeySpec(public.encoded))
    val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, free, oaep) }
    prefs.edit().putString("token", Base64.encodeToString(cipher.doFinal(token.toByteArray()), Base64.NO_WRAP)).commit()
  }

  sealed interface Result { class Token(val value: String) : Result; data object Cancelled : Result; class Quiet(val code: Int) : Result; data object SignInAgain : Result; data object Unsupported : Result; class Failed(val message: String) : Result }

  /** Ready to open the token once a finger approves it. Null when the key is gone, and the password is needed again. */
  private fun cipher(): Cipher? = try { Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, store.getKey(ALIAS, null) as PrivateKey, oaep) } } catch (e: Exception) { clear(); null }
  private fun open(cipher: Cipher?, sealed: String): Result {
    val value = runCatching { String(cipher!!.doFinal(Base64.decode(sealed, Base64.NO_WRAP))) }.getOrNull()
    return if (value != null) Result.Token(value) else { clear(); Result.SignInAgain }
  }

  /** Waits for a finger with no window of the phone's own, so the app draws the screen. The key and the check are the same as in [unlock]. */
  @Suppress("DEPRECATION")
  suspend fun listen(missed: () -> Unit): Result {
    val sealed = prefs.getString("token", null) ?: return Result.SignInAgain
    val reader = context.getSystemService(FingerprintManager::class.java)?.takeIf { runCatching { it.isHardwareDetected && it.hasEnrolledFingerprints() }.getOrDefault(false) } ?: return Result.Unsupported
    val cipher = cipher() ?: return Result.SignInAgain
    return suspendCancellableCoroutine { done ->
      val stop = CancellationSignal(); done.invokeOnCancellation { stop.cancel() }
      try {
        reader.authenticate(FingerprintManager.CryptoObject(cipher), stop, 0, object : FingerprintManager.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult) { if (done.isActive) done.resume(open(result.cryptoObject?.cipher, sealed)) }
          override fun onAuthenticationFailed() = missed()
          override fun onAuthenticationError(code: Int, text: CharSequence?) {
            if (done.isActive) done.resume(when (code) {
              FingerprintManager.FINGERPRINT_ERROR_LOCKOUT, FingerprintManager.FINGERPRINT_ERROR_LOCKOUT_PERMANENT -> Result.Failed(text?.toString().orEmpty().ifBlank { "יותר מדי ניסיונות. נסו שוב בעוד חצי דקה." })
              FingerprintManager.FINGERPRINT_ERROR_HW_UNAVAILABLE, FingerprintManager.FINGERPRINT_ERROR_HW_NOT_PRESENT -> Result.Unsupported
              else -> Result.Quiet(code)
            })
          }
        }, null)
      } catch (e: RuntimeException) { if (done.isActive) done.resume(Result.Unsupported) }
    }
  }

  /** The phone's own fingerprint window, for phones where [listen] does not work. */
  suspend fun unlock(activity: FragmentActivity): Result {
    val sealed = prefs.getString("token", null) ?: return Result.SignInAgain
    val cipher = cipher() ?: return Result.SignInAgain
    return suspendCancellableCoroutine { done ->
      val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          if (done.isActive) done.resume(open(result.cryptoObject?.cipher, sealed))
        }
        override fun onAuthenticationError(code: Int, text: CharSequence) {
          val quiet = code in listOf(BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED)
          if (done.isActive) done.resume(if (quiet) Result.Cancelled else Result.Failed(text.toString()))
        }
      })
      prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Magic3d Admin").setSubtitle("כניסה בטביעת אצבע")
        .setAllowedAuthenticators(BIOMETRIC_STRONG).setNegativeButtonText("ביטול").build(), BiometricPrompt.CryptoObject(cipher))
      done.invokeOnCancellation { prompt.cancelAuthentication() }
    }
  }

  private companion object { const val ALIAS = "admin_token"; const val MODE = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding" }
}
