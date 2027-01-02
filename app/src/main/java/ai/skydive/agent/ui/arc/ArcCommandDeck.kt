package ai.skydive.agent.ui.arc

import ai.skydive.agent.core.ActiveMacroMode
import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.core.JarvisBrainMemoryDb
import ai.skydive.agent.core.JarvisMemoryFact
import ai.skydive.agent.core.MrDomzBrandConfig
import ai.skydive.agent.core.MrDomzCyberSfx
import ai.skydive.agent.core.MrDomzUtilityMacros
import ai.skydive.agent.service.McpState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ArcBlack = Color(0xFF020403)
private val ArcDim = Color(0xFF94A3B8)

private data class ArcMemory(val available: Boolean, val facts: List<JarvisMemoryFact>, val count: Int)

/** Full-screen command panel. Every control calls an existing application action. */
@Composable
fun ArcCommandDeck(state: ArcState, config: ArcConfig, onClose: () -> Unit) {
    val context = LocalContext.current
    val revision by McpState.prefsRevision.collectAsState()
    val character by McpState.jarvisCharacter.collectAsState()
    val macro by MrDomzUtilityMacros.activeMacro.collectAsState()
    val progress by McpState.taskProgress.collectAsState()
    val voice = remember(revision) { AgentPrefs.getGeminiVoiceName(context) }
    val gate = remember(revision) { AgentPrefs.getMicNoiseGateLevel(context) }
    val holo = remember(revision) { AgentPrefs.isAutoHoloHudEnabled(context) }
    val speak by McpState.speakAmplitude.collectAsState()

    var showFacts by remember { mutableStateOf(false) }
    var armedAction by remember { mutableStateOf<String?>(null) }
    var memoryRevision by remember { mutableIntStateOf(0) }
    var memory by remember { mutableStateOf<ArcMemory?>(null) }

    LaunchedEffect(memoryRevision) {
        memory = withContext(Dispatchers.IO) {
            runCatching {
                val db = JarvisBrainMemoryDb.getInstance(context)
                ArcMemory(true, db.searchFacts(limit = 20), db.factCount())
            }.getOrElse { ArcMemory(false, emptyList(), 0) }
        }
    }

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ArcBlack.copy(alpha = 0.97f))
            // Swallows taps so the screen underneath cannot be pressed by accident.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Mono(MrDomzBrandConfig.HUD_SUBTITLE, ArcGreen, 12)
                ArcChip("CLOSE", false, ArcDim) { onClose() }
            }

            ArcCore(state, config, Modifier.size(220.dp))
            Mono(state.label + (progress?.let { " · ${it.percent}%" } ?: ""), arcColor(state), 14)
            if (state == ArcState.SPEAKING) {
                Mono(
                    if (isAudioMeasured(state, speak, config.audioReactive)) "LIVE AUDIO LEVEL" else "SPEAKING ANIMATION",
                    ArcDim,
                    9
                )
            }

            ArcPanel("TELEMETRY") {
                Telemetry("NEURAL CORE", state.label)
                Telemetry("VOICE", "$voice · MIC ${gate.label.uppercase()}")
                Telemetry("MODE", if (macro == ActiveMacroMode.NONE) "NORMAL" else macro.name)
                Telemetry("COMMAND", progress?.label?.ifBlank { "Running" } ?: "None running")
                Telemetry(
                    "MEMORY DB",
                    memory?.let { if (it.available) "Online · ${it.count} facts" else "Unavailable" } ?: "Checking"
                )
                Telemetry(
                    "COMPANION",
                    AgentPrefs.JARVIS_CHARACTERS.firstOrNull { it.first == character }?.second ?: character
                )
            }

            ArcPanel("VOICE SWITCHER") {
                ChipRow {
                    MrDomzBrandConfig.DOMZ_GEMINI_VOICES.forEach { name ->
                        ArcChip(name, name.equals(voice, ignoreCase = true), ArcGreen) {
                            AgentPrefs.setGeminiVoiceName(context, name)
                            AgentPrefs.setSettingsVoiceOverrideEnabled(context, true)
                            McpState.notifyPrefsUpdated()
                            MrDomzCyberSfx.playMicOn(context)
                        }
                    }
                }
            }

            ArcPanel("MACROS") {
                ChipRow {
                    ArcChip("GAMING", macro == ActiveMacroMode.GAMING, ArcGreen) {
                        if (macro == ActiveMacroMode.GAMING) MrDomzUtilityMacros.stopMacroMode(context)
                        else MrDomzUtilityMacros.activateGamingMode(context)
                    }
                    ArcChip("STUDY 25m", macro == ActiveMacroMode.STUDY, ArcCyan) {
                        if (macro == ActiveMacroMode.STUDY) MrDomzUtilityMacros.stopMacroMode(context)
                        else MrDomzUtilityMacros.activateStudyMode(context)
                    }
                    ArcChip("X-RAY", false, ArcGreen) {
                        onClose()
                        MrDomzUtilityMacros.triggerScreenXRay(context)
                    }
                    ArcChip("WINGMAN", false, ArcAmber) {
                        onClose()
                        MrDomzUtilityMacros.triggerSmartReplyWingman(context)
                    }
                }
            }

            ArcPanel("COMPANIONS") {
                ChipRow {
                    AgentPrefs.JARVIS_CHARACTERS.forEach { (id, title, _) ->
                        ArcChip(title, id == character, ArcCyan) {
                            AgentPrefs.setJarvisCharacter(context, id)
                            McpState.setJarvisCharacter(id)
                            MrDomzCyberSfx.playCommandExec(context)
                        }
                    }
                }
            }

            ArcPanel("SQLITE MEMORY") {
                ChipRow {
                    ArcChip(if (showFacts) "HIDE FACTS" else "SHOW FACTS", showFacts, ArcGreen) {
                        showFacts = !showFacts
                        armedAction = null
                        memoryRevision++
                    }
                    ArcChip(
                        if (armedAction == "history") "TAP AGAIN TO CLEAR" else "CLEAR CHAT HISTORY",
                        armedAction == "history",
                        ArcAmber
                    ) {
                        if (armedAction == "history") {
                            armedAction = null
                            runCatching { JarvisBrainMemoryDb.getInstance(context).clearHistory() }
                                .onSuccess { McpState.appendLog("A.R.C: SQLite chat history cleared") }
                            memoryRevision++
                        } else {
                            armedAction = "history"
                        }
                    }
                }
                if (showFacts) {
                    val facts = memory?.facts.orEmpty()
                    if (facts.isEmpty()) Mono("No saved facts.", ArcDim, 10)
                    facts.forEach { fact ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Mono(fact.key, ArcCyan, 10)
                                Mono(fact.value, ArcDim, 10)
                            }
                            ArcChip(
                                if (armedAction == fact.key) "CONFIRM" else "FORGET",
                                armedAction == fact.key,
                                ArcAmber
                            ) {
                                if (armedAction == fact.key) {
                                    armedAction = null
                                    runCatching { JarvisBrainMemoryDb.getInstance(context).deleteFact(fact.key) }
                                    memoryRevision++
                                } else {
                                    armedAction = fact.key
                                }
                            }
                        }
                    }
                }
            }

            ArcPanel("HUD VISIBILITY") {
                ChipRow {
                    ArcChip(if (holo) "HOLO FRAME ON" else "HOLO FRAME OFF", holo, ArcCyan) {
                        AgentPrefs.setAutoHoloHudEnabled(context, !holo)
                        McpState.notifyPrefsUpdated()
                        MrDomzCyberSfx.playHoloToggle(context, !holo)
                    }
                    ArcChip(if (config.particles) "PARTICLES ON" else "PARTICLES OFF", config.particles, ArcGreen) {
                        AgentPrefs.setArcParticlesEnabled(context, !config.particles)
                        McpState.notifyPrefsUpdated()
                    }
                    ArcChip("DISABLE A.R.C", false, ArcAmber) {
                        AgentPrefs.setArcEnabled(context, false)
                        McpState.notifyPrefsUpdated()
                        onClose()
                    }
                }
                Mono("A.R.C can be re-enabled in Settings > Voice.", ArcDim, 9)
            }
        }
    }
}

@Composable
private fun Mono(text: String, color: Color, sizeSp: Int) {
    Text(
        text = text,
        color = color,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = sizeSp.sp
    )
}

@Composable
private fun ArcPanel(title: String, content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, ArcGreen.copy(alpha = 0.35f)), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Mono(title, ArcCyan, 10)
        content()
    }
}

@Composable
private fun Telemetry(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(0.4f)) { Mono(label, ArcDim, 10) }
        Box(Modifier.weight(0.6f)) { Mono(value, ArcGreen, 10) }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) { content() }
}

@Composable
private fun ArcChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = if (selected) 0.24f else 0.07f))
            .border(1.dp, accent.copy(alpha = if (selected) 1f else 0.45f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Mono(label, accent, 11)
    }
}
