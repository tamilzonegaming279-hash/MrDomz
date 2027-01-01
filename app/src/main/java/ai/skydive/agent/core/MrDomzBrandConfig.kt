package ai.skydive.agent.core

import kotlin.math.sqrt

enum class MicNoiseGateLevel(
    val wire: String,
    val label: String,
    val hint: String,
    val rmsFloorMultiplier: Double,
    val minRms: Double,
    val vadEnergyThreshold: Float,
    val echoLeakGain: Float,
    val onsetFrames: Int,
    val zcrMin: Float,
    val zcrMax: Float
) {
    LOW(
        wire = "low",
        label = "Low",
        hint = "Quiet room — picks up soft voices easily",
        rmsFloorMultiplier = 2.4,
        minRms = 340.0,
        vadEnergyThreshold = 0.028f,
        echoLeakGain = 0.058f,
        onsetFrames = 3,
        zcrMin = 0.012f,
        zcrMax = 0.45f
    ),
    BALANCED(
        wire = "balanced",
        label = "Balanced",
        hint = "Blocks ceiling fans, AC hum & desk taps",
        rmsFloorMultiplier = 3.2,
        minRms = 560.0,
        vadEnergyThreshold = 0.038f,
        echoLeakGain = 0.072f,
        onsetFrames = 5,
        zcrMin = 0.018f,
        zcrMax = 0.40f
    ),
    STRICT(
        wire = "strict",
        label = "Strict",
        hint = "Noisy room / TV — only close direct speech",
        rmsFloorMultiplier = 4.2,
        minRms = 880.0,
        vadEnergyThreshold = 0.054f,
        echoLeakGain = 0.092f,
        onsetFrames = 7,
        zcrMin = 0.022f,
        zcrMax = 0.36f
    );

    companion object {
        fun fromWire(raw: String?): MicNoiseGateLevel =
  entries.firstOrNull { it.wire.equals(raw?.trim(), ignoreCase = true) }
      ?: BALANCED
    }
}

/**
 * Single source of truth for MrDomz by DravenFr branding, HUD subtitles,
 * voice presets, and real-time 16 kHz mic noise rejection.
 */
object MrDomzBrandConfig {
    const val APP_NAME = "MrDomz"
    const val BRAND_NAME = "DravenFr"
    const val HUD_SUBTITLE = "NEURAL CORE · DRAVENFR"
    const val HUD_CODE_TAG = "MRDOMZ // DRAVENFR OS"

    @Volatile
    var activeNoiseGate: MicNoiseGateLevel = MicNoiseGateLevel.BALANCED

    val DOMZ_GEMINI_VOICES: List<String> = listOf(
        "Fenrir", "Puck", "Charon", "Orus", "Zephyr", "Aoede", "Kore", "Leda"
    )

    val SIRI_GEMINI_VOICES: List<String> = listOf(
        "Aoede", "Kore", "Leda", "Zephyr"
    )

    fun resolveLiveSubtitle(
        orbStateName: String,
        personaName: String = "DOMZ",
        coupleMode: Boolean = false
    ): String {
        val state = orbStateName.uppercase()
        val who = personaName.uppercase()
        return when {
  coupleMode && (state == "LISTENING" || state == "SPEAKING") -> "COUPLE MODE · LIVE"
  who == "SIRI" && state == "SPEAKING" -> "SIRI · SPEAKING"
  who == "SIRI" && state == "LISTENING" -> "SIRI · LISTENING"
  state == "LISTENING" -> "MRDOMZ · LISTENING"
  state == "SPEAKING" -> "MRDOMZ · SPEAKING"
  state == "THINKING" -> "MRDOMZ · PROCESSING"
  else -> HUD_SUBTITLE
        }
    }
}

/**
 * Lightweight 1st-order high-pass filter (~155 Hz cutoff @ 16 kHz)
 * that removes DC offset, ceiling-fan drone, AC hum, and handling thumps
 * before VAD energy and zero-crossing rate analysis.
 */
class HighPassFilter16k(private val alpha: Float = 0.94f) {
    private var prevIn: Float = 0f
    private var prevOut: Float = 0f

    fun reset() {
        prevIn = 0f
        prevOut = 0f
    }

    data class FilteredStats(
        val rmsNormalized: Float,
        val rmsPcm16: Double,
        val zcr: Float
    )

    fun analyzePcm16Shorts(samples: ShortArray, length: Int = samples.size): FilteredStats {
        val n = length.coerceAtMost(samples.size)
        if (n <= 0) return FilteredStats(0f, 0.0, 0f)
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = 0
        for (i in 0 until n) {
  val x = samples[i].toFloat()
  val y = alpha * (prevOut + x - prevIn)
  prevIn = x
  prevOut = y
  sumSq += (y * y).toDouble()
  val sign = if (y >= 0f) 1 else -1
  if (i > 0 && sign != prevSign) zeroCrossings++
  prevSign = sign
        }
        val rmsPcm = sqrt(sumSq / n)
        val rmsNorm = (rmsPcm / 32768.0).toFloat()
        val zcr = zeroCrossings.toFloat() / n.toFloat()
        return FilteredStats(rmsNorm, rmsPcm, zcr)
    }

    fun analyzePcm16Bytes(bytes: ByteArray, length: Int = bytes.size): FilteredStats {
        val samplesCount = (length.coerceAtMost(bytes.size)) / 2
        if (samplesCount <= 0) return FilteredStats(0f, 0.0, 0f)
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = 0
        for (i in 0 until samplesCount) {
  val idx = i * 2
  val raw = ((bytes[idx + 1].toInt() shl 8) or (bytes[idx].toInt() and 0xFF)).toShort().toFloat()
  val y = alpha * (prevOut + raw - prevIn)
  prevIn = raw
  prevOut = y
  sumSq += (y * y).toDouble()
  val sign = if (y >= 0f) 1 else -1
  if (i > 0 && sign != prevSign) zeroCrossings++
  prevSign = sign
        }
        val rmsPcm = sqrt(sumSq / samplesCount)
        val rmsNorm = (rmsPcm / 32768.0).toFloat()
        val zcr = zeroCrossings.toFloat() / samplesCount.toFloat()
        return FilteredStats(rmsNorm, rmsPcm, zcr)
    }
}
