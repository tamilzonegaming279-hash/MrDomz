package ai.skydive.agent.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import ai.skydive.agent.service.McpState
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class VadFrameAnalyzer(
    private val requiredSpeechFrames: Int = 5,
    private val requiredSilenceFrames: Int = 24,
    private val baseEnergyThreshold: Float = 0.024f,
    private val echoLeakGain: Float = 0.055f
) {
    var noiseFloorRms: Float = 0.008f
        private set

    var consecutiveSpeechFrames: Int = 0
        private set

    var consecutiveSilenceFrames: Int = 0
        private set

    var inSpeechSegment: Boolean = false
        private set

    data class FrameDecision(
        val rms: Float,
        val zcr: Float,
        val isVoiceFrame: Boolean,
        val speechOnsetTriggered: Boolean,
        val speechEndpointTriggered: Boolean
    )

    fun reset() {
        noiseFloorRms = 0.008f
        consecutiveSpeechFrames = 0
        consecutiveSilenceFrames = 0
        inSpeechSegment = false
    }

    fun beginConfirmedSpeech() {
        inSpeechSegment = true
        consecutiveSpeechFrames = requiredSpeechFrames
        consecutiveSilenceFrames = 0
    }

    fun processPcm16Frame(
        samples: ShortArray,
        length: Int = samples.size,
        activeSpeakerAmplitude: Float = 0f
    ): FrameDecision {
        if (length <= 0) {
            return FrameDecision(0f, 0f, isVoiceFrame = false, speechOnsetTriggered = false, speechEndpointTriggered = false)
        }
        var sumSq = 0.0
        var zeroCrossings = 0
        var prevSign = samples[0].toInt() >= 0

        for (i in 0 until length) {
            val s = samples[i].toInt()
            val norm = s / 32768.0
            sumSq += norm * norm
            if (i > 0) {
                val sign = s >= 0
                if (sign != prevSign) {
                    zeroCrossings++
                    prevSign = sign
                }
            }
        }

        val rms = sqrt(sumSq / length).toFloat()
        val zcr = if (length > 1) zeroCrossings.toFloat() / (length - 1).toFloat() else 0f

        val dynamicThreshold = maxOf(
            baseEnergyThreshold,
            noiseFloorRms * 2.8f + activeSpeakerAmplitude.coerceIn(0f, 1f) * echoLeakGain
        )
        val isVoice = rms >= dynamicThreshold

        if (!isVoice && !inSpeechSegment) {
            noiseFloorRms = (noiseFloorRms * 0.94f + rms * 0.06f).coerceIn(0.003f, 0.06f)
        }

        var onset = false
        var endpoint = false
        if (isVoice) {
            consecutiveSpeechFrames++
            consecutiveSilenceFrames = 0
            if (!inSpeechSegment && consecutiveSpeechFrames >= requiredSpeechFrames) {
                inSpeechSegment = true
                onset = true
            }
        } else {
            if (inSpeechSegment) {
                consecutiveSilenceFrames++
                if (consecutiveSilenceFrames >= requiredSilenceFrames) {
                    inSpeechSegment = false
                    consecutiveSpeechFrames = 0
                    endpoint = true
                }
            } else {
                consecutiveSpeechFrames = (consecutiveSpeechFrames - 1).coerceAtLeast(0)
            }
        }

        return FrameDecision(
            rms = rms,
            zcr = zcr,
            isVoiceFrame = isVoice,
            speechOnsetTriggered = onset,
            speechEndpointTriggered = endpoint
        )
    }
}

class BargeInVadEngine(
    private val context: Context
) {
    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 320
        private const val POST_START_SETTLE_MS = 60L
    }

    private val running = AtomicBoolean(false)
    @Volatile private var workerThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun startMonitoringDuringSpeech(onUserBargeIn: (onsetTimestampMs: Long) -> Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) return
        if (!running.compareAndSet(false, true)) return

        val thread = Thread({
            var record: AudioRecord? = null
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            var agc: AutomaticGainControl? = null
            var triggered = false
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf <= 0) return@Thread

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, FRAME_SAMPLES * 8)
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { rec.release() }
                    return@Thread
                }
                record = rec
                val sessionId = rec.audioSessionId
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = runCatching { AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }.getOrNull()
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = runCatching { NoiseSuppressor.create(sessionId)?.apply { enabled = true } }.getOrNull()
                }
                if (AutomaticGainControl.isAvailable()) {
                    agc = runCatching { AutomaticGainControl.create(sessionId)?.apply { enabled = true } }.getOrNull()
                }

                rec.startRecording()
                val analyzer = VadFrameAnalyzer(
                    requiredSpeechFrames = 4,
                    baseEnergyThreshold = if (aec?.enabled == true) 0.024f else 0.042f,
                    echoLeakGain = if (aec?.enabled == true) 0.05f else 0.11f
                )
                val frameBuf = ShortArray(FRAME_SAMPLES)
                val startedAt = System.currentTimeMillis()

                while (running.get() && !Thread.currentThread().isInterrupted) {
                    val read = rec.read(frameBuf, 0, FRAME_SAMPLES)
                    if (read <= 0) continue
                    val now = System.currentTimeMillis()
                    if (now - startedAt < POST_START_SETTLE_MS) continue

                    val speakerAmp = McpState.speakAmplitude.value
                    val decision = analyzer.processPcm16Frame(frameBuf, read, speakerAmp)
                    if (decision.speechOnsetTriggered) {
                        triggered = true
                        running.set(false)
                        break
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { agc?.release() }
                runCatching {
                    if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        record.stop()
                    }
                }
                runCatching { record?.release() }
                running.set(false)
                if (workerThread === Thread.currentThread()) {
                    workerThread = null
                }
            }

            if (triggered) {
                onUserBargeIn(System.currentTimeMillis())
            }
        }, "JarvisBargeInVad").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY - 1
        }
        workerThread = thread
        thread.start()
    }

    fun stopMonitoring() {
        running.set(false)
        workerThread?.interrupt()
        workerThread = null
    }

    fun isMonitoring(): Boolean = running.get()
}
