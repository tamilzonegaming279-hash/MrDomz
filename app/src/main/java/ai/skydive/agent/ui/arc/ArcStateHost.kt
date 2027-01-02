package ai.skydive.agent.ui.arc

import ai.skydive.agent.control.ExecutionControlGate
import ai.skydive.agent.control.ExecutionOwner
import ai.skydive.agent.control.ExecutionRoute
import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.core.MrDomzLiveSpeaker
import ai.skydive.agent.service.McpState
import ai.skydive.agent.service.VoiceOrbState
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

private const val SERVER_ALERT_MS = 6_000L

data class ArcConfig(
    val enabled: Boolean,
    val dynamicCore: Boolean,
    val audioReactive: Boolean,
    val particles: Boolean,
    val reducedMotion: Boolean,
    val opacity: Float,
    val deckGesture: Boolean
) {
    companion object {
        fun read(context: Context) = ArcConfig(
            enabled = AgentPrefs.isArcEnabled(context),
            dynamicCore = AgentPrefs.isArcDynamicCoreEnabled(context),
            audioReactive = AgentPrefs.isArcAudioReactiveEnabled(context),
            particles = AgentPrefs.isArcParticlesEnabled(context),
            reducedMotion = AgentPrefs.isArcReducedMotion(context),
            opacity = AgentPrefs.getArcHudOpacity(context),
            deckGesture = AgentPrefs.isArcDeckGestureEnabled(context)
        )
    }
}

@Composable
fun rememberArcConfig(context: Context): ArcConfig {
    val revision by McpState.prefsRevision.collectAsState()
    return remember(revision) { ArcConfig.read(context) }
}

/** Binds the resolver to the existing app flows. */
@Composable
fun rememberArcState(): ArcState {
    val orb by McpState.orbState.collectAsState()
    val speakerActive by MrDomzLiveSpeaker.isSpeakingNow.collectAsState()
    val progress by McpState.taskProgress.collectAsState()
    val timeline by ExecutionControlGate.timeline.collectAsState()
    val confirmation by McpState.pendingConfirmation.collectAsState()
    val serverError by McpState.lastServerError.collectAsState()

    // A server error is a transient alert. A new error cancels the previous timer.
    var recentError by remember { mutableStateOf(false) }
    LaunchedEffect(serverError) {
        recentError = !serverError.isNullOrBlank()
        if (recentError) {
            delay(SERVER_ALERT_MS)
            recentError = false
        }
    }

    val run = timeline.records.lastOrNull()?.takeIf { !it.isFinished }
    val runningAction = timeline.activeOwner != null && run != null && (
        run.route == ExecutionRoute.LOCAL_REFLEX ||
            run.route == ExecutionRoute.MULTI_REFLEX ||
            run.route == ExecutionRoute.SCREEN_VISUAL ||
            run.owner == ExecutionOwner.MCP_TOOL ||
            run.owner == ExecutionOwner.OVERLAY_ACTION
        )

    return resolveArcState(
        ArcSignals(
            listening = orb == VoiceOrbState.LISTENING,
            thinking = orb == VoiceOrbState.THINKING,
            speaking = orb == VoiceOrbState.SPEAKING || speakerActive,
            executing = progress != null || runningAction,
            alert = confirmation != null || timeline.unresolvedCount > 0 || recentError
        )
    )
}
