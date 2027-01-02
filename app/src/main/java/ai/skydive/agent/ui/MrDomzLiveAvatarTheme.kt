package ai.skydive.agent.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.skydive.agent.core.ActiveMacroMode
import ai.skydive.agent.core.ActivePersona
import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.core.JarvisIdentity
import ai.skydive.agent.core.MrDomzBrandConfig
import ai.skydive.agent.core.MrDomzCyberSfx
import ai.skydive.agent.core.MrDomzLiveSpeaker
import ai.skydive.agent.core.MrDomzUtilityMacros
import ai.skydive.agent.service.McpState
import ai.skydive.agent.service.VoiceOrbState
import ai.skydive.agent.ui.arc.ArcCommandDeck
import ai.skydive.agent.ui.arc.ArcCore
import ai.skydive.agent.ui.arc.rememberArcConfig
import ai.skydive.agent.ui.arc.rememberArcState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private object MrDomzBootSession {
    @Volatile
    var playedThisLaunch: Boolean = false
}

object MrDomzThemeAdapter {
    @Composable
    fun adaptColorScheme(base: ColorScheme): ColorScheme {
        val persona by MrDomzLiveSpeaker.currentPersona.collectAsState()
        val isBoss = persona == ActivePersona.BOSS

        val targetPrimary = if (isBoss) Color(0xFF94A3B8) else base.primary
        val targetSecondary = if (isBoss) Color(0xFF64748B) else base.secondary
        val targetTertiary = if (isBoss) Color(0xFF475569) else base.tertiary
        val targetBackground = if (isBoss) Color(0xFF090B0E) else base.background
        val targetSurface = if (isBoss) Color(0xFF101318) else base.surface

        val animPrimary by animateColorAsState(targetPrimary, tween(360), label = "mrdomz_primary")
        val animSecondary by animateColorAsState(targetSecondary, tween(360), label = "mrdomz_secondary")
        val animTertiary by animateColorAsState(targetTertiary, tween(360), label = "mrdomz_tertiary")
        val animBackground by animateColorAsState(targetBackground, tween(360), label = "mrdomz_bg")
        val animSurface by animateColorAsState(targetSurface, tween(360), label = "mrdomz_surface")

        return base.copy(
            primary = animPrimary,
            secondary = animSecondary,
            tertiary = animTertiary,
            background = animBackground,
            surface = animSurface,
            outline = animPrimary.copy(alpha = 0.72f),
            primaryContainer = animPrimary.copy(alpha = 0.20f)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MrDomzLiveStageHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var showBootSplash by remember {
        mutableStateOf(!MrDomzBootSession.playedThisLaunch && AgentPrefs.isCyberBootSplashEnabled(context))
    }

    LaunchedEffect(Unit) {
        val saved = JarvisIdentity.activeMode(context).trim().lowercase()
        if (saved == "siri" || saved == "couple") {
            JarvisIdentity.setMode(context, "domz")
        }
        MrDomzLiveSpeaker.syncFromContext(context)
        if (showBootSplash) {
            MrDomzBootSession.playedThisLaunch = true
            MrDomzCyberSfx.playBootChime(context)
            delay(1750L)
            showBootSplash = false
        }
    }

    val persona by MrDomzLiveSpeaker.currentPersona.collectAsState()
    val activeMode by MrDomzLiveSpeaker.activeMode.collectAsState()
    val isSpeakingSpeaker by MrDomzLiveSpeaker.isSpeakingNow.collectAsState()
    val orbState by McpState.orbState.collectAsState()
    val micRms by McpState.micRmsDb.collectAsState()
    val speakAmp by McpState.speakAmplitude.collectAsState()
    val prefsRev by McpState.prefsRevision.collectAsState()
    val timeline by McpState.chatTimeline.collectAsState()
    val activeMacro by MrDomzUtilityMacros.activeMacro.collectAsState()
    val studySecondsLeft by MrDomzUtilityMacros.studySecondsLeft.collectAsState()

    // Auto Cyber SFX on Mic On / Mic Off transitions
    var prevOrbState by remember { mutableStateOf(orbState) }
    LaunchedEffect(orbState) {
        if (orbState == VoiceOrbState.LISTENING && prevOrbState != VoiceOrbState.LISTENING) {
            MrDomzCyberSfx.playMicOn(context)
        } else if (orbState == VoiceOrbState.IDLE && prevOrbState == VoiceOrbState.LISTENING) {
            MrDomzCyberSfx.playMicOff(context)
        }
        prevOrbState = orbState
    }

    // Voice command macro observer (Gaming / Study / X-Ray / Wingman)
    val latestUserItem = timeline.lastOrNull { it.sender == "user" }
    LaunchedEffect(latestUserItem?.id) {
        if (latestUserItem != null) {
            MrDomzUtilityMacros.handleVoiceTranscriptIfNew(context, latestUserItem.id, latestUserItem.text)
        }
    }

    // Live Pomodoro Study Timer ticker
    LaunchedEffect(activeMacro) {
        while (activeMacro == ActiveMacroMode.STUDY) {
            delay(1000L)
            MrDomzUtilityMacros.tickStudyTimer(context)
        }
    }

    val holoEnabled = remember(prefsRev) { AgentPrefs.isAutoHoloHudEnabled(context) }
    val sfxEnabled = remember(prefsRev) { AgentPrefs.isCyberSfxEnabled(context) }
    val activeVoice = remember(prefsRev) { AgentPrefs.getGeminiVoiceName(context) }
    val activeGate = remember(prefsRev) { AgentPrefs.getMicNoiseGateLevel(context) }

    val isBoss = persona == ActivePersona.BOSS || activeMode == "boss"
    val isLiveActive = isSpeakingSpeaker || orbState == VoiceOrbState.LISTENING ||
        orbState == VoiceOrbState.SPEAKING || orbState == VoiceOrbState.THINKING

    val holoGreen = Color(0xFF39FF14)
    val holoCyan = Color(0xFF00F0FF)
    val macroAmber = Color(0xFFFFB000)

    val auraColor by animateColorAsState(
        targetValue = when {
            isBoss -> Color(0xFF64748B)
            activeMacro == ActiveMacroMode.GAMING -> Color(0xFF00FF88)
            activeMacro == ActiveMacroMode.STUDY -> holoCyan
            orbState == VoiceOrbState.LISTENING -> holoCyan
            orbState == VoiceOrbState.THINKING -> macroAmber
            else -> holoGreen
        },
        animationSpec = tween(320),
        label = "stage_aura"
    )

    val infinite = rememberInfiniteTransition(label = "holo_stage")
    val pulse by infinite.animateFloat(
        initialValue = 0.42f,
        targetValue = if (isLiveActive) 1.0f else 0.74f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isLiveActive) 560 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "holo_pulse"
    )
    val scanY by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "holo_scan"
    )

