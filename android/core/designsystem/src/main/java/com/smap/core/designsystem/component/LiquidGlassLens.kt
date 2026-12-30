@file:Suppress("ktlint:standard:function-naming")

package com.smap.core.designsystem.component

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smap.core.designsystem.theme.SMapTheme

private data class SelectionLensPalette(
    val underlayTintTop: Float,
    val underlayTintMid: Float,
    val underlayTintBottom: Float,
    val underlayBodyAlpha: Float,
    val overlayTopAlpha: Float,
    val overlayUpperAlpha: Float,
    val overlayClearAlpha: Float,
    val overlayBottomAlpha: Float,
    val rimTop: Float,
    val rimMid: Float,
    val rimBottom: Float,
    val glintTop: Float,
    val causticBottom: Float,
    val shadowAlpha: Float,
    val hairlineAlpha: Float
) {
    fun underlayPrismTint(primary: Color): Brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to primary.copy(alpha = underlayTintTop),
            LENS_CENTER_STOP to primary.copy(alpha = underlayTintMid),
            1.0f to primary.copy(alpha = underlayTintBottom)
        )
    )

    fun overlayRefractionSheen(rimHighlight: Color): Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to rimHighlight.copy(alpha = overlayTopAlpha),
            LENS_UPPER_STOP to rimHighlight.copy(alpha = overlayUpperAlpha),
            LENS_LOWER_STOP to rimHighlight.copy(alpha = overlayClearAlpha),
            1.0f to rimHighlight.copy(alpha = overlayBottomAlpha)
        )
    )

    fun specularRim(rimHighlight: Color): Brush = Brush.linearGradient(
        colorStops = arrayOf(
            0.0f to rimHighlight.copy(alpha = rimTop),
            LENS_CENTER_STOP to rimHighlight.copy(alpha = rimMid),
            1.0f to rimHighlight.copy(alpha = rimBottom)
        )
    )
}

/**
 * Bottom half of the Liquid Glass selection droplet (drawn BEHIND icons/text):
 * outer-only floating drop shadow + whisper-light theme prism tint.
 */
@Composable
fun LiquidGlassSelectionUnderlay(
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val colors = SMapTheme.colors
    val palette = if (SMapTheme.isDarkTheme) DarkSelectionLensPalette else LightSelectionLensPalette
    Box(modifier = modifier) {
        LiquidGlassOuterShadow(
            shape = shape,
            elevation = SMapTheme.spacing.xxs,
            shadowColor = colors.shadow.copy(alpha = palette.shadowAlpha)
        )
        Box(
            Modifier.matchParentSize()
                .clip(shape)
                .background(palette.underlayPrismTint(colors.primary), shape)
                .background(colors.rimHighlight.copy(alpha = palette.underlayBodyAlpha), shape)
        )
    }
}

/**
 * Top half of the Liquid Glass selection droplet (drawn ON TOP OF icons/text):
 * translucent glass sheen, curved specular top glint, bottom caustic bounce, and dual-highlight convex rim.
 * Does not intercept pointer input so clicks pass straight through to items underneath.
 */
@Composable
fun LiquidGlassSelectionOverlay(
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val colors = SMapTheme.colors
    val palette = if (SMapTheme.isDarkTheme) DarkSelectionLensPalette else LightSelectionLensPalette
    val topGlintColor = colors.rimHighlight.copy(alpha = palette.glintTop)
    val bottomCausticColor = colors.rimHighlight.copy(alpha = palette.causticBottom)

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.overlayRefractionSheen(colors.rimHighlight), shape)
            .drawWithCache {
                val radius = (size.maxDimension * LENS_GLINT_RADIUS_FACTOR).coerceAtLeast(1f)
                val topGlint = Brush.radialGradient(
                    colors = listOf(topGlintColor, Color.Transparent),
                    center = Offset(size.width * LENS_CENTER_STOP, 0f),
                    radius = radius
                )
                val bottomCaustic = Brush.radialGradient(
                    colors = listOf(bottomCausticColor, Color.Transparent),
                    center = Offset(size.width * LENS_CENTER_STOP, size.height),
                    radius = radius * LENS_CAUSTIC_RADIUS_FACTOR
                )
                onDrawBehind {
                    drawRect(brush = topGlint)
                    drawRect(brush = bottomCaustic)
                }
            }
            .border(BorderStroke(LENS_OUTER_HAIRLINE_WIDTH, colors.shadow.copy(alpha = palette.hairlineAlpha)), shape)
            .border(BorderStroke(SMapTheme.spacing.tileBorderWidth, palette.specularRim(colors.rimHighlight)), shape)
    )
}

/**
 * Applies an Android 13+ AGSL optical liquid-glass refraction shader to the content row
 * strictly inside the sliding capsule bounds [thumbLeftPx, thumbLeftPx + thumbWidthPx].
 * Gracefully becomes a no-op on API < 33 or if shader compilation is unavailable.
 */
