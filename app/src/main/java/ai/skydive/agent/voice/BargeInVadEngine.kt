package com.google.android.apps.assistant.voicesearch.voiceime.audio
import kotlin.math.abs
class BargeInVadEngine(
private val noiseThreshold: Float = 0.08f,
private val holdOverFrames: Int = 5,
private val minSpeechFrames: Int = 3
) {
private var consecutiveSpeechFrames = 0
private var silenceFrames = 0
fun processFrame(pcmData: ShortArray): Boolean {
if (pcmData.isEmpty()) return false
// Calculate RMS (Root Mean Square) or peak amplitude
var sum = 0.0
for (sample in pcmData) {
val normalized = sample.toFloat() / Short.MAX_VALUE
sum += normalized * normalized
}
val rms = kotlin.math.sqrt(sum / pcmData.size).toFloat()
// Strict noise gating evaluation
if (rms > noiseThreshold) {
consecutiveSpeechFrames++
silenceFrames = 0
} else {
silenceFrames++
if (silenceFrames > holdOverFrames) {
consecutiveSpeechFrames = 0
}
}
return consecutiveSpeechFrames >= minSpeechFrames
}
fun reset() {
consecutiveSpeechFrames = 0
silenceFrames = 0
}
}