    val arcConfig = rememberArcConfig(context)
    val arcState = rememberArcState()
    var showDeck by remember { mutableStateOf(false) }

    var expanded by remember { mutableStateOf(false) }
    var minimized by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val liveEnergy = maxOf(micRms, speakAmp).coerceIn(0f, 1f)
    val liveSubtitle = when (activeMacro) {
        ActiveMacroMode.STUDY -> "STUDY · ${MrDomzUtilityMacros.formatTimer(studySecondsLeft)}"
        ActiveMacroMode.GAMING -> "GAMING · STRICT MIC"
        ActiveMacroMode.NONE -> MrDomzBrandConfig.resolveLiveSubtitle(
            orbStateName = orbState.name,
            personaName = "DOMZ",
            coupleMode = false
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        content()

        // ---------------------------------------------------------------
        // VISIBLE MATRIX CYBER-HOLO HUD FRAME (100% Touch Pass-Through)
        // ---------------------------------------------------------------
        if (holoEnabled && !isBoss) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (arcConfig.enabled) arcConfig.opacity else 1f)
            ) {
                val w = size.width
                val h = size.height
                val inset = 14.dp.toPx()
                val cornerLen = 28.dp.toPx()
                val bracketStroke = (if (isLiveActive) 2.6.dp else 1.8.dp).toPx()

                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            auraColor.copy(alpha = 0.14f * pulse),
                            Color.Transparent,
                            Color.Transparent,
                            holoCyan.copy(alpha = 0.10f * pulse)
                        )
                    )
                )

                val beamY = h * scanY
                if (!(arcConfig.enabled && arcConfig.reducedMotion)) drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            auraColor.copy(alpha = 0.34f),
                            holoCyan.copy(alpha = 0.48f),
                            auraColor.copy(alpha = 0.34f),
                            Color.Transparent
                        )
                    ),
                    start = Offset(inset, beamY),
                    end = Offset(w - inset, beamY),
                    strokeWidth = 2.dp.toPx()
                )

                drawRect(
                    color = auraColor.copy(alpha = 0.24f * pulse),
                    topLeft = Offset(inset, inset),
                    size = Size(w - inset * 2f, h - inset * 2f),
                    style = Stroke(width = 1.dp.toPx())
                )

                val bColor = auraColor.copy(alpha = 0.90f * pulse)
                drawLine(bColor, Offset(inset, inset), Offset(inset + cornerLen, inset), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(inset, inset), Offset(inset, inset + cornerLen), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(w - inset, inset), Offset(w - inset - cornerLen, inset), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(w - inset, inset), Offset(w - inset, inset + cornerLen), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(inset, h - inset), Offset(inset + cornerLen, h - inset), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(inset, h - inset), Offset(inset, h - inset - cornerLen), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(w - inset, h - inset), Offset(w - inset - cornerLen, h - inset), bracketStroke, StrokeCap.Square)
                drawLine(bColor, Offset(w - inset, h - inset), Offset(w - inset, h - inset - cornerLen), bracketStroke, StrokeCap.Square)

                val railStartY = h * 0.34f
                val tickGap = 11.dp.toPx()
                for (i in 0 until 8) {
                    val ty = railStartY + i * tickGap
                    val activeTick = (i / 8f) <= (0.25f + liveEnergy * 0.75f)
                    val tLen = if (activeTick) 9.dp.toPx() else 4.dp.toPx()
                    val tColor = if (activeTick) holoCyan.copy(alpha = 0.70f * pulse) else auraColor.copy(alpha = 0.25f)
                    drawLine(tColor, Offset(inset, ty), Offset(inset + tLen, ty), 1.6.dp.toPx())
                    drawLine(tColor, Offset(w - inset, ty), Offset(w - inset - tLen, ty), 1.6.dp.toPx())
                }
            }

            // Top-Center Slim Holo Telemetry Strip (tap stops active Study/Gaming timer)
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = Color(0xCC030B06),
                border = BorderStroke(1.dp, auraColor.copy(alpha = 0.65f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 4.dp)
                    .clickable(enabled = activeMacro != ActiveMacroMode.NONE) {
                        MrDomzUtilityMacros.stopMacroMode(context)
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(auraColor.copy(alpha = pulse), CircleShape)
                    )
                    Text(
                        text = liveSubtitle,
                        color = auraColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "· ${activeVoice.uppercase()} · ${activeGate.label.uppercase()}",
                        color = holoCyan.copy(alpha = 0.88f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Text(
                text = "HOLO v5.0 // ${MrDomzBrandConfig.BRAND_NAME.uppercase()}",
                color = auraColor.copy(alpha = 0.48f),
                fontFamily = FontFamily.Monospace,
                fontSize = 8.sp,
                letterSpacing = 1.2.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 18.dp, bottom = 6.dp)
            )
        }

        // ---------------------------------------------------------------
        // DRAGGABLE MRDOMZ AVATAR & FLOATING QUICK-BAR MACROS
        // ---------------------------------------------------------------
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 52.dp, end = 12.dp)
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
                        .size(34.dp)
                        .clickable {
                            MrDomzCyberSfx.playHoloToggle(context, true)
                            minimized = false
                            expanded = true
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (isBoss) "B" else "D",
                            color = if (isBoss) Color(0xFF94A3B8) else auraColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            } else {
                // Neural Core rings wrap the existing avatar button (draw-only, no touch input)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(if (arcConfig.enabled) 104.dp else 62.dp)
                ) {
                    if (arcConfig.enabled) {
                        ArcCore(
                            state = arcState,
                            config = arcConfig,
                            modifier = Modifier.fillMaxSize(),
                            animate = !showDeck
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color(0xF0030A05),
                        border = BorderStroke(
                            width = if (isLiveActive) 2.2.dp else 1.5.dp,
                            color = auraColor.copy(alpha = 0.92f)
                        ),
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onDoubleClick = if (arcConfig.enabled && arcConfig.deckGesture) {
                                    {
                                        MrDomzCyberSfx.playHoloToggle(context, true)
                                        expanded = false
                                        showDeck = true
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    MrDomzCyberSfx.playHoloToggle(context, !expanded)
                                    expanded = !expanded
                                }
                            )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            DomzMatrixRobotAvatar(
                                isSpeaking = isLiveActive,
                                modifier = Modifier.size(54.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color(0xE6050807),
                    border = BorderStroke(1.dp, auraColor.copy(alpha = 0.70f)),
                    modifier = Modifier.clickable {
                        MrDomzCyberSfx.playHoloToggle(context, !expanded)
                        expanded = !expanded
                    }
                ) {
                    Text(
                        text = if (holoEnabled) "MRDOMZ HOLO" else "MRDOMZ",
                        color = auraColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF5070B09),
                    border = BorderStroke(1.2.dp, auraColor.copy(alpha = 0.78f)),
                    shadowElevation = 14.dp,
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Row 1: Personas (Siri/Couple parked for Update V2)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquadModeChip(
                                label = "DOMZ",
                                selected = !isBoss,
                                accent = holoGreen
                            ) {
                                MrDomzCyberSfx.playCommandExec(context)
                                JarvisIdentity.setMode(context, "domz")
                                expanded = false
                            }
                            SquadModeChip(
                                label = "BOSS",
                                selected = isBoss,
                                accent = Color(0xFF94A3B8)
                            ) {
                                MrDomzCyberSfx.playMicOff(context)
                                JarvisIdentity.setMode(context, "boss")
                                expanded = false
                            }
                            UnderDevChip(label = "SIRI · V2") {
                                MrDomzCyberSfx.playLocked(context)
                                Toast.makeText(
                                    context,
                                    "Siri Mode unlocks in Update V2!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }

                        // Row 2: Crazy Utility Quick-Bar Macros
                        Text(
                            text = "QUICK MACROS",
                            color = holoCyan.copy(alpha = 0.85f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquadModeChip(
                                label = if (activeMacro == ActiveMacroMode.GAMING) "GAMING ON" else "GAMING",
                                selected = activeMacro == ActiveMacroMode.GAMING,
                                accent = Color(0xFF00FF88)
                            ) {
                                if (activeMacro == ActiveMacroMode.GAMING) {
                                    MrDomzUtilityMacros.stopMacroMode(context)
                                } else {
                                    MrDomzUtilityMacros.activateGamingMode(context)
                                }
                                expanded = false
                            }
                            SquadModeChip(
                                label = if (activeMacro == ActiveMacroMode.STUDY) "STUDY ON" else "STUDY 25m",
                                selected = activeMacro == ActiveMacroMode.STUDY,
                                accent = holoCyan
                            ) {
                                if (activeMacro == ActiveMacroMode.STUDY) {
                                    MrDomzUtilityMacros.stopMacroMode(context)
                                } else {
                                    MrDomzUtilityMacros.activateStudyMode(context)
                                }
                                expanded = false
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SquadModeChip(
                                label = "X-RAY",
                                selected = false,
                                accent = holoGreen
                            ) {
                                MrDomzUtilityMacros.triggerScreenXRay(context)
                                expanded = false
                            }
                            SquadModeChip(
                                label = "WINGMAN",
                                selected = false,
                                accent = macroAmber
                            ) {
                                MrDomzUtilityMacros.triggerSmartReplyWingman(context)
                                expanded = false
                            }
                        }

                        if (arcConfig.enabled) {
                            SquadModeChip(label = "A.R.C DECK", selected = false, accent = holoCyan) {
                                MrDomzCyberSfx.playCommandExec(context)
                                expanded = false
                                showDeck = true
                            }
                        }

                        // Row 3: Holo + SFX + Hide
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ToggleMiniPill(
                                label = if (holoEnabled) "HOLO ON" else "HOLO OFF",
                                active = holoEnabled,
                                accent = holoCyan
                            ) {
                                val next = !holoEnabled
                                AgentPrefs.setAutoHoloHudEnabled(context, next)
                                McpState.notifyPrefsUpdated()
                                MrDomzCyberSfx.playHoloToggle(context, next)
                            }
                            ToggleMiniPill(
                                label = if (sfxEnabled) "SFX ON" else "SFX OFF",
                                active = sfxEnabled,
                                accent = holoGreen
                            ) {
                                val next = !sfxEnabled
                                AgentPrefs.setCyberSfxEnabled(context, next)
                                McpState.notifyPrefsUpdated()
                                if (next) MrDomzCyberSfx.playCommandExec(context)
                            }
                            Text(
                                text = "HIDE",
                                color = Color(0xFF94A3B8),
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF1E293B))
                                    .clickable {
                                        minimized = true
                                        expanded = false
                                    }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
        }

        if (showDeck && arcConfig.enabled) {
            ArcCommandDeck(state = arcState, config = arcConfig, onClose = { showDeck = false })
        }

        // ---------------------------------------------------------------
        // DRAVENFR CYBER BOOT SPLASH OVERLAY (Plays once on launch)
        // ---------------------------------------------------------------
        AnimatedVisibility(
            visible = showBootSplash,
            exit = fadeOut(animationSpec = tween(380))
        ) {
            DravenFrCyberBootSplash(
                onSkip = { showBootSplash = false }
            )
        }
    }
}

@Composable
private fun DravenFrCyberBootSplash(onSkip: () -> Unit) {
    val neon = Color(0xFF39FF14)
    val cyan = Color(0xFF00F0FF)
    val inf = rememberInfiniteTransition(label = "boot_splash")
    val sweep by inf.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "boot_sweep"
    )
    val ringPulse by inf.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "boot_ring"
    )

    var stepIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(320L); stepIndex = 1
        delay(380L); stepIndex = 2
        delay(420L); stepIndex = 3
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF020403))
            .clickable { onSkip() }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val gridStep = 36.dp.toPx()
            var x = 0f
            while (x <= w) {
                drawLine(neon.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, h), 1f)
                x += gridStep
            }
            var y = 0f
            while (y <= h) {
                drawLine(neon.copy(alpha = 0.08f), Offset(0f, y), Offset(w, y), 1f)
                y += gridStep
            }
            val beamY = h * sweep
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, neon.copy(alpha = 0.6f), cyan, neon.copy(alpha = 0.6f), Color.Transparent)
                ),
                start = Offset(0f, beamY),
                end = Offset(w, beamY),
                strokeWidth = 3.dp.toPx()
            )
            drawCircle(
                color = neon.copy(alpha = 0.25f),
                radius = 108.dp.toPx() * ringPulse,
                center = Offset(w * 0.5f, h * 0.44f),
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = cyan.copy(alpha = 0.35f),
                radius = 84.dp.toPx() / ringPulse,
                center = Offset(w * 0.5f, h * 0.44f),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(28.dp)
        ) {
            DomzMatrixRobotAvatar(
                isSpeaking = true,
                modifier = Modifier.size(116.dp)
            )
            Text(
                text = "MRDOMZ",
                color = neon,
                fontFamily = FontFamily.Monospace,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 6.sp
            )
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = Color(0xFF07170C),
                border = BorderStroke(1.dp, cyan.copy(alpha = 0.7f))
            ) {
                Text(
                    text = "NEURAL CORE · DRAVENFR",
                    color = cyan,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            val bootLines = listOf(
                "> BOOTING DRAVENFR OS v5.0...",
                "> LINKING MIC NOISE SHIELD [OK]",
                "> ENGAGING CYBER-HOLO HUD [OK]",
                "> MRDOMZ ONLINE // READY"
            )
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(0.82f)
            ) {
                bootLines.take(stepIndex + 1).forEachIndexed { idx, line ->
                    Text(
                        text = line,
                        color = if (idx == bootLines.lastIndex) neon else Color(0xFF86EFAC),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = if (idx == bootLines.lastIndex) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleMiniPill(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else Color(0xFF151C22))
            .border(1.dp, if (active) accent else Color(0xFF2D3842), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = if (active) accent else Color(0xFF94A3B8),
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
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
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun UnderDevChip(
    label: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF18141E))
            .border(
                width = 1.dp,
                color = Color(0xFFFFB000).copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 5.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = "Under Development",
            tint = Color(0xFFFFB000),
            modifier = Modifier.size(10.dp)
        )
        Text(
            text = label,
            color = Color(0xFFFFD166),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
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
    DomzMatrixRobotAvatar(isSpeaking = isSpeaking, modifier = modifier)
}
