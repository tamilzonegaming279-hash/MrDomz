package ai.skydive.agent.ui.arc

/** The six A.R.C HUD states. */
enum class ArcState(val label: String) {
    IDLE("STANDBY"),
    LISTENING("LISTENING"),
    PROCESSING("PROCESSING"),
    SPEAKING("SPEAKING"),
    EXECUTING("EXECUTING"),
    ALERT("ALERT")
}

/** Snapshot of real application signals. Nothing here is simulated. */
data class ArcSignals(
    val listening: Boolean = false,
    val thinking: Boolean = false,
    val speaking: Boolean = false,
    val executing: Boolean = false,
    val alert: Boolean = false
)

/**
 * Pure priority resolver. The state is always derived from the latest signals and no events
 * are queued, so an older event can never override a newer one.
 */
fun resolveArcState(s: ArcSignals): ArcState = when {
    s.alert -> ArcState.ALERT
    s.speaking -> ArcState.SPEAKING
    s.executing -> ArcState.EXECUTING
    s.listening -> ArcState.LISTENING
    s.thinking -> ArcState.PROCESSING
    else -> ArcState.IDLE
}

/** True when the visualizer shows a measured amplitude rather than a decorative animation. */
fun isAudioMeasured(state: ArcState, speakAmplitude: Float, audioReactive: Boolean): Boolean =
    audioReactive && (state == ArcState.LISTENING ||
        (state == ArcState.SPEAKING && speakAmplitude > 0.01f))

/** Level fed to the outer ring. Zero whenever the audio session is not active. */
fun arcAudioLevel(state: ArcState, mic: Float, speak: Float, audioReactive: Boolean): Float = when {
    !audioReactive -> 0f
    state == ArcState.LISTENING -> mic.coerceIn(0f, 1f)
    state == ArcState.SPEAKING -> speak.coerceIn(0f, 1f)
    else -> 0f
}
