package com.smap.core.designsystem.component

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import com.smap.core.designsystem.theme.SMapTheme
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.isActive

private const val DEFAULT_PARTICLE_COUNT = 36
private const val DEFAULT_MAX_ALPHA = 0.65f
private const val PARTICLE_SEED = 2026
private const val MAX_FRAME_SECONDS = 0.05f
private const val NANOS_PER_SECOND = 1_000_000_000f
private const val MIN_FALL_SPEED = 0.025f
private const val FALL_SPEED_RANGE = 0.035f
private const val MIN_SWAY = 0.015f
private const val SWAY_RANGE = 0.025f
private const val WIND_FREQUENCY = 0.7f
private const val HORIZONTAL_DRIFT = 0.008f
private const val FULL_TURN = 360f
private const val FULL_PHASE = 6.2831855f
private const val SPIN_RANGE = 18f
private const val MIN_RADIUS = 1.5f
private const val RADIUS_RANGE = 2.5f
private const val PETAL_SCALE = 1.4f
private const val PETAL_ASPECT = 0.6f
private const val MIN_PARTICLE_ALPHA = 0.35f
private const val PARTICLE_ALPHA_RANGE = 0.65f
private const val HALO_SCALE = 1.8f
private const val HALO_ALPHA = 0.22f
private const val COLOR_VARIANTS = 3
private const val SNOW_DARK_CORE = 0xFFFFFFFF
private const val SNOW_DARK_HALO = 0xFFD6ECFF
private const val SNOW_LIGHT_CORE = 0xFFB3D8FF
private const val SNOW_LIGHT_HALO = 0xFFE8F4FF
private const val PEACH_LIGHT = 0xFFF8BBD0
private const val PEACH_MEDIUM = 0xFFF48FB1
private const val PEACH_DEEP = 0xFFEC407A
private const val APRICOT_LIGHT = 0xFFFFE082
private const val APRICOT_MEDIUM = 0xFFFFD54F
private const val APRICOT_DEEP = 0xFFFFB300
private const val LAVENDER_LIGHT = 0xFFE1BEE7
private const val LAVENDER_MEDIUM = 0xFFCE93D8
private const val LAVENDER_DEEP = 0xFFAB47BC
private const val STAR_MINT = 0xFF64FFDA
private const val STAR_ICE = 0xFF80D8FF
private const val STAR_GOLD = 0xFFFFE57F
private const val STAR_LIGHT_TEAL = 0xFF00897B
private const val STAR_LIGHT_BLUE = 0xFF2979FF
private const val STAR_LIGHT_AMBER = 0xFFFFA000
private const val STAR_TWINKLE_SPEED = 2.4f
private const val STAR_TWINKLE_BASE = 0.45f
private const val STAR_TWINKLE_AMPLITUDE = 0.55f
private const val STAR_RAY_SCALE = 2.2f
private const val STAR_STROKE_SCALE = 0.45f
private const val STAR_CORE_SCALE = 0.65f
private const val STAR_FLOAT_SPEED_FACTOR = 0.35f

enum class SeasonalEffect {
    NONE,
    SNOW,
    PEACH_BLOSSOM,
    APRICOT_BLOSSOM,
    AURORA_STARS,
    LAVENDER_PETALS
}

private data class ParticleMotion(
    val fallSpeed: Float,
    val sway: Float,
    val phase: Float,
    val rotation: Float,
    val spin: Float
)

private data class SeasonalParticle(
    val origin: Offset,
    val motion: ParticleMotion,
    val radius: Float,
    val alpha: Float,
    val colorIndex: Int
)

private data class SeasonalPalette(val colors: List<Color>, val halo: Color)

