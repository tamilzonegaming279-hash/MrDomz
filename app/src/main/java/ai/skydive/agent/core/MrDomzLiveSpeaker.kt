package ai.skydive.agent.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.HashMap
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

enum class ActivePersona { DOMZ, SIRI, BOSS }

data class DialogueTurn(
    val speaker: ActivePersona,
    val text: String
)

private data class PcmClip(
    val pcmBytes: ByteArray,
    val sampleRate: Int
)

object MrDomzLiveSpeaker {

    private val _currentPersona = MutableStateFlow(ActivePersona.DOMZ)
    val currentPersona: StateFlow<ActivePersona> = _currentPersona.asStateFlow()

    private val _activeMode = MutableStateFlow("domz")
    val activeMode: StateFlow<String> = _activeMode.asStateFlow()

    private val _isSpeakingNow = MutableStateFlow(false)
    val isSpeakingNow: StateFlow<Boolean> = _isSpeakingNow.asStateFlow()

    private val _isRoasting = MutableStateFlow(false)
    val isRoasting: StateFlow<Boolean> = _isRoasting.asStateFlow()

    private val _liveCaption = MutableStateFlow("MrDomz Matrix Ready")
    val liveCaption: StateFlow<String> = _liveCaption.asStateFlow()

    private val _voiceEngineStatus = MutableStateFlow("GEMINI HD READY")
    val voiceEngineStatus: StateFlow<String> = _voiceEngineStatus.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activeTrack: AudioTrack? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val personaListeners = CopyOnWriteArrayList<(ActivePersona) -> Unit>()
    private val turnExecutor = Executors.newSingleThreadExecutor()
    private val speakSession = AtomicLong(0L)

    // Populated with verified Gemini TTS models (auto-extended by build script if repo uses a custom one)
    private val ttsModels = listOf(
        "gemini-3.8-flash-lite-tts",
                  "gemini-3.8-flash-tts",
                  "gemini-3.1-flash-tts-preview",
                  "gemini-2.5-flash-preview-tts",
                  "gemini-2.5-flash-preview-tts",
        "gemini-2.5-pro-preview-tts"
    )

    private val turnSplitRegex = Regex("""(?i)(?:^|\n|\s)\*{0,2}(MrDomz|Domz|Siri)\*{0,2}\s*:\s*""")
    private val roastHintRegex = Regex("""(?i)(?:roast|chup reh|overacting|zombie|padh le|battery|nerd|savage|ouch|procrastinat|sharam|beizzati|dramatic|baka|lol|haha)""")

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun registerPersonaListener(listener: (ActivePersona) -> Unit) {
        if (!personaListeners.contains(listener)) {
            personaListeners.add(listener)
        }
        val current = _currentPersona.value
        mainHandler.post { runCatching { listener(current) } }
    }

    private fun notifyPersonaChanged(persona: ActivePersona) {
        if (_currentPersona.value != persona) {
            _currentPersona.value = persona
        }
        mainHandler.post {
            for (l in personaListeners) {
                runCatching { l(persona) }
            }
        }
    }

    fun isSiriActive(): Boolean = _currentPersona.value == ActivePersona.SIRI

    fun currentGeminiVoiceName(): String = voiceNameFor(_currentPersona.value)

    fun canUseGeminiHd(context: Context): Boolean {
        val pref = AgentPrefs.getActiveVoiceProvider(context)
        if (pref == "offline" || pref == "cartesia" || pref == "local_tts") return false
        if (!AgentPrefs.isCloudNeuralTtsEnabled(context)) return false
        if (pref == "auto" && AgentPrefs.hasCartesiaConfigured(context)) return false
        init(context)
        return runCatching { AgentPrefs.getEffectiveGeminiApiKey(context).isNotBlank() }.getOrDefault(false)
    }

    fun syncFromContext(context: Context) {
        init(context)
        syncFromMode(JarvisIdentity.activeMode(context))
        val hasKey = canUseGeminiHd(context)
        _voiceEngineStatus.value = if (hasKey) "GEMINI HD READY" else "ADD GEMINI KEY"
    }

    fun syncFromMode(mode: String) {
        val normalized = mode.trim().lowercase(Locale.US)
        _activeMode.value = normalized
        val targetPersona = when (normalized) {
            "siri" -> ActivePersona.SIRI
            "boss" -> ActivePersona.BOSS
            else -> ActivePersona.DOMZ
        }
        notifyPersonaChanged(targetPersona)
        _isRoasting.value = false
        _liveCaption.value = when (normalized) {
            "siri" -> "Siri (Nova) Online"
            "couple" -> "Domz x Siri Live"
            "boss" -> "Terminal Stealth"
            else -> "MrDomz Matrix"
        }
    }

