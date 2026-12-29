package il.co.magic3d.admin

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What lies behind the glass, kept as a live picture that the glass can blur and bend. */
class Backdrop(val layer: GraphicsLayer) { var origin by mutableStateOf(Offset.Zero) }
val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

@Composable
fun rememberBackdrop(): Backdrop { val layer = rememberGraphicsLayer(); return remember(layer) { Backdrop(layer) } }

fun Modifier.backdrop(b: Backdrop) = onGloballyPositioned { b.origin = it.positionInWindow() }.drawWithContent {
  b.layer.record { this@drawWithContent.drawContent() }
  drawLayer(b.layer)
}

/**
 * A piece of clear, slightly thick glass. It shows what is really behind it: softly blurred, bent at the rim
 * like a lens (Android 13 and later), with light caught on its edge. Older phones get a frosted or plain panel.
 */
@Composable
fun Glass(modifier: Modifier = Modifier, radius: Dp = 100.dp, tint: Color? = null, blur: Dp = 7.dp, elevation: Dp = 14.dp, align: Alignment = Alignment.Center,
  behind: Backdrop? = LocalBackdrop.current, content: @Composable BoxScope.() -> Unit) {
  val dark = isSystemInDarkTheme()
  val shape = RoundedCornerShape(radius)
  val real = behind != null && Build.VERSION.SDK_INT >= 31
  val fill = tint ?: if (dark) Color(0xFF1C1C1E).copy(alpha = if (real) .42f else .94f) else Color.White.copy(alpha = if (real) .46f else .94f)
  val base = if (dark) Color.Black else Color.White
  Box(modifier.shadow(elevation, shape, ambientColor = Color.Black.copy(alpha = .35f), spotColor = Color.Black.copy(alpha = .28f)), align) {
    if (real) {
      var at by remember { mutableStateOf(Offset.Zero) }
      val made = remember { arrayOfNulls<Any>(2) }
      Box(Modifier.matchParentSize().onGloballyPositioned { at = it.positionInWindow() }.graphicsLayer {
        clip = true; this.shape = shape
        if (made[0] != size) { made[0] = size; made[1] = bend(size, radius.toPx(), blur.toPx(), 16.dp.toPx(), dark) }
        renderEffect = (made[1] as RenderEffect).asComposeRenderEffect()
      }.drawBehind {
        drawRect(base)
        translate(behind!!.origin.x - at.x, behind.origin.y - at.y) { drawLayer(behind.layer) }
      })
    }
    Box(Modifier.matchParentSize().clip(shape).background(fill).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .10f else .34f), Color.Transparent, Color.White.copy(alpha = if (dark) .03f else .12f))))
      .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .42f else .95f), Color.White.copy(alpha = if (dark) .06f else .25f), Color.White.copy(alpha = if (dark) .26f else .75f))), shape))
    content()
  }
}

private fun bend(size: Size, radius: Float, blur: Float, rim: Float, dark: Boolean): RenderEffect {
  if (Build.VERSION.SDK_INT < 31) error("needs Android 12")
  val soft = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
  return if (Build.VERSION.SDK_INT >= 33) Lens.over(soft, size, radius, rim, dark) else soft
}

@RequiresApi(33)
private object Lens {
  fun over(inner: RenderEffect, size: Size, radius: Float, rim: Float, dark: Boolean): RenderEffect {
    val s = RuntimeShader(CODE)
    s.setFloatUniform("size", size.width, size.height)
    s.setFloatUniform("radius", minOf(radius, size.width / 2, size.height / 2))
    s.setFloatUniform("rim", minOf(rim, size.minDimension * .42f))
    s.setFloatUniform("lift", if (dark) .02f else .05f)
    return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(s, "content"), inner)
  }
  private const val CODE = """
    uniform shader content;
    uniform float2 size;
    uniform float radius;
    uniform float rim;
    uniform float lift;
    float edge(float2 p) {
      float2 q = abs(p) - size * 0.5 + radius;
      return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - radius;
    }
    half4 main(float2 at) {
      float2 p = at - size * 0.5;
      float d = edge(p);
      if (d > 0.5) return half4(0.0);
      float k = clamp(1.0 + d / rim, 0.0, 1.0);
      float pull = (1.0 - sqrt(max(0.0, 1.0 - k * k))) * rim * 1.7;
      float2 g = float2(edge(p + float2(1.0, 0.0)) - edge(p - float2(1.0, 0.0)), edge(p + float2(0.0, 1.0)) - edge(p - float2(0.0, 1.0)));
      float2 n = g / max(length(g), 0.001);
      half4 c = content.eval(at - n * pull);
      c.r = content.eval(at - n * pull * 1.09).r;
      c.b = content.eval(at - n * pull * 0.91).b;
      half grey = dot(c.rgb, half3(0.213, 0.715, 0.072));
      c.rgb = clamp(mix(half3(grey), c.rgb, half(1.3)) + half(lift), half3(0.0), half3(1.0));
      return half4(c.rgb, 1.0);
    }
  """
}
