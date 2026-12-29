package il.co.magic3d.admin

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Triangles ready to draw: six numbers a corner, its place and the way its side faces. */
class Mesh(val data: FloatBuffer, val corners: Int, val size: FloatArray)

/** Reads an STL file, binary or text, and centres it. */
fun readStl(b: ByteArray): Mesh {
  val raw = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
  val n = if (b.size >= 84) raw.getInt(80) else -1
  val points: FloatArray
  if (n > 0 && b.size.toLong() >= 84L + 50L * n) {
    points = FloatArray(n * 9)
    for (i in 0 until n) for (k in 0 until 9) points[i * 9 + k] = raw.getFloat(84 + i * 50 + 12 + k * 4)
  } else {
    val found = ArrayList<Float>()
    b.inputStream().bufferedReader().forEachLine { line -> val t = line.trim(); if (t.startsWith("vertex")) t.split(Regex("\\s+")).drop(1).take(3).forEach { found.add(it.toFloat()) } }
    points = FloatArray(found.size / 9 * 9) { found[it] }
  }
  require(points.isNotEmpty()) { "empty model" }
  val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }
  points.forEachIndexed { i, v -> val a = i % 3; if (v < lo[a]) lo[a] = v; if (v > hi[a]) hi[a] = v }
  val size = FloatArray(3) { hi[it] - lo[it] }
  val scale = 2f / max(1e-6f, sqrt(size[0] * size[0] + size[1] * size[1] + size[2] * size[2]))
  val out = ByteBuffer.allocateDirect(points.size * 8).order(ByteOrder.nativeOrder()).asFloatBuffer()
  val p = FloatArray(9)
  for (t in points.indices step 9) {
    for (k in 0 until 9) p[k] = (points[t + k] - (lo[k % 3] + hi[k % 3]) / 2) * scale
    val ax = p[3] - p[0]; val ay = p[4] - p[1]; val az = p[5] - p[2]; val bx = p[6] - p[0]; val by = p[7] - p[1]; val bz = p[8] - p[2]
    val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx; val l = max(1e-12f, sqrt(x * x + y * y + z * z))
    for (c in 0 until 3) { out.put(p, c * 3, 3); out.put(x / l); out.put(y / l); out.put(z / l) }
  }
  out.position(0)
  return Mesh(out, points.size / 3, size)
}

private class ModelView(context: Context, private val mesh: Mesh) : GLSurfaceView(context), GLSurfaceView.Renderer {
  @Volatile var yaw = 0f; @Volatile var pitch = 0f; @Volatile var zoom = 1f
  @Volatile var color = floatArrayOf(.6f, .6f, .65f); @Volatile var ground = floatArrayOf(1f, 1f, 1f)
  private var program = 0; private var buffer = 0; private var ratio = 1f

  init {
    setEGLContextClientVersion(2)
    setEGLConfigChooser(object : GLSurfaceView.EGLConfigChooser {
      // Smooth edges where the phone can, plain ones where it cannot.
      override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig = pick(egl, display, 4) ?: pick(egl, display, 0) ?: error("no OpenGL")
      private fun pick(egl: EGL10, display: EGLDisplay, samples: Int): EGLConfig? {
        val want = intArrayOf(EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 16, 0x3040, 4, EGL10.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL10.EGL_SAMPLES, samples, EGL10.EGL_NONE)
        val count = IntArray(1); val out = arrayOfNulls<EGLConfig>(1)
        return if (egl.eglChooseConfig(display, want, out, 1, count) && count[0] > 0) out[0] else null
      }
    })
    setRenderer(this); renderMode = RENDERMODE_WHEN_DIRTY
  }

