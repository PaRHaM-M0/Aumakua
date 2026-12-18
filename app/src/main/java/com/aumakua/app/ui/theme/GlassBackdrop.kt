package com.aumakua.app.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** Samples only the screen layer behind the capsule, never its labels/icons.
 * API 33+: refracted, dispersed backdrop + blur. API 31–32: blur. Older: translucency.
 * Apple's private iOS compositor is not shipped or emulated by an Android API. */
@Composable
fun GlassBackdrop(
    backdrop: GraphicsLayer,
    sourceOrigin: Offset,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val liquid = LocalLiquidGlass.current
    val effect = remember(size, density, liquid) { if (liquid) glassEffect(size, density) else null }
    val shape = RoundedCornerShape(40.dp)
    Box(modifier.clip(shape).onGloballyPositioned { origin = it.positionInRoot(); size = it.size }) {
        Box(Modifier.matchParentSize()
            .graphicsLayer { renderEffect = effect; compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                val offset = sourceOrigin - origin
                translate(offset.x, offset.y) { drawLayer(backdrop) }
            })
        val dark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.2f
        val tint = androidx.compose.material3.MaterialTheme.colorScheme.surface
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(if (dark) listOf(
            Color(0xFF15202E).copy(alpha = .48f), tint.copy(alpha = .38f), Color.Black.copy(alpha = .42f))
            else listOf(Color.White.copy(alpha = .48f), Color(0xFFE5F2FF).copy(alpha = .18f), Color.White.copy(alpha = .30f))))
            .border(0.5.dp, Brush.verticalGradient(listOf(
                Color.White.copy(alpha = if (dark) 0.30f else 0.86f),
                if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.06f),
            )), shape))
        // A separate optical rim: the foreground stays crisp and is never blurred.
        Box(Modifier.matchParentSize().border(1.dp, Brush.linearGradient(listOf(
            Color.White.copy(alpha = if (dark) 0.38f else 0.95f),
            Color.White.copy(alpha = 0.04f),
            Color.Black.copy(alpha = if (dark) 0.28f else 0.14f),
            Color.White.copy(alpha = 0.42f),
        )), shape))
        content()
    }
}

private fun glassEffect(size: IntSize, density: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < 31 || size.width == 0 || size.height == 0) return null
    val blur = android.graphics.RenderEffect.createBlurEffect(4f * density, 4f * density, android.graphics.Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33) return blur.asComposeRenderEffect()
    val shader = android.graphics.RuntimeShader("""
        uniform shader image;
        uniform float2 extent;
        uniform float strength;
        half4 main(float2 p) {
            float2 center = p - extent * 0.5;
            float radius = extent.y * 0.5;
            float2 q = float2(max(abs(center.x) - (extent.x * 0.5 - radius), 0.0), center.y);
            float distance = length(q) - radius;
            float edge = smoothstep(-strength * 4.0, 0.0, distance);
            // Capsule surface normal, not a radial pull toward the entire bar's center.
            float2 normal = float2(sign(center.x) * q.x, q.y);
            float2 direction = normal / max(length(normal), 0.01);
            float2 bend = direction * edge * strength;
            // One sample instead of three RGB-split samples: no rainbow fringes,
            // less GPU texture work, and foreground glyphs remain outside the effect.
            half4 sampled = image.eval(p - bend);
            // A restrained directional highlight follows the capsule surface normal.
            // This is optical rim lighting, not an opaque selected-tab halo.
            float light = pow(max(dot(direction, normalize(float2(-0.45, -0.9))), 0.0), 5.0);
            float rim = smoothstep(-strength * 0.6, 0.0, distance);
            half3 ice = half3(0.86, 0.94, 1.0);
            sampled.rgb = mix(sampled.rgb, ice, half(rim * (0.08 + light * 0.4)));
            return sampled;
        }
    """.trimIndent())
    shader.setFloatUniform("extent", size.width.toFloat(), size.height.toFloat())
    shader.setFloatUniform("strength", 5f * density)
    val refraction = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "image")
    return android.graphics.RenderEffect.createChainEffect(refraction, blur).asComposeRenderEffect()
}
