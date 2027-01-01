package ai.skydive.agent.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin

/**
 * Zero-asset real-time synthesized Cyber SFX & Haptic Feedback Engine for MrDomz.
 * Safe across API 26–36, respects silent ringer mode, and never holds audio focus.
 */
object MrDomzCyberSfx {
    private const val SAMPLE_RATE = 24_000
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "MrDomzCyberSfx").apply { isDaemon = true }
    }

    fun playBootChime(context: Context) {
        hapticPulse(context, longArrayOf(0, 18, 45, 28), intArrayOf(0, 90, 0, 160))
        playToneSequence(
            context,
            listOf(
                ToneStep(360.0, 540.0, 95, 0.18f),
                ToneStep(540.0, 920.0, 130, 0.22f),
                ToneStep(920.0, 1240.0, 140, 0.16f)
            )
        )
    }

    fun playMicOn(context: Context) {
        hapticTick(context, 16L, 125)
        playToneSequence(
            context,
            listOf(
                ToneStep(620.0, 880.0, 55, 0.20f),
                ToneStep(880.0, 1180.0, 65, 0.18f)
            )
        )
    }

    fun playMicOff(context: Context) {
        hapticTick(context, 14L, 85)
        playToneSequence(
            context,
            listOf(
                ToneStep(820.0, 520.0, 65, 0.17f),
                ToneStep(520.0, 360.0, 65, 0.14f)
            )
        )
    }

    fun playHoloToggle(context: Context, enabled: Boolean) {
        hapticTick(context, 20L, if (enabled) 150 else 95)
        val steps = if (enabled) {
            listOf(
                ToneStep(440.0, 880.0, 75, 0.19f),
                ToneStep(1040.0, 1320.0, 70, 0.17f)
            )
        } else {
            listOf(
                ToneStep(960.0, 480.0, 80, 0.17f),
                ToneStep(480.0, 260.0, 70, 0.14f)
            )
        }
        playToneSequence(context, steps)
    }

    fun playCommandExec(context: Context) {
        hapticPulse(context, longArrayOf(0, 14, 30, 18), intArrayOf(0, 120, 0, 175))
        playToneSequence(
            context,
            listOf(
                ToneStep(780.0, 1040.0, 48, 0.20f),
                ToneStep(1180.0, 1520.0, 70, 0.19f)
            )
        )
    }

    fun playLocked(context: Context) {
        hapticTick(context, 28L, 110)
        playToneSequence(
            context,
            listOf(
                ToneStep(260.0, 210.0, 90, 0.17f)
            )
        )
    }

    private data class ToneStep(
        val startHz: Double,
        val endHz: Double,
        val durationMs: Int,
        val gain: Float
    )

    private fun playToneSequence(context: Context, steps: List<ToneStep>) {
        val appCtx = context.applicationContext
        if (!AgentPrefs.isCyberSfxEnabled(appCtx)) return
        audioExecutor.execute {
            runCatching {
                val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null && am.ringerMode == AudioManager.RINGER_MODE_SILENT) return@runCatching

                val totalSamples = steps.sumOf { (SAMPLE_RATE * it.durationMs) / 1000 }
                if (totalSamples <= 0) return@runCatching
                val pcm = ShortArray(totalSamples)
                var offset = 0
                var phase = 0.0

                for (step in steps) {
                    val count = (SAMPLE_RATE * step.durationMs) / 1000
                    val fade = (count / 8).coerceAtLeast(1)
                    for (i in 0 until count) {
                        val t = i.toDouble() / count.toDouble()
                        val freq = step.startHz + (step.endHz - step.startHz) * t
                        phase += 2.0 * PI * freq / SAMPLE_RATE
                        val env = when {
                            i < fade -> i.toFloat() / fade.toFloat()
                            i > count - fade -> (count - i).toFloat() / fade.toFloat()
                            else -> 1f
                        }
                        // Crisp sci-fi fundamental + soft 2nd harmonic
                        val wave = (sin(phase) * 0.78 + sin(phase * 2.0) * 0.22)
                        val sample = (wave * step.gain * env * Short.MAX_VALUE).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        pcm[offset++] = sample.toShort()
                    }
                }

                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(pcm.size * 2)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val totalMs = steps.sumOf { it.durationMs }.toLong() + 45L
                    Thread.sleep(totalMs)
                } finally {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
        }
    }

    private fun hapticTick(context: Context, durationMs: Long, amplitude: Int) {
        val appCtx = context.applicationContext
        if (!AgentPrefs.isCyberHapticsEnabled(appCtx)) return
        runCatching {
            val vib = getVibrator(appCtx) ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        }
    }

    private fun hapticPulse(context: Context, timings: LongArray, amplitudes: IntArray) {
        val appCtx = context.applicationContext
        if (!AgentPrefs.isCyberHapticsEnabled(appCtx)) return
        runCatching {
            val vib = getVibrator(appCtx) ?: return
            if (!vib.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(timings, -1)
            }
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
