package ai.skydive.agent.ui.arc

import ai.skydive.agent.service.McpState
import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.isActive

internal val ArcGreen = Color(0xFF39FF14)
internal val ArcCyan = Color(0xFF00F0FF)
internal val ArcAmber = Color(0xFFFFB000)

internal fun arcColor(state: ArcState): Color = when (state) {
    ArcState.IDLE, ArcState.SPEAKING, ArcState.EXECUTING -> ArcGreen
    ArcState.LISTENING, ArcState.PROCESSING -> ArcCyan
    ArcState.ALERT -> ArcAmber
}

private fun arcSpeed(state: ArcState): Float = when (state) {
    ArcState.IDLE -> 12f
    ArcState.LISTENING -> 28f
    ArcState.SPEAKING -> 36f
    ArcState.EXECUTING -> 90f
    ArcState.PROCESSING -> 130f
    ArcState.ALERT -> 48f
}

private const val AUDIO_BARS = 48
private const val PARTICLES = 18

/** Seconds clock that runs only while visible, started and allowed by system animation settings. */
@Composable
private fun rememberArcClock(running: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(running, owner) {
        if (!running) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!ValueAnimator.areAnimatorsEnabled()) return@repeatOnLifecycle
            var last = 0L
            while (isActive) {
                withFrameNanos { now ->
                    if (last != 0L) {
                        time.floatValue = (time.floatValue + (now - last) / 1_000_000_000f) % 360f
                    }
                    last = now
                }
            }
        }
    }
    return time
}

/**
 * The Neural Core. Draw-only (no pointer input), so touches pass through to whatever sits
 * above or below it. Animation values are read in the draw phase to avoid recomposition.
 */
@Composable
fun ArcCore(
    state: ArcState,
    config: ArcConfig,
    modifier: Modifier = Modifier,
    animate: Boolean = true
) {
    val mic by McpState.micRmsDb.collectAsState()
    val speak by McpState.speakAmplitude.collectAsState()
    val measured = isAudioMeasured(state, speak, config.audioReactive)
    val level = animateFloatAsState(
        targetValue = arcAudioLevel(state, mic, speak, config.audioReactive),
        animationSpec = tween(90),
        label = "arc_level"
    )
    val clock = rememberArcClock(animate && config.dynamicCore && !config.reducedMotion)
    val color = arcColor(state)

    Box(
        modifier = modifier.drawWithCache {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            val thin = Stroke(width = 1.dp.toPx())
            val mid = Stroke(width = 2.dp.toPx())
            val thick = Stroke(width = 3.dp.toPx())
            val glow = Brush.radialGradient(
                listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.12f), Color.Transparent),
                center = c,
                radius = r * 0.7f
            )
            val barWidth = 1.5.dp.toPx()
            val dot = 1.2.dp.toPx()
            val cosines = FloatArray(AUDIO_BARS) { cos(it * 2.0 * PI / AUDIO_BARS).toFloat() }
            val sines = FloatArray(AUDIO_BARS) { sin(it * 2.0 * PI / AUDIO_BARS).toFloat() }

            fun arcAt(scope: androidx.compose.ui.graphics.drawscope.DrawScope, radius: Float, start: Float, sweep: Float, alpha: Float, stroke: Stroke, tint: Color) {
                scope.drawArc(
                    color = tint,
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(c.x - radius, c.y - radius),
                    size = Size(radius * 2f, radius * 2f),
                    alpha = alpha,
                    style = stroke
                )
            }

            onDrawBehind {
                val t = clock.floatValue
                val op = config.opacity
                val speed = arcSpeed(state)
                val pulse = if (state == ArcState.ALERT) {
                    0.55f + 0.45f * abs(sin(t * 5f))
                } else {
                    0.80f + 0.20f * sin(t * 2f)
                }
                val amp = level.value

                // Central energy orb
                drawCircle(brush = glow, radius = r * 0.7f, center = c, alpha = (pulse * op).coerceIn(0f, 1f))
                drawCircle(color = color, radius = r * (0.16f + 0.08f * amp), center = c, alpha = 0.85f * pulse * op)

                // Three independently animated concentric rings
                val a = t * speed
                for (i in 0 until 3) {
                    arcAt(this, r * 0.38f, a + i * 120f, 80f, 0.9f * op, mid, color)
                }
                for (i in 0 until 6) {
                    arcAt(this, r * 0.52f, -a * 0.7f + i * 60f, 34f, 0.65f * op, thin, ArcCyan)
                }
                arcAt(this, r * 0.64f, a * 0.4f, 210f, 0.75f * op, thick, color)
                arcAt(this, r * 0.64f, a * 0.4f + 235f, 90f, 0.35f * op, thin, color)

                if (state == ArcState.EXECUTING) {
                    arcAt(this, r * 0.72f, (t * 220f) % 360f, 60f, op, thick, ArcCyan)
                }

                // Audio ring: per-bar variation only when driven by a measured level
                for (i in 0 until AUDIO_BARS) {
                    val extra = when {
                        measured -> amp * (0.35f + 0.65f * abs(sin(i * 1.7f + t * 6f)))
                        state == ArcState.SPEAKING -> 0.25f + 0.20f * sin(t * 4f)
                        else -> 0f
                    }
                    val inner = r * 0.76f
                    val outer = r * (0.79f + 0.19f * extra)
                    drawLine(
                        color = color,
                        start = Offset(c.x + cosines[i] * inner, c.y + sines[i] * inner),
                        end = Offset(c.x + cosines[i] * outer, c.y + sines[i] * outer),
                        strokeWidth = barWidth,
                        alpha = (0.30f + 0.60f * extra).coerceIn(0f, 1f) * op
                    )
                }

                if (config.particles) {
                    for (i in 0 until PARTICLES) {
                        val angle = i * 2.399f + t * (0.15f + (i % 4) * 0.07f)
                        val radius = r * (0.28f + (i % 7) * 0.065f)
                        drawCircle(
                            color = ArcCyan,
                            radius = dot,
                            center = Offset(c.x + cos(angle) * radius, c.y + sin(angle) * radius),
                            alpha = (0.25f + 0.35f * abs(sin(t + i))) * op
                        )
                    }
                }

                // Technical corner markers
                val len = r * 0.18f
                val w = 1.5.dp.toPx()
                val left = c.x - r
                val right = c.x + r
                val top = c.y - r
                val bottom = c.y + r
                val m = 0.8f * op
                drawLine(color, Offset(left, top), Offset(left + len, top), w, alpha = m)
                drawLine(color, Offset(left, top), Offset(left, top + len), w, alpha = m)
                drawLine(color, Offset(right, top), Offset(right - len, top), w, alpha = m)
                drawLine(color, Offset(right, top), Offset(right, top + len), w, alpha = m)
                drawLine(color, Offset(left, bottom), Offset(left + len, bottom), w, alpha = m)
                drawLine(color, Offset(left, bottom), Offset(left, bottom - len), w, alpha = m)
                drawLine(color, Offset(right, bottom), Offset(right - len, bottom), w, alpha = m)
                drawLine(color, Offset(right, bottom), Offset(right, bottom - len), w, alpha = m)
            }
        }
    )
}
