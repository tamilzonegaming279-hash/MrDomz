package ai.skydive.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.skydive.agent.core.ActivePersona
import ai.skydive.agent.core.JarvisIdentity
import ai.skydive.agent.core.MrDomzLiveSpeaker
import kotlin.math.roundToInt

object MrDomzThemeAdapter {
    @Composable
    fun adaptColorScheme(base: ColorScheme): ColorScheme {
        val persona by MrDomzLiveSpeaker.currentPersona.collectAsState()
        val isSiri = persona == ActivePersona.SIRI
        val isBoss = persona == ActivePersona.BOSS

        val targetPrimary = when {
            isSiri -> Color(0xFFFF2E93)
            isBoss -> Color(0xFF94A3B8)
            else -> base.primary
        }
        val targetSecondary = when {
            isSiri -> Color(0xFFFF79C6)
            isBoss -> Color(0xFF64748B)
            else -> base.secondary
        }
        val targetTertiary = when {
            isSiri -> Color(0xFFD946EF)
            isBoss -> Color(0xFF475569)
            else -> base.tertiary
        }
        val targetBackground = when {
            isSiri -> Color(0xFF0A0208)
            isBoss -> Color(0xFF090B0E)
            else -> base.background
        }
        val targetSurface = when {
            isSiri -> Color(0xFF140510)
            isBoss -> Color(0xFF101318)
            else -> base.surface
        }

        val animPrimary by animateColorAsState(targetPrimary, tween(420), label = "mrdomz_primary")
        val animSecondary by animateColorAsState(targetSecondary, tween(420), label = "mrdomz_secondary")
        val animTertiary by animateColorAsState(targetTertiary, tween(420), label = "mrdomz_tertiary")
        val animBackground by animateColorAsState(targetBackground, tween(420), label = "mrdomz_bg")
        val animSurface by animateColorAsState(targetSurface, tween(420), label = "mrdomz_surface")

        return base.copy(
            primary = animPrimary,
            secondary = animSecondary,
            tertiary = animTertiary,
            background = animBackground,
            surface = animSurface,
            outline = animPrimary.copy(alpha = 0.72f),
            primaryContainer = animPrimary.copy(alpha = 0.20f),
            onPrimaryContainer = if (isSiri) Color(0xFFFFD8EE) else base.onPrimaryContainer
        )
    }
}

