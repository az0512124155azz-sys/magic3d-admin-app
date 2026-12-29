package il.co.magic3d.admin

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.border
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
  private val store: Store by viewModels()
  private var hiddenAt = 0L
  private var asking = false

  override fun onCreate(savedInstanceState: Bundle?) {
    val clear = android.graphics.Color.TRANSPARENT
    enableEdgeToEdge(SystemBarStyle.auto(clear, clear), SystemBarStyle.auto(clear, clear))
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
    if (BuildConfig.CHECK && savedInstanceState == null) intent.getStringExtra("base")?.let { store.demo(it, intent.getBooleanExtra("unlocked", false)) }
    if (savedInstanceState == null) route(intent)
    setContent { AppTheme { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, LocalBars provides WindowInsets.systemBars.asPaddingValues()) { Stage { App(store, ::askFinger) } } } }
    lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(15_000); store.poll() } } }
    lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { Push.received.collect { if (it > 0) store.poll() } } }
    lifecycleScope.launch { Push.changed.collect { if (store.gate == Gate.Open) store.syncPush() } }
  }

  override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); route(intent) }
  private fun route(i: Intent) { i.getStringExtra("tab")?.let { store.go(it) }; i.data?.toString()?.takeIf { Label.order(it) != null }?.let(store::scanned) }

  override fun onStop() { super.onStop(); if (!isChangingConfigurations) hiddenAt = SystemClock.elapsedRealtime() }
  override fun onStart() {
    super.onStart()
    if (hiddenAt == 0L) return
    // A quick trip to WhatsApp does not ask again; a longer absence does.
    if (SystemClock.elapsedRealtime() - hiddenAt >= 5 * 60_000) store.lock() else lifecycleScope.launch { store.poll() }
    hiddenAt = 0
  }

  private fun askFinger() {
    if (asking) return
    asking = true
    lifecycleScope.launch { try { store.unlocked(store.vault.unlock(this@MainActivity)) } finally { asking = false } }
  }
}

@Composable
fun App(store: Store, askFinger: () -> Unit) {
  val snack = remember { SnackbarHostState() }
  // Shown from the app's own scope: clearing the message restarts this effect, which must not take the notice away with it.
  val scope = rememberCoroutineScope()
  LaunchedEffect(store.message) { store.message?.let { text -> store.message = null; snack.currentSnackbarData?.dismiss(); scope.launch { snack.showSnackbar(text, duration = if (text.length > 45) SnackbarDuration.Long else SnackbarDuration.Short) } } }
  Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    AnimatedContent(store.gate, transitionSpec = { (fadeIn(tween(350)) + scaleIn(tween(350), .96f)) togetherWith fadeOut(tween(200)) }, label = "gate") { gate ->
      when (gate) {
        Gate.SignIn -> Box(Modifier.fillMaxSize()) { SignIn(store); Notice(snack, store.bad, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) }
        Gate.Locked -> Locked(store, askFinger)
        Gate.Open -> Shell(store, snack)
      }
    }
  }
}

/** Says out loud what happened, in a small glass capsule. */
@Composable
private fun Notice(snack: SnackbarHostState, bad: Boolean, modifier: Modifier = Modifier) = SnackbarHost(snack, modifier) { data ->
  val haptic = LocalHapticFeedback.current
  LaunchedEffect(data) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
  Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
    Glass(radius = 28.dp) {
      Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (bad) Icons.Rounded.Error else Icons.Rounded.CheckCircle, null, tint = if (bad) MaterialTheme.colorScheme.error else Good); Spacer(Modifier.width(10.dp))
        Text(data.visuals.message, style = MaterialTheme.typography.titleSmall)
      }
    }
  }
}

/** A tick that draws itself when an order is approved. */
@Composable
private fun Party(count: Int) {
  val t = remember { Animatable(0f) }
  LaunchedEffect(count) { if (count > 0) { t.snapTo(0f); t.animateTo(1f, spring(.62f, 260f)); delay(650); t.animateTo(0f, tween(220)) } }
  if (t.value <= .01f) return
  Box(Modifier.fillMaxSize(), Alignment.Center) {
    Glass(Modifier.size(150.dp).graphicsLayer { scaleX = .6f + .4f * t.value; scaleY = .6f + .4f * t.value; alpha = t.value.coerceIn(0f, 1f) }, 40.dp) { Icon(Icons.Rounded.CheckCircle, null, Modifier.size(84.dp), Good) }
  }
}

