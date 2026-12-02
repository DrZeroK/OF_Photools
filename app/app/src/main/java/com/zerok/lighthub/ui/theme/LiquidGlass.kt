package com.zerok.lighthub.ui.theme

import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/**
 * Glisse / iOS 26 Liquid Glass over the background picture, on Android 13+: the picture behind the shape,
 * barely blurred at 透明 and frosted at 着色, saturated ×1.5, bent outwards near the edge (the lens rim)
 * and lit along the rim from the top-left and bottom-right.
 *
 * It samples the still wallpaper bitmaps, never the live screen, so it costs one small fragment shader
 * per glass shape and stays inside the map's frame budget (see [LovelyTokens]).
 */
private const val LIQUID_GLASS = """
uniform shader photo;
uniform shader soft;
uniform shader frost;
uniform float2 size;
uniform float radius;
uniform float2 origin;
uniform float3 k;
uniform float blur;
uniform float bezel;
uniform float bend;
uniform float rimWidth;
uniform float shine;
uniform float saturation;
uniform half4 scrim;
uniform half4 tint;

float box(float2 p) {
    float2 b = size * 0.5;
    float2 q = abs(p - b) - b + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half3 picture(float2 s) {
    float2 u = s - origin;
    half3 c = photo.eval(u * k.x).rgb;
    if (blur > 0.0) c = mix(c, soft.eval(u * k.y).rgb, half(min(blur, 1.0)));
    if (blur > 1.0) c = mix(c, frost.eval(u * k.z).rgb, half(blur - 1.0));
    return c;
}

half4 main(float2 p) {
    float d = box(p);
    float alpha = clamp(0.5 - d, 0.0, 1.0);
    if (alpha <= 0.0) return half4(0.0);
    float2 n = normalize(float2(box(p + float2(1.0, 0.0)) - box(p - float2(1.0, 0.0)),
                                box(p + float2(0.0, 1.0)) - box(p - float2(0.0, 1.0))) + 1e-4);
    float edge = clamp(1.0 + d / bezel, 0.0, 1.0);
    // Near the rim the glass shows what lies a little further out, as a thick convex edge does.
    half3 c = picture(p + n * bend * edge * edge);
    c = mix(c, scrim.rgb, scrim.a);
    half l = dot(c, half3(0.2126, 0.7152, 0.0722));
    c = mix(half3(l), c, half(saturation));
    c = mix(c, tint.rgb, tint.a);
    float lit = abs(dot(n, float2(-0.7071, -0.7071)));
    float rim = (1.0 - smoothstep(0.0, rimWidth, -d)) * shine * (0.35 + 0.65 * lit * lit);
    float glow = 0.10 * shine * edge * edge * edge * lit;
    c = min(c + half(rim + glow), half3(1.0));
    return half4(c * half(alpha), half(alpha));
}
"""

/**
 * Draws the Liquid Glass fill for [shape] when there is a background picture and the device can run it;
 * returns null otherwise so callers fall back to [frosted].
 */
@Composable
internal fun Modifier.liquidGlass(shape: Shape, tint: Color, shine: Float): Modifier? {
    if (Build.VERSION.SDK_INT < 33) return null
    val backdrop = LocalBackdrop.current ?: return null
    val scrim = androidx.compose.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.35f)
    val glass = remember(backdrop) { LiquidGlassShader(backdrop) }
    val blur = GlassStyle.tint * 2f
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position = it.positionOnScreen() }.drawWithCache {
        val radius = when (val outline = shape.createOutline(size, layoutDirection, this)) {
            is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
            else -> 0f
        }
        val bezel = min(min(size.width, size.height) / 2f, 20.dp.toPx())
        val brush = ShaderBrush(glass.shader)
        onDrawBehind {
            if (glass.prepare(this, position, radius, bezel, blur, tint, scrim, shine)) drawRect(brush)
        }
    }
}

@RequiresApi(33)
private class LiquidGlassShader(private val backdrop: Backdrop) {
    val shader = RuntimeShader(LIQUID_GLASS).apply {
        fun input(name: String, image: ImageBitmap) = setInputShader(
            name,
            BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR },
        )
        input("photo", backdrop.photo)
        input("soft", backdrop.soft)
        input("frost", backdrop.frosted)
    }

    fun prepare(
        scope: androidx.compose.ui.graphics.drawscope.DrawScope,
        position: Offset,
        radius: Float,
        bezel: Float,
        blur: Float,
        tint: Color,
        scrim: Color,
        shine: Float,
    ): Boolean = with(scope) {
        val screen = backdrop.size
        if (screen.width == 0) return false
        val photo = backdrop.photo
        // Same centre-crop as the full-screen background, so the glass lines up with the picture around it.
        val scale = max(screen.width.toFloat() / photo.width, screen.height.toFloat() / photo.height)
        val drawnWidth = photo.width * scale
        val drawnHeight = photo.height * scale
        val origin = backdrop.origin + Offset((screen.width - drawnWidth) / 2f, (screen.height - drawnHeight) / 2f) - position
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", min(radius, min(size.width, size.height) / 2f))
        shader.setFloatUniform("origin", origin.x, origin.y)
        shader.setFloatUniform("k", photo.width / drawnWidth, backdrop.soft.width / drawnWidth, backdrop.frosted.width / drawnWidth)
        shader.setFloatUniform("blur", blur)
        shader.setFloatUniform("bezel", bezel)
        shader.setFloatUniform("bend", bezel * 0.6f)
        shader.setFloatUniform("rimWidth", 1.5.dp.toPx())
        shader.setFloatUniform("shine", shine)
        shader.setFloatUniform("saturation", 1.5f)
        shader.setFloatUniform("scrim", scrim.red, scrim.green, scrim.blue, scrim.alpha)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
        true
    }
}