@Composable
fun MrDomzLiveStageHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        MrDomzLiveSpeaker.syncFromContext(context)
    }

    val persona by MrDomzLiveSpeaker.currentPersona.collectAsState()
    val activeMode by MrDomzLiveSpeaker.activeMode.collectAsState()
    val isSpeaking by MrDomzLiveSpeaker.isSpeakingNow.collectAsState()
    val isRoasting by MrDomzLiveSpeaker.isRoasting.collectAsState()

    val isSiri = persona == ActivePersona.SIRI
    val isBoss = persona == ActivePersona.BOSS

    val auraColor by animateColorAsState(
        targetValue = when {
            isSiri -> Color(0xFFFF2E93)
            isBoss -> Color.Transparent
            else -> Color(0xFF39FF14)
        },
        animationSpec = tween(420),
        label = "stage_aura"
    )

    val infinite = rememberInfiniteTransition(label = "stage_pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = if (isSpeaking) 0.95f else 0.58f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isSpeaking) 520 else 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_val"
    )

    var expanded by remember { mutableStateOf(false) }
    var minimized by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(modifier = Modifier.fillMaxSize()) {
        content()

        if (!isBoss) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = if (isSpeaking) 10f else 5f
                if (isSiri) {
                    drawRect(color = Color(0xFF2B041B).copy(alpha = 0.16f))
                }
                drawRect(
                    color = auraColor.copy(alpha = pulse * 0.65f),
                    style = Stroke(width = strokePx)
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            auraColor.copy(alpha = pulse * 0.16f),
                            Color.Transparent,
                            Color.Transparent,
                            auraColor.copy(alpha = pulse * 0.14f)
                        )
                    )
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 54.dp, end = 10.dp)
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX += dragAmount.x
                        offsetY += dragAmount.y
                    }
                }
        ) {
            if (minimized || isBoss) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xDD060A08),
                    border = BorderStroke(
                        1.5.dp,
                        if (isBoss) Color(0xFF64748B) else auraColor.copy(alpha = 0.85f)
                    ),
                    modifier = Modifier
                        .size(32.dp)
                        .clickable {
                            minimized = false
                            expanded = true
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isBoss) "B" else if (isSiri) "S" else "D",
                            color = if (isBoss) Color(0xFF94A3B8) else auraColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            } else {
                Surface(
                    shape = CircleShape,
                    color = if (isSiri) Color(0xF014040E) else Color(0xF0030A05),
                    border = BorderStroke(
                        width = if (isSpeaking) 2.2.dp else 1.5.dp,
                        color = auraColor.copy(alpha = 0.9f)
                    ),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .size(66.dp)
                        .clickable { expanded = !expanded }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (isSiri) {
                            SiriCyberCatAvatar(
                                isSpeaking = isSpeaking,
                                isRoasting = isRoasting,
                                modifier = Modifier.size(58.dp)
                            )
                        } else {
                            DomzMatrixRobotAvatar(
                                isSpeaking = isSpeaking,
                                modifier = Modifier.size(58.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color(0xE6050807),
                    border = BorderStroke(1.dp, auraColor.copy(alpha = 0.65f)),
                    modifier = Modifier.clickable { expanded = !expanded }
                ) {
                    Text(
                        text = when {
                            isSiri && isRoasting -> "SIRI ROAST"
                            isSiri -> "SIRI"
                            activeMode == "couple" -> "DOMZ x SIRI"
                            else -> "MRDOMZ"
                        },
                        color = auraColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF2080A0C),
                    border = BorderStroke(1.2.dp, (if (isBoss) Color(0xFF64748B) else auraColor).copy(alpha = 0.75f)),
                    shadowElevation = 12.dp,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquadModeChip(
                                label = "DOMZ",
                                selected = activeMode == "domz",
                                accent = Color(0xFF39FF14)
                            ) {
                                JarvisIdentity.setMode(context, "domz")
                                expanded = false
                            }
                            SquadModeChip(
                                label = "SIRI",
                                selected = activeMode == "siri",
                                accent = Color(0xFFFF2E93)
                            ) {
                                JarvisIdentity.setMode(context, "siri")
                                JarvisIdentity.bumpBondXp(context, 1)
                                expanded = false
                            }
                            SquadModeChip(
                                label = "COUPLE",
                                selected = activeMode == "couple",
                                accent = Color(0xFFD946EF)
                            ) {
                                JarvisIdentity.setMode(context, "couple")
                                JarvisIdentity.bumpBondXp(context, 2)
                                expanded = false
                            }
                            SquadModeChip(
                                label = "BOSS",
                                selected = activeMode == "boss",
                                accent = Color(0xFF94A3B8)
                            ) {
                                JarvisIdentity.setMode(context, "boss")
                                expanded = false
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val xp = JarvisIdentity.bondXp(context)
                            Text(
                                text = JarvisIdentity.bondRank(xp),
                                color = Color(0xFFCBD5E1),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "HIDE",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1E293B))
                                    .clickable {
                                        minimized = true
                                        expanded = false
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SquadModeChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.25f) else Color(0xFF11161A))
            .border(
                width = 1.dp,
                color = if (selected) accent else Color(0xFF28323B),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color(0xFF94A3B8),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
fun DomzMatrixRobotAvatar(
    isSpeaking: Boolean,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "domz_anim")
    val bob by inf.animateFloat(
        initialValue = -2.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "domz_bob"
    )
    val talkPulse by inf.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(280),
            repeatMode = RepeatMode.Reverse
        ),
        label = "domz_talk"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dy = bob
        val neon = Color(0xFF39FF14)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(neon.copy(alpha = if (isSpeaking) 0.35f else 0.16f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.45f),
                radius = w * 0.52f
            ),
            radius = w * 0.52f,
            center = Offset(w * 0.5f, h * 0.45f)
        )

        drawOval(
            color = neon.copy(alpha = 0.9f),
            topLeft = Offset(w * 0.32f, h * 0.85f),
            size = Size(w * 0.36f, h * 0.08f),
            style = Stroke(width = 3.2f)
        )

        val leftHorn = Path().apply {
            moveTo(w * 0.24f, h * 0.27f + dy)
            lineTo(w * 0.20f, h * 0.09f + dy)
            lineTo(w * 0.31f, h * 0.22f + dy)
            close()
        }
        val rightHorn = Path().apply {
            moveTo(w * 0.76f, h * 0.27f + dy)
            lineTo(w * 0.80f, h * 0.09f + dy)
            lineTo(w * 0.69f, h * 0.22f + dy)
            close()
        }
        drawPath(leftHorn, color = Color(0xFFE8FFF0))
        drawPath(rightHorn, color = Color(0xFFE8FFF0))

        drawRoundRect(
            color = Color(0xFFE6F4EC),
            topLeft = Offset(w * 0.31f, h * 0.60f + dy),
            size = Size(w * 0.38f, h * 0.19f),
            cornerRadius = CornerRadius(12f, 12f)
        )
        drawCircle(
            color = neon,
            radius = w * 0.055f,
            center = Offset(w * 0.50f, h * 0.695f + dy)
        )

        drawRoundRect(
            color = Color(0xFF141D26),
            topLeft = Offset(w * 0.20f, h * 0.20f + dy),
            size = Size(w * 0.60f, h * 0.39f),
            cornerRadius = CornerRadius(18f, 18f)
        )
        drawRoundRect(
            color = Color(0xFF020504),
            topLeft = Offset(w * 0.25f, h * 0.25f + dy),
            size = Size(w * 0.50f, h * 0.29f),
            cornerRadius = CornerRadius(13f, 13f)
        )
        drawRoundRect(
            color = Color(0xFFE2FBE9),
            topLeft = Offset(w * 0.25f, h * 0.25f + dy),
            size = Size(w * 0.50f, h * 0.29f),
            cornerRadius = CornerRadius(13f, 13f),
            style = Stroke(width = 2.4f)
        )

        drawOval(
            color = neon,
            topLeft = Offset(w * 0.34f, h * 0.34f + dy),
            size = Size(w * 0.11f, h * 0.068f)
        )
        drawOval(
            color = neon,
            topLeft = Offset(w * 0.55f, h * 0.34f + dy),
            size = Size(w * 0.11f, h * 0.068f)
        )

        val mouthH = if (isSpeaking) h * 0.065f * talkPulse else h * 0.045f
        drawArc(
            color = neon,
            startAngle = 15f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(w * 0.43f, h * 0.415f + dy),
            size = Size(w * 0.14f, mouthH),
            style = Stroke(width = 3.2f, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun SiriCyberCatAvatar(
    isSpeaking: Boolean,
    isRoasting: Boolean,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "siri_anim")
    val bob by inf.animateFloat(
        initialValue = -2.8f,
        targetValue = 2.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "siri_bob"
    )
    val talkPulse by inf.animateFloat(
        initialValue = 0.65f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(250),
            repeatMode = RepeatMode.Reverse
        ),
        label = "siri_talk"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dy = bob
        val pink = Color(0xFFFF2E93)
        val softPink = Color(0xFFFF9BD2)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(pink.copy(alpha = if (isSpeaking) 0.42f else 0.22f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.45f),
                radius = w * 0.54f
            ),
            radius = w * 0.54f,
            center = Offset(w * 0.5f, h * 0.45f)
        )

        drawOval(
            color = pink.copy(alpha = 0.92f),
            topLeft = Offset(w * 0.32f, h * 0.85f),
            size = Size(w * 0.36f, h * 0.08f),
            style = Stroke(width = 3.2f)
        )

        val leftEar = Path().apply {
            moveTo(w * 0.22f, h * 0.28f + dy)
            lineTo(w * 0.23f, h * 0.08f + dy)
            lineTo(w * 0.40f, h * 0.21f + dy)
            close()
        }
        val leftEarInner = Path().apply {
            moveTo(w * 0.25f, h * 0.25f + dy)
            lineTo(w * 0.26f, h * 0.13f + dy)
            lineTo(w * 0.36f, h * 0.21f + dy)
            close()
        }
        val rightEar = Path().apply {
            moveTo(w * 0.78f, h * 0.28f + dy)
            lineTo(w * 0.77f, h * 0.08f + dy)
            lineTo(w * 0.60f, h * 0.21f + dy)
            close()
        }
        val rightEarInner = Path().apply {
            moveTo(w * 0.75f, h * 0.25f + dy)
            lineTo(w * 0.74f, h * 0.13f + dy)
            lineTo(w * 0.64f, h * 0.21f + dy)
            close()
        }
        drawPath(leftEar, color = Color(0xFFFFF0F7))
        drawPath(leftEarInner, color = pink)
        drawPath(rightEar, color = Color(0xFFFFF0F7))
        drawPath(rightEarInner, color = pink)

        drawRoundRect(
            color = Color(0xFFFDF2F8),
            topLeft = Offset(w * 0.31f, h * 0.60f + dy),
            size = Size(w * 0.38f, h * 0.19f),
            cornerRadius = CornerRadius(12f, 12f)
        )
        val hx = w * 0.50f
        val hy = h * 0.695f + dy
        val hr = w * 0.068f
        val heart = Path().apply {
            moveTo(hx, hy + hr * 0.95f)
            cubicTo(hx - hr * 1.4f, hy + hr * 0.1f, hx - hr * 1.1f, hy - hr * 1.0f, hx, hy - hr * 0.3f)
            cubicTo(hx + hr * 1.1f, hy - hr * 1.0f, hx + hr * 1.4f, hy + hr * 0.1f, hx, hy + hr * 0.95f)
            close()
        }
        drawPath(heart, color = pink)

        drawRoundRect(
            color = Color(0xFF1A1424),
            topLeft = Offset(w * 0.20f, h * 0.20f + dy),
            size = Size(w * 0.60f, h * 0.39f),
            cornerRadius = CornerRadius(18f, 18f)
        )
        drawRoundRect(
            color = Color(0xFF070206),
            topLeft = Offset(w * 0.25f, h * 0.25f + dy),
            size = Size(w * 0.50f, h * 0.29f),
            cornerRadius = CornerRadius(13f, 13f)
        )
        drawRoundRect(
            color = Color(0xFFFFE4F2),
            topLeft = Offset(w * 0.25f, h * 0.25f + dy),
            size = Size(w * 0.50f, h * 0.29f),
            cornerRadius = CornerRadius(13f, 13f),
            style = Stroke(width = 2.4f)
        )

        if (isRoasting) {
            drawArc(
                color = softPink,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.33f, h * 0.33f + dy),
                size = Size(w * 0.12f, h * 0.08f)
            )
            drawArc(
                color = softPink,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.55f, h * 0.33f + dy),
                size = Size(w * 0.12f, h * 0.08f)
            )
            drawArc(
                color = pink,
                startAngle = 10f,
                sweepAngle = 125f,
                useCenter = false,
                topLeft = Offset(w * 0.44f, h * 0.415f + dy),
                size = Size(w * 0.14f, h * 0.055f),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
            )
        } else {
            drawOval(
                color = softPink,
                topLeft = Offset(w * 0.33f, h * 0.34f + dy),
                size = Size(w * 0.12f, h * 0.072f)
            )
            drawOval(
                color = softPink,
                topLeft = Offset(w * 0.55f, h * 0.34f + dy),
                size = Size(w * 0.12f, h * 0.072f)
            )
            drawLine(
                color = pink,
                start = Offset(w * 0.34f, h * 0.355f + dy),
                end = Offset(w * 0.30f, h * 0.335f + dy),
                strokeWidth = 2.6f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = pink,
                start = Offset(w * 0.66f, h * 0.355f + dy),
                end = Offset(w * 0.70f, h * 0.335f + dy),
                strokeWidth = 2.6f,
                cap = StrokeCap.Round
            )
            val mouthH = if (isSpeaking) h * 0.07f * talkPulse else h * 0.048f
            drawArc(
                color = pink,
                startAngle = 15f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(w * 0.43f, h * 0.415f + dy),
                size = Size(w * 0.14f, mouthH),
                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
            )
        }
    }
}