  private fun shader(kind: Int, code: String) = GLES20.glCreateShader(kind).also { GLES20.glShaderSource(it, code); GLES20.glCompileShader(it) }
  override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
    program = GLES20.glCreateProgram().also {
      GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, "uniform mat4 whole; uniform mat4 turn; attribute vec3 at; attribute vec3 face; varying vec3 n; void main() { n = (turn * vec4(face, 0.0)).xyz; gl_Position = whole * vec4(at, 1.0); }"))
      GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; uniform vec3 color; varying vec3 n; void main() { vec3 f = normalize(n); if (f.z < 0.0) f = -f; float key = max(dot(f, normalize(vec3(-0.45, 0.75, 0.7))), 0.0); float fill = max(dot(f, normalize(vec3(0.8, -0.1, 0.5))), 0.0); float shine = pow(max(dot(f, normalize(vec3(-0.25, 0.45, 1.0))), 0.0), 40.0); float rim = pow(1.0 - f.z, 3.0); gl_FragColor = vec4(color * (0.30 + 0.62 * key + 0.24 * fill) + vec3(0.16 * shine + 0.10 * rim), 1.0); }"))
      GLES20.glLinkProgram(it)
    }
    val b = IntArray(1); GLES20.glGenBuffers(1, b, 0); buffer = b[0]
    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, mesh.corners * 24, mesh.data, GLES20.GL_STATIC_DRAW)
    GLES20.glEnable(GLES20.GL_DEPTH_TEST)
  }
  override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); ratio = w.toFloat() / max(1, h) }
  override fun onDrawFrame(gl: GL10?) {
    val g = ground; val c = color
    GLES20.glClearColor(g[0], g[1], g[2], 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glUseProgram(program)
    val turn = FloatArray(16); Matrix.setIdentityM(turn, 0); Matrix.rotateM(turn, 0, pitch, 1f, 0f, 0f); Matrix.rotateM(turn, 0, yaw, 0f, 1f, 0f); Matrix.rotateM(turn, 0, -90f, 1f, 0f, 0f) // printers think of Z as up
    val move = FloatArray(16); val far = (if (ratio < 1) 3.1f / ratio.coerceAtLeast(.45f) else 3.1f)
    Matrix.setIdentityM(move, 0); Matrix.translateM(move, 0, 0f, 0f, -far)
    val lens = FloatArray(16); Matrix.perspectiveM(lens, 0, (40f / zoom).coerceIn(2f, 90f), ratio, .5f, 14f)
    val a = FloatArray(16); val whole = FloatArray(16); Matrix.multiplyMM(a, 0, move, 0, turn, 0); Matrix.multiplyMM(whole, 0, lens, 0, a, 0)
    GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "whole"), 1, false, whole, 0); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "turn"), 1, false, turn, 0)
    GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "color"), c[0], c[1], c[2])
    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer)
    listOf("at" to 0, "face" to 12).forEach { (name, offset) -> val l = GLES20.glGetAttribLocation(program, name); GLES20.glEnableVertexAttribArray(l); GLES20.glVertexAttribPointer(l, 3, GLES20.GL_FLOAT, false, 24, offset) }
    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.corners)
  }
}

@Composable
private fun Full(ground: Color, onClose: () -> Unit, content: @Composable BoxScope.() -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
  // The whole screen, under the clock and the gesture bar too.
  val view = androidx.compose.ui.platform.LocalView.current
  SideEffect {
    (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
      w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
      w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(ground.toArgb()))
      w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
      if (android.os.Build.VERSION.SDK_INT >= 30) w.attributes = w.attributes.apply { fitInsetsTypes = 0; layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
      androidx.core.view.WindowInsetsControllerCompat(w, view).apply { isAppearanceLightStatusBars = ground.luminance() > .5f; isAppearanceLightNavigationBars = ground.luminance() > .5f }
    }
  }
  Box(Modifier.fillMaxSize().background(ground)) {
    content()
    Box(Modifier.padding(top = maxOf(LocalBars.current.calculateTopPadding(), WindowInsets.statusBars.asPaddingValues().calculateTopPadding())).padding(16.dp).size(48.dp).align(Alignment.TopStart).press(amount = .9f, onClick = onClose).background(MaterialTheme.colorScheme.surface.copy(alpha = .92f), CircleShape), Alignment.Center) { Icon(Icons.Rounded.Close, "סגירה") }
  }
}