    fun stopAll() {
        speakSession.incrementAndGet()
        stopActiveTrack()
        _isSpeakingNow.value = false
    }

    private fun stopActiveTrack() {
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                }
                track.stop()
            }
            runCatching { track.release() }
        }
    }

    fun onTurnStart(speaker: ActivePersona, text: String) {
        notifyPersonaChanged(speaker)
        _isSpeakingNow.value = true
        _isRoasting.value = speaker == ActivePersona.SIRI && roastHintRegex.containsMatchIn(text)
        val preview = text.trim().replace(Regex("""\s+"""), " ")
        _liveCaption.value = if (preview.length > 44) preview.take(44) + "..." else preview
    }

    fun onSpeechTextDetected(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val firstMatch = turnSplitRegex.find(trimmed)
        if (firstMatch != null) {
            val tag = firstMatch.groupValues[1].lowercase(Locale.US)
            val speaker = if (tag == "siri") ActivePersona.SIRI else ActivePersona.DOMZ
            onTurnStart(speaker, trimmed)
        } else {
            val speaker = when (_activeMode.value) {
                "siri" -> ActivePersona.SIRI
                "boss" -> ActivePersona.BOSS
                else -> _currentPersona.value
            }
            onTurnStart(speaker, trimmed)
        }
    }

    fun onTurnFinished() {
        _isSpeakingNow.value = false
    }

    fun parseDialogueTurns(raw: String): List<DialogueTurn> {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return emptyList()
        val matches = turnSplitRegex.findAll(cleaned).toList()
        if (matches.isEmpty()) {
            val fallback = when (_activeMode.value) {
                "siri" -> ActivePersona.SIRI
                "boss" -> ActivePersona.BOSS
                else -> _currentPersona.value
            }
            return listOf(DialogueTurn(fallback, cleaned))
        }

        val turns = mutableListOf<DialogueTurn>()
        val prefix = cleaned.substring(0, matches.first().range.first).trim()
        if (prefix.isNotEmpty()) {
            val fallback = if (_activeMode.value == "siri") ActivePersona.SIRI else ActivePersona.DOMZ
            turns.add(DialogueTurn(fallback, prefix))
        }

        for (i in matches.indices) {
            val m = matches[i]
            val tag = m.groupValues[1].lowercase(Locale.US)
            val speaker = if (tag == "siri") ActivePersona.SIRI else ActivePersona.DOMZ
            val start = m.range.last + 1
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else cleaned.length
            val body = cleaned.substring(start, end).trim()
            if (body.isNotEmpty()) {
                turns.add(DialogueTurn(speaker, body))
            }
        }
        return turns
    }

    /**
     * Direct entry point called by NaturalVoicePipeline.speakNatural() so EVERY reply uses
     * real Gemini HD neural voice (Aoede for Siri, Fenrir for Domz) + flips 3D Nova avatar live.
     */
    fun speakNaturalGeminiHd(
        context: Context,
        text: String,
        onStart: () -> Unit = {},
        onDone: () -> Unit = {}
    ) {
        init(context)
        val turns = parseDialogueTurns(text)
        if (turns.isEmpty()) {
            mainHandler.post { runCatching { onDone() } }
            return
        }
        val sessionId = speakSession.incrementAndGet()
        stopActiveTrack()
        turnExecutor.execute {
            var startedFired = false
            try {
                for (idx in turns.indices) {
                    if (speakSession.get() != sessionId) return@execute
                    val turn = turns[idx]
                    if (!startedFired) {
                        startedFired = true
                        mainHandler.post { runCatching { onStart() } }
                    }
                    playTurnWithGemini(turn, sessionId)
                    if (idx < turns.lastIndex && speakSession.get() == sessionId) {
                        Thread.sleep(140L)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (speakSession.get() == sessionId) {
                    onTurnFinished()
                    mainHandler.post { runCatching { onDone() } }
                }
            }
        }
    }

    fun testGeminiVoice(context: Context, speaker: ActivePersona) {
        init(context)
        val mode = when (speaker) {
            ActivePersona.SIRI -> "siri"
            ActivePersona.BOSS -> "boss"
            ActivePersona.DOMZ -> "domz"
        }
        JarvisIdentity.setMode(context, mode)
        val line = when (speaker) {
            ActivePersona.SIRI -> "Hey cutie! Siri live hai ab real Nova voice mein. Paani piya ya phir bina break ke screen dekh rahe ho?"
            ActivePersona.DOMZ -> "Yo boss, MrDomz Matrix online hai. Real Gemini HD voice locked and loaded!"
            ActivePersona.BOSS -> "Stealth terminal mode active."
        }
        val sessionId = speakSession.incrementAndGet()
        stopActiveTrack()
        turnExecutor.execute {
            playTurnWithGemini(DialogueTurn(speaker, line), sessionId)
            if (speakSession.get() == sessionId) {
                onTurnFinished()
            }
        }
    }

    private fun voiceNameFor(speaker: ActivePersona): String = when (speaker) {
        ActivePersona.SIRI -> appContext?.let { AgentPrefs.resolvePersonaGeminiVoice(it, "SIRI") } ?: "Fenrir"
        ActivePersona.DOMZ -> appContext?.let { AgentPrefs.resolvePersonaGeminiVoice(it, "DOMZ") } ?: "Fenrir"
        ActivePersona.BOSS -> appContext?.let { AgentPrefs.resolvePersonaGeminiVoice(it, "BOSS") } ?: "Fenrir"
    }

    private fun fetchGeminiAudioClip(apiKey: String, speaker: ActivePersona, text: String): PcmClip? {
        val cleanText = text
            .replace(Regex("""[*_`#~]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleanText.isEmpty()) return null

        val voiceName = voiceNameFor(speaker)
        var lastErr = "ERR"

        for (model in ttsModels) {
            val (clip, status) = callGeminiTtsEndpoint(apiKey, model, voiceName, cleanText)
            if (clip != null && clip.pcmBytes.isNotEmpty()) {
                _voiceEngineStatus.value = "HD: $voiceName"
                return clip
            }
            lastErr = status
        }
        _voiceEngineStatus.value = lastErr
        return null
    }

    private fun callGeminiTtsEndpoint(
        apiKey: String,
        model: String,
        voiceName: String,
        text: String
    ): Pair<PcmClip?, String> {
        return try {
            val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            val body = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", text)))
                    }
                ))
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().put("AUDIO"))
                    put("speechConfig", JSONObject().apply {
                        put("voiceConfig", JSONObject().apply {
                            put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))
                        })
                    })
                })
            }

            try {
                BufferedOutputStream(conn.outputStream).use { out ->
                    out.write(body.toString().toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    return null to "HTTP $code"
                }
                val respText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(respText)
                val candidates = root.optJSONArray("candidates") ?: return null to "NO AUDIO"
                if (candidates.length() == 0) return null to "NO AUDIO"
                val parts = candidates.getJSONObject(0)
                    .optJSONObject("content")
                    ?.optJSONArray("parts") ?: return null to "NO PARTS"

                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                    val b64 = inline.optString("data", "")
                    if (b64.isBlank()) continue
                    val mime = inline.optString("mimeType", "").ifBlank { inline.optString("mime_type", "") }
                    val rawBytes = Base64.decode(b64, Base64.DEFAULT)
                    return decodeToPcm(rawBytes, mime) to "OK"
                }
                null to "EMPTY PCM"
            } finally {
                conn.disconnect()
            }
        } catch (e: Throwable) {
            null to (e.javaClass.simpleName.take(14))
        }
    }

    private fun decodeToPcm(raw: ByteArray, mimeType: String): PcmClip {
        if (raw.size > 44 &&
            raw[0] == 'R'.code.toByte() &&
            raw[1] == 'I'.code.toByte() &&
            raw[2] == 'F'.code.toByte() &&
            raw[3] == 'F'.code.toByte()
        ) {
            val sr = ByteBuffer.wrap(raw, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                .takeIf { it in 8000..48000 } ?: 24000
            var pos = 12
            while (pos + 8 <= raw.size) {
                val id = String(raw, pos, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(raw, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") {
                    val start = pos + 8
                    val end = minOf(raw.size, start + maxOf(0, chunkSize))
                    val pcm = if (end > start) raw.copyOfRange(start, end) else raw.copyOfRange(start, raw.size)
                    return PcmClip(pcm, sr)
                }
                if (chunkSize <= 0) break
                pos += 8 + chunkSize + (chunkSize and 1)
            }
            return PcmClip(raw.copyOfRange(44, raw.size), sr)
        }
        val rateMatch = Regex("""rate=(\d+)""").find(mimeType)
        val sr = rateMatch?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8000..48000 } ?: 24000
        return PcmClip(raw, sr)
    }

    private fun playPcmClip(clip: PcmClip, sessionId: Long): Boolean {
        if (clip.pcmBytes.size < 2 || speakSession.get() != sessionId) return false
        val minBuf = AudioTrack.getMinBufferSize(
            clip.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(clip.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            val total = clip.pcmBytes.size
            var offset = 0
            val chunk = 4096
            while (offset < total && speakSession.get() == sessionId) {
                val len = minOf(chunk, total - offset)
                val written = track.write(clip.pcmBytes, offset, len)
                if (written <= 0) break
                offset += written
            }
            val totalFrames = total / 2
            var guardMs = 0L
            while (speakSession.get() == sessionId && guardMs < 4000L) {
                val played = runCatching { track.playbackHeadPosition }.getOrDefault(totalFrames)
                if (played >= totalFrames - 256) break
                Thread.sleep(40L)
                guardMs += 40L
            }
            return speakSession.get() == sessionId
        } catch (_: Throwable) {
            return false
        } finally {
            if (activeTrack === track) activeTrack = null
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun playTurnWithGemini(turn: DialogueTurn, sessionId: Long): Boolean {
        val ctx = appContext ?: return false
        val apiKey = runCatching { AgentPrefs.getEffectiveGeminiApiKey(ctx) }.getOrDefault("").trim()
        if (apiKey.isEmpty()) {
            _voiceEngineStatus.value = "NO GEMINI KEY"
            return false
        }
        onTurnStart(turn.speaker, turn.text)
        val clip = fetchGeminiAudioClip(apiKey, turn.speaker, turn.text) ?: return false
        if (speakSession.get() != sessionId) return true
        return playPcmClip(clip, sessionId)
    }

    fun speakSmart(
        tts: TextToSpeech?,
        text: CharSequence?,
        queueMode: Int,
        params: Bundle?,
        utteranceId: String?
    ): Int {
        if (text == null) return TextToSpeech.ERROR
        val turns = parseDialogueTurns(text.toString())
        if (turns.isEmpty()) return TextToSpeech.SUCCESS

        val sessionId = speakSession.incrementAndGet()
        stopActiveTrack()
        runCatching { tts?.stop() }

        turnExecutor.execute {
            try {
                val baseId = utteranceId ?: "mrdomz_$sessionId"
                for (idx in turns.indices) {
                    if (speakSession.get() != sessionId) return@execute
                    val turn = turns[idx]
                    val playedGemini = playTurnWithGemini(turn, sessionId)
                    if (!playedGemini && tts != null && speakSession.get() == sessionId) {
                        _voiceEngineStatus.value = "OFFLINE FALLBACK"
                        onTurnStart(turn.speaker, turn.text)
                        val qMode = if (idx == 0) queueMode else TextToSpeech.QUEUE_FLUSH
                        val uid = if (idx == turns.lastIndex) utteranceId else "${baseId}_$idx"
                        runCatching { tts.speak(turn.text, qMode, params, uid) }
                        waitUntilTtsQuiet(tts, sessionId)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (speakSession.get() == sessionId) onTurnFinished()
            }
        }
        return TextToSpeech.SUCCESS
    }

    @Suppress("DEPRECATION")
    fun speakSmart(
        tts: TextToSpeech?,
        text: String?,
        queueMode: Int,
        params: HashMap<String, String>?
    ): Int {
        if (text == null) return TextToSpeech.ERROR
        val turns = parseDialogueTurns(text)
        if (turns.isEmpty()) return TextToSpeech.SUCCESS
        val sessionId = speakSession.incrementAndGet()
        stopActiveTrack()
        runCatching { tts?.stop() }
        turnExecutor.execute {
            try {
                for (idx in turns.indices) {
                    if (speakSession.get() != sessionId) return@execute
                    val turn = turns[idx]
                    val playedGemini = playTurnWithGemini(turn, sessionId)
                    if (!playedGemini && tts != null && speakSession.get() == sessionId) {
                        onTurnStart(turn.speaker, turn.text)
                        runCatching { tts.speak(turn.text, queueMode, params) }
                        waitUntilTtsQuiet(tts, sessionId)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                if (speakSession.get() == sessionId) onTurnFinished()
            }
        }
        return TextToSpeech.SUCCESS
    }

    private fun waitUntilTtsQuiet(tts: TextToSpeech, sessionId: Long) {
        var waited = 0L
        while (waited < 650L && speakSession.get() == sessionId) {
            if (runCatching { tts.isSpeaking }.getOrDefault(false)) break
            Thread.sleep(50L)
            waited += 50L
        }
        var elapsed = 0L
        while (elapsed < 22000L && speakSession.get() == sessionId) {
            if (!runCatching { tts.isSpeaking }.getOrDefault(false)) break
            Thread.sleep(75L)
            elapsed += 75L
        }
    }
}