fun Modifier.liquidGlassLensRefraction(
    thumbLeftPx: Float,
    thumbWidthPx: Float,
    enabled: Boolean = true
): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    return composed {
        val shader = remember { createLiquidGlassLensShader() }
        if (shader == null || thumbWidthPx <= 1f) {
            this
        } else {
            this.graphicsLayer {
                if (size.height > 1f && thumbWidthPx > 1f) {
                    shader.setFloatUniform("uThumbLeft", thumbLeftPx)
                    shader.setFloatUniform("uThumbWidth", thumbWidthPx)
                    shader.setFloatUniform("uThumbHeight", size.height)
                    renderEffect = RenderEffect
                        .createRuntimeShaderEffect(shader, "content")
                        .asComposeRenderEffect()
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidGlassLensShader(): RuntimeShader? = runCatching {
    RuntimeShader(LIQUID_GLASS_LENS_AGSL)
}.getOrNull()

@Composable
internal fun BoxScope.LiquidGlassOuterShadow(
    shape: Shape,
    elevation: Dp,
    shadowColor: Color
) {
    Box(
        Modifier.matchParentSize()
            .drawWithCache {
                val edge = shape.createOutline(size, layoutDirection, this)
                val outline = Path().apply { addOutline(edge) }
                onDrawWithContent {
                    clipPath(outline, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                }
            }
            .shadow(
                elevation = elevation,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
    )
}

private val LightSelectionLensPalette = SelectionLensPalette(
    underlayTintTop = 0.08f,
    underlayTintMid = 0.03f,
    underlayTintBottom = 0.06f,
    underlayBodyAlpha = 0.08f,
    overlayTopAlpha = 0.46f,
    overlayUpperAlpha = 0.10f,
    overlayClearAlpha = 0.02f,
    overlayBottomAlpha = 0.22f,
    rimTop = 0.98f,
    rimMid = 0.24f,
    rimBottom = 0.78f,
    glintTop = 0.34f,
    causticBottom = 0.18f,
    shadowAlpha = 0.16f,
    hairlineAlpha = 0.08f
)

private val DarkSelectionLensPalette = SelectionLensPalette(
    underlayTintTop = 0.16f,
    underlayTintMid = 0.07f,
    underlayTintBottom = 0.12f,
    underlayBodyAlpha = 0.05f,
    overlayTopAlpha = 0.26f,
    overlayUpperAlpha = 0.07f,
    overlayClearAlpha = 0.02f,
    overlayBottomAlpha = 0.14f,
    rimTop = 0.60f,
    rimMid = 0.14f,
    rimBottom = 0.38f,
    glintTop = 0.22f,
    causticBottom = 0.12f,
    shadowAlpha = 0.28f,
    hairlineAlpha = 0.20f
)

private const val LENS_UPPER_STOP = 0.26f
private const val LENS_CENTER_STOP = 0.50f
private const val LENS_LOWER_STOP = 0.74f
private const val LENS_GLINT_RADIUS_FACTOR = 0.62f
private const val LENS_CAUSTIC_RADIUS_FACTOR = 0.78f
private val LENS_OUTER_HAIRLINE_WIDTH = 0.5.dp

private const val LIQUID_GLASS_LENS_AGSL = """
    uniform shader content;
    uniform float uThumbLeft;
    uniform float uThumbWidth;
    uniform float uThumbHeight;

    float sdPill(float2 p, float2 halfSize, float radius) {
        float2 q = abs(p) - halfSize + float2(radius);
        return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;
    }

    half4 main(float2 fragCoord) {
        if (uThumbWidth <= 1.0 || uThumbHeight <= 1.0) {
            return content.eval(fragCoord);
        }
        float2 center = float2(uThumbLeft + uThumbWidth * 0.5, uThumbHeight * 0.5);
        float2 halfSize = float2(uThumbWidth * 0.5, uThumbHeight * 0.5);
        float radius = min(halfSize.x, halfSize.y);
        float2 rel = fragCoord - center;
        float d = sdPill(rel, halfSize, radius);
        if (d >= 0.0) {
            return content.eval(fragCoord);
        }
        float rimWidth = max(radius * 0.55, 1.0);
        float edgeFactor = clamp(1.0 - (-d / rimWidth), 0.0, 1.0);
        float insideSmooth = clamp(-d / 2.5, 0.0, 1.0);
        float lensCurve = edgeFactor * edgeFactor * insideSmooth;
        float2 dir = length(rel) > 0.001 ? normalize(rel) : float2(0.0);
        float2 centerMag = rel * -0.05 * (1.0 - edgeFactor);
        float2 rimBend = -dir * lensCurve * min(radius * 0.16, 4.2);
        float2 sampleBase = fragCoord + centerMag + rimBend;
        float2 chromaOffset = dir * (lensCurve * 0.9);
        half4 sR = content.eval(sampleBase + chromaOffset);
        half4 sG = content.eval(sampleBase);
        half4 sB = content.eval(sampleBase - chromaOffset);
        half outA = sG.a;
        return half4(min(sR.r, outA), min(sG.g, outA), min(sB.b, outA), outA);
    }
"""