/** The real model, to turn with one finger and bring closer with two. */
@Composable
fun ModelViewer(title: String, tint: Color, onClose: () -> Unit, load: suspend () -> ByteArray) {
  var mesh by remember { mutableStateOf<Mesh?>(null) }; var failed by remember { mutableStateOf<String?>(null) }
  var yaw by remember { mutableFloatStateOf(-30f) }; var pitch by remember { mutableFloatStateOf(18f) }; var zoom by remember { mutableFloatStateOf(1f) }; var touched by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    try { val b = load(); mesh = withContext(Dispatchers.Default) { readStl(b) } }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) { failed = if (e is ApiError) e.message else "לא הצלחנו לפתוח את המודל." }
    catch (e: OutOfMemoryError) { failed = "המודל גדול מדי לטלפון הזה." }
  }
  LaunchedEffect(mesh, touched) { if (mesh != null && !touched) { var last = withFrameNanos { it }; while (true) withFrameNanos { yaw += (it - last) / 1e9f * 22f; last = it } } }
  val ground = MaterialTheme.colorScheme.background
  Full(ground, onClose) {
    val m = mesh
    if (m == null) Column(Modifier.align(Alignment.Center).padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) { if (failed == null) CircularProgressIndicator(); Text(failed ?: "טוען את המודל...", textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
    else {
      AndroidView({ ModelView(it, m) }, Modifier.fillMaxSize(), onRelease = { it.onPause() }) { v ->
        v.yaw = yaw; v.pitch = pitch; v.zoom = zoom; v.color = floatArrayOf(tint.red, tint.green, tint.blue).map { .08f + it * .86f }.toFloatArray(); v.ground = floatArrayOf(ground.red, ground.green, ground.blue); v.requestRender()
      }
      Box(Modifier.fillMaxSize().pointerInput(Unit) {
        detectTransformGestures { _, pan, scale, _ -> touched = true; yaw += pan.x * .3f / zoom.coerceAtLeast(1f); pitch = (pitch + pan.y * .3f / zoom.coerceAtLeast(1f)).coerceIn(-90f, 90f); zoom = (zoom * scale).coerceIn(.5f, 14f) }
      }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { touched = false; zoom = 1f; pitch = 18f }) })
      Column(Modifier.align(Alignment.BottomCenter).padding(bottom = maxOf(LocalBars.current.calculateBottomPadding(), WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())).padding(16.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = .92f), androidx.compose.foundation.shape.RoundedCornerShape(26.dp)).padding(horizontal = 22.dp, vertical = 14.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Quiet("${ltr(m.size.joinToString(" × ") { if (it < 10) String.format(java.util.Locale.US, "%.1f", it) else it.toInt().toString() })} מ״מ")
        Quiet("אצבע אחת מסובבת, שתיים מקרבות")
      }
    }
  }
}

/** A photo at full quality, to bring close. */
@Composable
fun PhotoViewer(url: String, onClose: () -> Unit) {
  var zoom by remember { mutableFloatStateOf(1f) }; var at by remember { mutableStateOf(Offset.Zero) }
  val context = LocalContext.current
  Full(Color.Black, onClose) {
    AsyncImage(remember(url) { ImageRequest.Builder(context).data(url).size(2600).build() }, "התמונה", Modifier.fillMaxSize().pointerInput(Unit) {
      detectTransformGestures { _, pan, scale, _ ->
        zoom = (zoom * scale).coerceIn(1f, 8f); val x = size.width * (zoom - 1) / 2; val y = size.height * (zoom - 1) / 2
        at = if (zoom == 1f) Offset.Zero else Offset((at.x + pan.x).coerceIn(-x, x), (at.y + pan.y).coerceIn(-y, y))
      }
    }.pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; at = Offset.Zero } else zoom = 3f }) }
      .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = at.x; translationY = at.y }, contentScale = ContentScale.Fit)
  }
}
