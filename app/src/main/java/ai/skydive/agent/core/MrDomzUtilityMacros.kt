package ai.skydive.agent.core

import android.content.Context
import android.widget.Toast
import ai.skydive.agent.BuildConfig
import ai.skydive.agent.service.McpState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ActiveMacroMode(val badge: String) {
    NONE(""),
    GAMING("GAMING · STRICT MIC"),
    STUDY("STUDY FOCUS")
}

/**
 * Crazy Utility Macros for MrDomz v5.0:
 * - Gaming Mode (locks Mic Noise Shield to STRICT + Gaming HUD telemetry)
 * - Study Mode (live 25:00 Pomodoro countdown right inside the Holo HUD bar)
 * - Screen X-Ray / Explain (1-tap or 1-voice-command screen breakdown)
 * - Smart Reply Wingman (generates Smooth / Funny / Direct chat replies)
 */
object MrDomzUtilityMacros {
    private const val POMODORO_SECONDS = 25 * 60

    private val _activeMacro = MutableStateFlow(ActiveMacroMode.NONE)
    val activeMacro: StateFlow<ActiveMacroMode> = _activeMacro.asStateFlow()

    private val _studySecondsLeft = MutableStateFlow(0)
    val studySecondsLeft: StateFlow<Int> = _studySecondsLeft.asStateFlow()

    @Volatile
    private var lastHandledMsgId: String = ""

    // Mic shield level to restore once the active macro ends
    private var gateBeforeMacro: MicNoiseGateLevel? = null
    private var gateSetByMacro: MicNoiseGateLevel? = null

    private fun applyMacroGate(context: Context, level: MicNoiseGateLevel) {
        val current = AgentPrefs.getMicNoiseGateLevel(context)
        if (gateBeforeMacro == null || current != gateSetByMacro) gateBeforeMacro = current
        gateSetByMacro = level
        AgentPrefs.setMicNoiseGateLevel(context, level)
    }

    private fun restoreMacroGate(context: Context) {
        val previous = gateBeforeMacro ?: return
        // A level the user picked by hand during the macro is kept
        if (AgentPrefs.getMicNoiseGateLevel(context) == gateSetByMacro) {
            AgentPrefs.setMicNoiseGateLevel(context, previous)
            McpState.notifyPrefsUpdated()
        }
        gateBeforeMacro = null
        gateSetByMacro = null
    }

    fun activateGamingMode(context: Context, announce: Boolean = true) {
        val appCtx = context.applicationContext
        _activeMacro.value = ActiveMacroMode.GAMING
        _studySecondsLeft.value = 0
        applyMacroGate(appCtx, MicNoiseGateLevel.STRICT)
        McpState.notifyPrefsUpdated()
        MrDomzCyberSfx.playCommandExec(appCtx)
        McpState.appendLog("Macro activated: Gaming Mode (Strict Mic Shield)")
        Toast.makeText(appCtx, "Gaming Mode ON — Mic Shield set to STRICT", Toast.LENGTH_SHORT).show()
        if (announce) {
            McpState.speakOnly("Gaming mode activated. Mic noise shield locked to strict. Let's dominate.")
        }
    }

    fun activateStudyMode(context: Context, announce: Boolean = true) {
        val appCtx = context.applicationContext
        _activeMacro.value = ActiveMacroMode.STUDY
        _studySecondsLeft.value = POMODORO_SECONDS
        applyMacroGate(appCtx, MicNoiseGateLevel.BALANCED)
        McpState.notifyPrefsUpdated()
        MrDomzCyberSfx.playCommandExec(appCtx)
        McpState.appendLog("Macro activated: Study Mode (25:00 Pomodoro)")
        Toast.makeText(appCtx, "Study Mode ON — 25:00 Focus Timer started", Toast.LENGTH_SHORT).show()
        if (announce) {
            McpState.speakOnly("Study mode online. 25 minute focus timer started. Zero distractions.")
        }
    }

    fun stopMacroMode(context: Context) {
        val appCtx = context.applicationContext
        _activeMacro.value = ActiveMacroMode.NONE
        _studySecondsLeft.value = 0
        restoreMacroGate(appCtx)
        MrDomzCyberSfx.playMicOff(appCtx)
        Toast.makeText(appCtx, "Active Macro stopped", Toast.LENGTH_SHORT).show()
    }

    fun tickStudyTimer(context: Context) {
        if (_activeMacro.value != ActiveMacroMode.STUDY) return
        val next = (_studySecondsLeft.value - 1).coerceAtLeast(0)
        _studySecondsLeft.value = next
        if (next == 0) {
            _activeMacro.value = ActiveMacroMode.NONE
            restoreMacroGate(context.applicationContext)
            MrDomzCyberSfx.playBootChime(context)
            McpState.speakOnly("25 minute study sprint complete! Take a 5 minute break.")
        }
    }

    fun formatTimer(seconds: Int): String {
        val m = (seconds / 60).coerceAtLeast(0)
        val s = (seconds % 60).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun triggerScreenXRay(context: Context) {
        val appCtx = context.applicationContext
        MrDomzCyberSfx.playCommandExec(appCtx)
        if (!BuildConfig.ENABLE_SCREEN_CONTROL) {
            Toast.makeText(appCtx, "Screen X-Ray requires Full Sideload edition", Toast.LENGTH_SHORT).show()
            McpState.speakOnly("Screen X-Ray needs the full sideload edition of MrDomz.")
            return
        }
        McpState.enqueueUserMessage(
            text = "Look at my current screen right now. Explain what is shown clearly in crisp points, translate any tough text, and solve any visible question.",
            source = "voice"
        )
        Toast.makeText(appCtx, "Screen X-Ray scanning...", Toast.LENGTH_SHORT).show()
    }

    fun triggerSmartReplyWingman(context: Context) {
        val appCtx = context.applicationContext
        MrDomzCyberSfx.playCommandExec(appCtx)
        if (!BuildConfig.ENABLE_SCREEN_CONTROL) {
            Toast.makeText(appCtx, "Smart Reply Wingman requires Full Sideload edition", Toast.LENGTH_SHORT).show()
            McpState.speakOnly("Smart Reply Wingman needs the full sideload edition of MrDomz.")
            return
        }
        McpState.enqueueUserMessage(
            text = "Read the visible chat conversation on my screen and suggest 3 sharp natural replies: 1 smooth, 1 witty, and 1 direct.",
            source = "voice"
        )
        Toast.makeText(appCtx, "Wingman drafting smart replies...", Toast.LENGTH_SHORT).show()
    }

    fun handleVoiceTranscriptIfNew(context: Context, msgId: String, text: String) {
        if (msgId.isBlank() || msgId == lastHandledMsgId) return
        lastHandledMsgId = msgId
        val q = text.trim().lowercase(Locale.US)
        when {
            "gaming mode" in q || "game mode" in q -> activateGamingMode(context, announce = false)
            "study mode" in q || "focus mode" in q || "pomodoro" in q -> activateStudyMode(context, announce = false)
            "stop study" in q || "stop gaming" in q || "normal mode" in q -> stopMacroMode(context)
            "screen x-ray" in q || "screen xray" in q || "x-ray mode" in q -> MrDomzCyberSfx.playCommandExec(context)
            "wingman" in q || "smart reply" in q || "rizz reply" in q -> MrDomzCyberSfx.playCommandExec(context)
        }
    }
}