@Composable
private fun Entry(content: @Composable BoxScope.() -> Unit) {
  val b = rememberBackdrop()
  Box(Modifier.fillMaxSize()) {
    Wallpaper(Modifier.backdrop(b))
    CompositionLocalProvider(LocalBackdrop provides b) { content() }
  }
}

@Composable private fun Logo(size: Int) = Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(size.dp).graphicsLayer { scaleX = 1.7f; scaleY = 1.7f })

@Composable
private fun SignIn(store: Store) = Entry {
  var email by remember { mutableStateOf("") }
  var password by remember { mutableStateOf("") }
  val context = LocalContext.current
  var lockState by remember { mutableIntStateOf(store.vault.status()) }
  // Looks again on the way back from the phone settings.
  LifecycleResumeEffect(Unit) { lockState = store.vault.status(); onPauseOrDispose { } }
  Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Logo(110)
    Text("Magic3d Admin", style = MaterialTheme.typography.headlineLarge)
    Column(Modifier.widthIn(max = 480.dp).padding(top = 18.dp), Arrangement.spacedBy(12.dp)) {
      if (lockState != BiometricManager.BIOMETRIC_SUCCESS) {
        Text(if (lockState == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) "האפליקציה נפתחת רק בטביעת אצבע. הוסיפו קודם טביעת אצבע בהגדרות הטלפון." else "בטלפון הזה אין חיישן טביעת אצבע זמין, ולכן אי אפשר להשתמש בו באפליקציה.", textAlign = TextAlign.Center)
        Main("פתיחת הגדרות הטלפון", icon = Icons.Rounded.Fingerprint) { context.startActivity(Intent(if (Build.VERSION.SDK_INT >= 30) Settings.ACTION_BIOMETRIC_ENROLL else Settings.ACTION_SECURITY_SETTINGS)) }
      } else {
        Text(store.lockError ?: "מתחברים כאן פעם אחת בלבד. מהפעם הבאה נכנסים רק בטביעת אצבע.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val look = plain(MaterialTheme.colorScheme.surface.copy(alpha = .86f))
        TextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("אימייל") }, singleLine = true, shape = RoundedCornerShape(20.dp), colors = look, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        TextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("סיסמה") }, singleLine = true, shape = RoundedCornerShape(20.dp), colors = look, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Main(if (store.busy) "מתחבר..." else "התחברות", !store.busy && email.contains("@") && password.isNotEmpty()) { store.signIn(email, password) }
      }
    }
  }
}

/** Where the fingerprint reader sits, as a part of the screen. Phones do not all tell, so the owner can move the circle once. */
private class Spot(c: android.content.Context) {
  private val p = c.getSharedPreferences("look", android.content.Context.MODE_PRIVATE)
  private val told: Pair<Float, Float>? = runCatching {
    val r = android.content.res.Resources.getSystem(); val a = r.getIntArray(r.getIdentifier("config_udfps_sensor_props", "array", "android"))
    val m = android.util.DisplayMetrics().also { @Suppress("DEPRECATION") (c.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it) }
    (a[0].toFloat() / m.widthPixels to a[1].toFloat() / m.heightPixels).takeIf { it.first in .3f.. .7f && it.second in .4f.. .97f }
  }.getOrNull()
  val saved get() = p.contains("y")
  val x get() = p.getFloat("x", told?.first ?: .5f)
  val y get() = p.getFloat("y", told?.second ?: .8f)
  /** Phones with a reader under the glass light up their own picture of a finger there. */
  val drawn get() = p.getBoolean("drawn", !Build.MANUFACTURER.equals("samsung", true) && told == null)
  fun save(x: Float, y: Float, drawn: Boolean) = p.edit().putFloat("x", x).putFloat("y", y).putBoolean("drawn", drawn).apply()
}