@Composable
@Suppress("ktlint:standard:function-naming")
fun SMapSeasonalOverlay(
    effect: SeasonalEffect,
    active: Boolean = true,
    modifier: Modifier = Modifier,
    particleCount: Int = DEFAULT_PARTICLE_COUNT,
    maxAlpha: Float = DEFAULT_MAX_ALPHA
) {
    if (effect == SeasonalEffect.NONE || !active) return
    if (!ValueAnimator.areAnimatorsEnabled() || particleCount <= 0 || maxAlpha <= 0f) return

    val particles = remember(effect, particleCount) { createParticles(effect, particleCount) }
    val darkTheme = SMapTheme.isDarkTheme
    val palette = remember(effect, darkTheme) { seasonalPalette(effect, darkTheme) }
    val elapsedSeconds = remember(effect) { mutableFloatStateOf(0f) }
    val alpha = maxAlpha.coerceIn(0f, 1f)

    LaunchedEffect(effect, active) {
        var previousFrame = withFrameNanos { it }
        while (isActive && ValueAnimator.areAnimatorsEnabled()) {
            withFrameNanos { frame ->
                val dt = ((frame - previousFrame) / NANOS_PER_SECOND).coerceIn(0f, MAX_FRAME_SECONDS)
                elapsedSeconds.floatValue += dt
                previousFrame = frame
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val seconds = elapsedSeconds.floatValue
        for (index in particles.indices) {
            drawSeasonalParticle(particles[index], seconds, effect, palette, alpha)
        }
    }
}

private fun createParticles(effect: SeasonalEffect, count: Int): List<SeasonalParticle> {
    val random = Random(PARTICLE_SEED)
    val radiusScale = if (effect == SeasonalEffect.SNOW || effect == SeasonalEffect.AURORA_STARS) 1f else PETAL_SCALE
    val speedScale = if (effect == SeasonalEffect.AURORA_STARS) STAR_FLOAT_SPEED_FACTOR else 1f
    return List(count) {
        SeasonalParticle(
            origin = Offset(random.nextFloat(), random.nextFloat()),
            motion = ParticleMotion(
                fallSpeed = (MIN_FALL_SPEED + random.nextFloat() * FALL_SPEED_RANGE) * speedScale,
                sway = MIN_SWAY + random.nextFloat() * SWAY_RANGE,
                phase = random.nextFloat() * FULL_PHASE,
                rotation = random.nextFloat() * FULL_TURN,
                spin = (random.nextFloat() * 2f - 1f) * SPIN_RANGE
            ),
            radius = (MIN_RADIUS + random.nextFloat() * RADIUS_RANGE) * radiusScale,
            alpha = MIN_PARTICLE_ALPHA + random.nextFloat() * PARTICLE_ALPHA_RANGE,
            colorIndex = random.nextInt(COLOR_VARIANTS)
        )
    }
}

private fun seasonalPalette(effect: SeasonalEffect, darkTheme: Boolean): SeasonalPalette = when (effect) {
    SeasonalEffect.SNOW -> if (darkTheme) {
        SeasonalPalette(listOf(Color(SNOW_DARK_CORE)), Color(SNOW_DARK_HALO))
    } else {
        SeasonalPalette(listOf(Color(SNOW_LIGHT_CORE)), Color(SNOW_LIGHT_HALO))
    }
    SeasonalEffect.PEACH_BLOSSOM -> SeasonalPalette(
        listOf(Color(PEACH_LIGHT), Color(PEACH_MEDIUM), Color(PEACH_DEEP)),
        Color(PEACH_LIGHT)
    )
    SeasonalEffect.APRICOT_BLOSSOM -> SeasonalPalette(
        listOf(Color(APRICOT_LIGHT), Color(APRICOT_MEDIUM), Color(APRICOT_DEEP)),
        Color(APRICOT_LIGHT)
    )
    SeasonalEffect.AURORA_STARS -> if (darkTheme) {
        SeasonalPalette(
            listOf(Color(STAR_MINT), Color(STAR_ICE), Color(STAR_GOLD)),
            Color(STAR_ICE)
        )
    } else {
        SeasonalPalette(
            listOf(Color(STAR_LIGHT_TEAL), Color(STAR_LIGHT_BLUE), Color(STAR_LIGHT_AMBER)),
            Color(STAR_LIGHT_BLUE)
        )
    }
    SeasonalEffect.LAVENDER_PETALS -> SeasonalPalette(
        listOf(Color(LAVENDER_LIGHT), Color(LAVENDER_MEDIUM), Color(LAVENDER_DEEP)),
        Color(LAVENDER_LIGHT)
    )
    SeasonalEffect.NONE -> SeasonalPalette(emptyList(), Color.Transparent)
}

private fun DrawScope.drawSeasonalParticle(
    particle: SeasonalParticle,
    seconds: Float,
    effect: SeasonalEffect,
    palette: SeasonalPalette,
    maxAlpha: Float
) {
    val motion = particle.motion
    val x = particle.origin.x + seconds * HORIZONTAL_DRIFT +
        sin(seconds * WIND_FREQUENCY + motion.phase) * motion.sway
    val yOffset = if (effect == SeasonalEffect.AURORA_STARS) -seconds * motion.fallSpeed else seconds * motion.fallSpeed
    val y = particle.origin.y + yOffset
    val center = Offset(x.mod(1f) * size.width, y.mod(1f) * size.height)
    val radius = particle.radius * density
    val alpha = particle.alpha * maxAlpha
    val color = palette.colors[particle.colorIndex.mod(palette.colors.size)]
    when (effect) {
        SeasonalEffect.SNOW -> {
            drawCircle(palette.halo, radius * HALO_SCALE, center, alpha = alpha * HALO_ALPHA)
            drawCircle(color, radius, center, alpha = alpha)
        }
        SeasonalEffect.AURORA_STARS -> {
            val twinkle = STAR_TWINKLE_BASE +
                ((sin(seconds * STAR_TWINKLE_SPEED + motion.phase) + 1f) / 2f) * STAR_TWINKLE_AMPLITUDE
            val starAlpha = (alpha * twinkle).coerceIn(0f, 1f)
            val ray = radius * STAR_RAY_SCALE
            val stroke = (radius * STAR_STROKE_SCALE).coerceAtLeast(1f)
            drawCircle(palette.halo, ray, center, alpha = starAlpha * HALO_ALPHA)
            drawLine(
                color = color,
                start = Offset(center.x - ray, center.y),
                end = Offset(center.x + ray, center.y),
                strokeWidth = stroke,
                alpha = starAlpha
            )
            drawLine(
                color = color,
                start = Offset(center.x, center.y - ray),
                end = Offset(center.x, center.y + ray),
                strokeWidth = stroke,
                alpha = starAlpha
            )
            drawCircle(color, radius * STAR_CORE_SCALE, center, alpha = starAlpha)
        }
        else -> {
            withTransform({ rotate((motion.rotation + seconds * motion.spin).mod(FULL_TURN), center) }) {
                drawOval(
                    color = palette.halo,
                    topLeft = Offset(center.x - radius * HALO_SCALE, center.y - radius * HALO_SCALE * PETAL_ASPECT),
                    size = Size(radius * 2f * HALO_SCALE, radius * 2f * HALO_SCALE * PETAL_ASPECT),
                    alpha = alpha * HALO_ALPHA
                )
                drawOval(
                    color = color,
                    topLeft = Offset(center.x - radius, center.y - radius * PETAL_ASPECT),
                    size = Size(radius * 2f, radius * 2f * PETAL_ASPECT),
                    alpha = alpha
                )
            }
        }
    }
}