@Composable
private fun Locked(store: Store, askFinger: () -> Unit) = Entry {
  val context = LocalContext.current; val haptic = LocalHapticFeedback.current; val scope = rememberCoroutineScope()
  val spot = remember { Spot(context) }
  var x by remember { mutableFloatStateOf(spot.x) }; var y by remember { mutableFloatStateOf(spot.y) }; var drawn by remember { mutableStateOf(spot.drawn) }
  var moving by remember { mutableStateOf(false) }; var saved by remember { mutableStateOf(spot.saved) }; var again by remember { mutableIntStateOf(0) }
  /** Why this phone does not listen without a window of its own. Its window opens only when asked for. */
  var trouble by remember { mutableStateOf("") }
  var missed by remember { mutableIntStateOf(0) }; val shake = remember { Animatable(0f) }; var wrong by remember { mutableStateOf(false) }
  LaunchedEffect(missed) { if (missed > 0) { wrong = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); listOf(14f, -12f, 8f, -5f, 0f).forEach { shake.animateTo(it, tween(55)) }; delay(1600); wrong = false } }
  // Listens for a finger the whole time this screen is in front.
  LifecycleResumeEffect(moving, again) {
    val job = if (moving) null else scope.launch {
      delay(250); var quick = 0
      while (store.gate == Gate.Locked) {
        if (store.busy) { delay(150); continue }
        val began = SystemClock.elapsedRealtime()
        when (val r = store.vault.listen { missed++ }) {
          is Vault.Result.Quiet -> { quick = if (SystemClock.elapsedRealtime() - began < 1500) quick + 1 else 0; if (quick >= 4) { trouble = "קוד ${r.code}"; break }; delay(500) }
          is Vault.Result.Unsupported -> { trouble = "קוד 0"; break }
          is Vault.Result.Failed -> { store.unlocked(r); delay(31_000); store.lockError = null }
          else -> { store.unlocked(r); delay(300) }
        }
      }
    }
    onPauseOrDispose { job?.cancel() }
  }
  // Under everything else, so a drag can start anywhere and the buttons still work.
  if (moving) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectDragGestures { change, by -> change.consume(); x = (x + by.x / size.width).coerceIn(.12f, .88f); y = (y + by.y / size.height).coerceIn(.45f, .95f) } })
  Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Spacer(Modifier.weight(.22f)); Logo(120)
    Text("Magic3d Admin", Modifier.padding(top = 18.dp), style = MaterialTheme.typography.headlineLarge)
    if (moving) Column(Modifier.widthIn(max = 420.dp).padding(top = 24.dp), Arrangement.spacedBy(12.dp)) {
      Text("מזיזים את האצבע על המסך, והעיגול זז איתה. שימו אותו בדיוק על החיישן.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
      Panel { Toggle("ציור של אצבע בתוך העיגול", drawn) { drawn = it } }
      Main("שמירה", icon = Icons.Rounded.Check) { spot.save(x, y, drawn); saved = true; moving = false }
    }
    Spacer(Modifier.weight(.78f))
  }
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val big = 156.dp
    val beat by rememberInfiniteTransition(label = "beat").animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearOutSlowInEasing)), label = "ring")
    val tone by androidx.compose.animation.animateColorAsState(if (wrong || store.lockError != null) MaterialTheme.colorScheme.error else Accent, label = "tone")
    val top = maxHeight * y - big / 2
    if (!moving) Text(store.lockError ?: if (store.busy) "נכנס..." else if (trouble.isNotEmpty()) "הטלפון לא נותן לסרוק כאן ($trouble). לחיצה על העיגול פותחת את החלון של הטלפון" else if (wrong) "האצבע לא זוהתה. נסו שוב" else "נוגעים כאן ונכנסים", Modifier.align(AbsoluteAlignment.TopLeft).fillMaxWidth().absoluteOffset(y = top - 46.dp).padding(horizontal = 28.dp), color = if (store.lockError != null || wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2)
    Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset(maxWidth * x - big / 2 + shake.value.dp, top).size(big).then(if (moving) Modifier else Modifier.press(!store.busy, .97f) { if (trouble.isNotEmpty()) askFinger() else again++ }), Alignment.Center) {
      androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val c = center; val r = 40.dp.toPx(); val line = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx())
        drawCircle(Brush.radialGradient(listOf(tone.copy(alpha = .26f), Color.Transparent), c, size.minDimension / 2))
        if (!store.busy) drawCircle(tone.copy(alpha = .5f * (1 - beat)), r + (size.minDimension / 2 - r) * beat, c, style = line)
        drawCircle(tone.copy(alpha = .30f), r + 12.dp.toPx(), c, style = line)
      }
      Glass(Modifier.size(80.dp), elevation = 0.dp) { if (drawn) Icon(Icons.Rounded.Fingerprint, null, Modifier.size(46.dp), tone) }
      if (store.busy) CircularProgressIndicator(Modifier.size(92.dp), color = tone, strokeWidth = 3.dp) else Box(Modifier.size(84.dp).border(2.5.dp, tone, CircleShape))
    }
  }
  if (!moving) TextButton({ moving = true }, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp)) { Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (saved) "הזזת העיגול" else "העיגול לא על החיישן? מזיזים כאן") }
}

private val TITLES = mapOf("home" to "Magic 3D", "orders" to "הזמנות", "reviews" to "תגובות", "products" to "מוצרים", "more" to "עוד",
  "customers" to "לקוחות", "finance" to "כספים", "colors" to "צבעים", "materials" to "חומרים", "sale" to "מבצע", "bin" to "סל ההזמנות",
  "promote" to "מה כדאי לקדם", "pickup" to "שעות איסוף", "busy" to "אני עמוס", "printer" to "מדפסת מדבקות", "neworder" to "הזמנה חדשה",
  "suggestion" to "הצעת היום", "calculator" to "מחשבון הדפסה", "settings" to "הגדרות")

private val TABS = listOf(Triple("home", "היום", Icons.Rounded.Home), Triple("orders", "הזמנות", Icons.Rounded.ShoppingBag), Triple("products", "מוצרים", Icons.Rounded.ViewInAr), Triple("reviews", "תגובות", Icons.Rounded.Star), Triple("more", "עוד", Icons.Rounded.MoreHoriz))

/** The floating glass bar. Its drop follows a finger that slides along it, and stretches as it moves. */
@Composable
private fun TabBar(store: Store, modifier: Modifier) {
  val chosen = TABS.indexOfFirst { it.first == store.screen }.coerceAtLeast(0)
  val haptic = LocalHapticFeedback.current; val density = LocalDensity.current
  val todo = store.orders.count { it.canApprove || it.needsQuote }
  Glass(modifier.widthIn(max = 520.dp).fillMaxWidth().height(66.dp), align = Alignment.CenterStart) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
      val part = with(density) { maxWidth.toPx() } / TABS.size
      var finger by remember { mutableStateOf<Float?>(null) }
      val goal = finger ?: (chosen * part)
      val a by animateFloatAsState(goal, spring(.72f, 520f), label = "a"); val b by animateFloatAsState(goal, spring(.72f, 210f), label = "b")
      val near = ((finger ?: (chosen * part)) / part + .5f).toInt().coerceIn(0, TABS.lastIndex)
      LaunchedEffect(near) { if (finger != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
      val lifted by animateFloatAsState(if (finger != null) 1f else 0f, label = "lift")
      Box(Modifier.offset { IntOffset(minOf(a, b).toInt(), 0) }.width(with(density) { (part + kotlin.math.abs(a - b)).toDp() }).fillMaxHeight().graphicsLayer { scaleY = 1f + .08f * lifted; scaleX = 1f + .05f * lifted }
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .09f), CircleShape))
      Row(Modifier.fillMaxSize().pointerInput(part) {
        detectHorizontalDragGestures(onDragStart = { finger = (size.width - it.x - part / 2).coerceIn(0f, part * TABS.lastIndex) },
          onDragEnd = { finger?.let { f -> store.go(TABS[(f / part + .5f).toInt().coerceIn(0, TABS.lastIndex)].first) }; finger = null }, onDragCancel = { finger = null }) { change, dx -> change.consume(); finger = ((finger ?: 0f) - dx).coerceIn(0f, part * TABS.lastIndex) }
      }) {
        TABS.forEachIndexed { i, (id, label, icon) ->
          val on = near == i; val color by animateColorAsState(if (on) Accent else MaterialTheme.colorScheme.onSurface, label = "tab")
          Column(Modifier.weight(1f).fillMaxHeight().press(amount = .9f) { store.go(id) }.semantics(true) { selected = on }, Arrangement.Center, Alignment.CenterHorizontally) {
            BadgedBox({ if (id == "orders" && todo > 0) Badge(containerColor = Color(0xFFCC2430), contentColor = Color.White) { Text("$todo") } }) { Icon(icon, null, Modifier.size(26.dp), color) }
            Text(label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Shell(store: Store, snack: SnackbarHostState) {
  val screen = store.screen
  val root = TABS.any { it.first == screen }
  val saved = rememberSaveableStateHolder(); val chrome = remember { Chrome() }; val back = rememberBackdrop()
  BackHandler(store.stack.size > 1) { store.back() }
  val context = LocalContext.current
  val toSettings = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
  val askPush = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
    if (ok) store.enablePush() else { store.pushError = "ההתראות חסומות בטלפון. פתחו את ההגדרות ואשרו אותן."; store.bad = true; store.message = "בלי אישור לא יגיעו התראות" }
  }
  val enablePush: () -> Unit = {
    when {
      !Push.allowed(context) && Build.VERSION.SDK_INT >= 33 -> askPush.launch(Manifest.permission.POST_NOTIFICATIONS)
      !Push.shown(context) -> toSettings()
      else -> store.enablePush()
    }
  }
  // Alerts are the point of the app, so they are offered on the first entry.
  LaunchedEffect(Unit) { if (Push.endpoint(context) == null && !BuildConfig.CHECK) enablePush() }
  fun name(at: String) = when { at.startsWith("order:") -> "הזמנה"; at.startsWith("item:") -> "פריט"; at.startsWith("edit:") -> "עריכת הזמנה"; at.startsWith("handover:") -> "בדיקה לפני מסירה"; at.startsWith("receipt:") -> "קבלה"; at == "product:" -> "מוצר חדש"; at.startsWith("product:") -> "מוצר"; at.startsWith("customer:") -> "לקוח"; at == "home" -> "היום"; else -> TITLES[at] ?: "" }
  val ground = MaterialTheme.colorScheme.background; val pull = rememberPullToRefreshState()

  Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().backdrop(back)) {
      Wallpaper()
      CompositionLocalProvider(LocalChrome provides chrome) {
        PullToRefreshBox(store.loading, { store.reload() }, Modifier.fillMaxSize(), pull, indicator = { PullToRefreshDefaults.Indicator(pull, store.loading, Modifier.align(Alignment.TopCenter).statusBarsPadding(), containerColor = MaterialTheme.colorScheme.surface, color = Accent) }) {
          AnimatedContent(screen to store.stack.size, contentKey = { it.first }, transitionSpec = {
            val tabs = TABS.any { it.first == initialState.first } && TABS.any { it.first == targetState.first }
            val deeper = targetState.second > initialState.second
            // Pages come from the left and leave to the left, as a right-to-left phone does.
            when {
              tabs -> fadeIn(tween(200)) togetherWith fadeOut(tween(120))
              deeper -> (slideInHorizontally(spring(1f, 480f)) { -it } + fadeIn(tween(160))) togetherWith (slideOutHorizontally(spring(1f, 480f)) { it / 4 } + fadeOut(tween(160)))
              else -> (slideInHorizontally(spring(1f, 480f)) { it / 4 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(spring(1f, 480f)) { -it } + fadeOut(tween(220)))
            }
          }, label = "screen") { (at, _) ->
            // Keeps the scroll position and filter of a list while one of its items is open.
            saved.SaveableStateProvider(at) {
              CompositionLocalProvider(LocalTitle provides (name(at) to TABS.any { it.first == at })) {
                when {
                  at == "home" -> HomeScreen(store, enablePush)
                  at == "orders" -> OrdersScreen(store)
                  at.startsWith("order:") -> OrderScreen(store, at.substringAfter(":"))
                  at.startsWith("item:") -> ItemScreen(store, at.split(":")[1], at.substringAfterLast(":").toIntOrNull() ?: 0)
                  at.startsWith("edit:") -> store.orders.find { it.id == at.substringAfter(":") }?.let { NewOrderScreen(store, it) } ?: Empty("ההזמנה לא נמצאה")
                  at.startsWith("handover:") -> HandoverScreen(store, at.substringAfter(":"))
                  at.startsWith("receipt:") -> ReceiptScreen(store, at.substringAfter(":"))
                  at == "bin" -> BinScreen(store)
                  at == "reviews" -> ReviewsScreen(store)
                  at == "products" -> ProductsScreen(store)
                  at.startsWith("product:") -> ProductScreen(store, at.substringAfter(":"))
                  at == "more" -> MoreScreen(store)
                  at == "customers" -> CustomersScreen(store)
                  at.startsWith("customer:") -> CustomerScreen(store, at.substringAfter(":"))
                  at == "finance" -> FinanceScreen(store)
                  at == "colors" -> ColorsScreen(store)
                  at == "materials" -> MaterialsScreen(store)
                  at == "sale" -> SaleScreen(store)
                  at == "suggestion" -> SuggestionScreen(store)
                  at == "calculator" -> CalculatorScreen(store)
                  at == "promote" -> PromoteScreen(store)
                  at == "pickup" -> PickupScreen(store)
                  at == "busy" -> BusyScreen(store)
                  at == "printer" -> PrinterScreen(store)
                  at == "neworder" -> NewOrderScreen(store)
                  at == "settings" -> SettingsScreen(store, enablePush)
                }
              }
            }
          }
        }
      }
    }
    // Text fades out under the clock instead of running through it.
    Box(Modifier.fillMaxWidth().height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 20.dp).background(Brush.verticalGradient(listOf(ground.copy(alpha = .92f), ground.copy(alpha = .7f), ground.copy(alpha = 0f)))))
    CompositionLocalProvider(LocalBackdrop provides back) {
      Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp)) {
        if (!root) Glass(Modifier.align(Alignment.CenterStart).size(48.dp).press(amount = .9f) { store.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "חזרה", Modifier.size(21.dp)) }
        androidx.compose.animation.AnimatedVisibility(chrome.collapsed, Modifier.align(Alignment.Center), enter = fadeIn() + scaleIn(initialScale = .9f), exit = fadeOut() + scaleOut(targetScale = .9f)) {
          Glass(Modifier.padding(6.dp)) { Text(name(screen), Modifier.padding(horizontal = 18.dp, vertical = 7.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        }
        val action = chrome.action
        if (action != null && !store.busy) Glass(Modifier.align(Alignment.CenterEnd).size(48.dp).press(action.enabled, .9f, action.run)) { Icon(action.icon, action.label, Modifier.size(25.dp), if (!action.enabled) MaterialTheme.colorScheme.outline else if (action.danger) MaterialTheme.colorScheme.error else Accent) }
        else if (store.busy || store.pushBusy) Glass(Modifier.align(Alignment.CenterEnd).size(48.dp)) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp) }
      }
      Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        store.offline?.let { Glass(Modifier.padding(16.dp, 6.dp), 24.dp) { Row(Modifier.padding(16.dp, 12.dp)) { Icon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(10.dp)); Text(it, style = MaterialTheme.typography.titleSmall) } } }
        Notice(snack, store.bad)
        androidx.compose.animation.AnimatedVisibility(root && !WindowInsets.isImeVisible, enter = slideInVertically(spring(.8f, 380f)) { it * 2 } + fadeIn(), exit = slideOutVertically { it * 2 } + fadeOut()) { TabBar(store, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp, top = 24.dp)) }
      }
      Party(store.party)
    }
  }
}

fun android.content.Context.open(uri: String) {
  try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
  catch (_: android.content.ActivityNotFoundException) { android.widget.Toast.makeText(this, "אין אפליקציה שפותחת את זה", android.widget.Toast.LENGTH_LONG).show() }
}
