package ai.skydive.agent.core

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.HashMap
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

enum class ActivePersona { DOMZ, SIRI, BOSS }

data class DialogueTurn(
    val speaker: ActivePersona,
    val text: String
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

    private val turnExecutor = Executors.newSingleThreadExecutor()
    private val speakSession = AtomicLong(0L)

    private val turnSplitRegex = Regex("""(?i)(?:^|\n|\s)\*{0,2}(MrDomz|Domz|Siri)\*{0,2}\s*:\s*""")
    private val roastHintRegex = Regex("""(?i)(?:roast|chup reh|overacting|zombie|padh le|battery|nerd|savage|ouch|procrastinat|sharam|beizzati|dramatic|baka|lol|haha)""")

    fun syncFromContext(context: Context) {
        syncFromMode(JarvisIdentity.activeMode(context))
    }

    fun syncFromMode(mode: String) {
        val normalized = mode.trim().lowercase(Locale.US)
        _activeMode.value = normalized
        _currentPersona.value = when (normalized) {
            "siri" -> ActivePersona.SIRI
            "boss" -> ActivePersona.BOSS
            else -> ActivePersona.DOMZ
        }
        _isRoasting.value = false
        _liveCaption.value = when (normalized) {
            "siri" -> "Siri Online"
            "couple" -> "Domz x Siri Live"
            "boss" -> "Terminal Stealth"
            else -> "MrDomz Matrix"
        }
    }

    fun onTurnStart(speaker: ActivePersona, text: String) {
        _currentPersona.value = speaker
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
                else -> ActivePersona.DOMZ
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

    fun applyVoiceProfile(tts: TextToSpeech, speaker: ActivePersona) {
        runCatching {
            val voices = tts.voices
            if (!voices.isNullOrEmpty()) {
                val currentLang = runCatching { tts.voice?.locale?.language }.getOrNull() ?: "en"
                val picked = pickVoiceForSpeaker(voices, speaker, currentLang)
                if (picked != null) {
                    tts.voice = picked
                }
            }
        }
        when (speaker) {
            ActivePersona.SIRI -> {
                runCatching { tts.setPitch(1.16f) }
                runCatching { tts.setSpeechRate(1.03f) }
            }
            ActivePersona.DOMZ -> {
                runCatching { tts.setPitch(0.88f) }
                runCatching { tts.setSpeechRate(1.02f) }
            }
            ActivePersona.BOSS -> {
                runCatching { tts.setPitch(1.0f) }
                runCatching { tts.setSpeechRate(1.0f) }
            }
        }
    }

    private fun pickVoiceForSpeaker(
        voices: Set<Voice>,
        speaker: ActivePersona,
        preferredLang: String
    ): Voice? {
        if (speaker == ActivePersona.BOSS) return null
        val femaleHints = listOf(
            "female", "woman", "siri", "aria", "sfg", "tpf", "hia", "hic",
            "ena", "enc", "hif", "f00", "f01", "f02", "local-f", "-f-"
        )
        val maleHints = listOf(
            "male", "man", "jarvis", "domz", "iom", "tpd", "hid", "hie",
            "end", "ene", "m00", "m01", "m02", "local-m", "-m-"
        )
        val targetHints = if (speaker == ActivePersona.SIRI) femaleHints else maleHints
        val avoidHints = if (speaker == ActivePersona.SIRI) maleHints else femaleHints

        val candidates = voices.filter { v ->
            val lang = v.locale?.language?.lowercase(Locale.US) ?: ""
            lang == preferredLang.lowercase(Locale.US) || lang == "hi" || lang == "en"
        }.ifEmpty { voices.toList() }

        return candidates.maxByOrNull { v ->
            val n = v.name.lowercase(Locale.US)
            val lang = v.locale?.language?.lowercase(Locale.US) ?: ""
            var score = 0
            if (lang == preferredLang.lowercase(Locale.US)) score += 35
            if (v.locale?.country.equals("IN", ignoreCase = true)) score += 12
            if (!v.isNetworkConnectionRequired) score += 8
            if (targetHints.any { n.contains(it) }) score += 50
            if (avoidHints.any { n.contains(it) }) score -= 40
            score
        }
    }

    fun speakSmart(
        tts: TextToSpeech?,
        text: CharSequence?,
        queueMode: Int,
        params: Bundle?,
        utteranceId: String?
    ): Int {
        if (tts == null || text == null) return TextToSpeech.ERROR
        val raw = text.toString()
        val turns = parseDialogueTurns(raw)
        if (turns.isEmpty()) return TextToSpeech.SUCCESS

        val sessionId = speakSession.incrementAndGet()

        if (turns.size == 1) {
            val t = turns[0]
            onTurnStart(t.speaker, t.text)
            applyVoiceProfile(tts, t.speaker)
            val res = tts.speak(t.text, queueMode, params, utteranceId)
            turnExecutor.execute {
                try {
                    waitUntilQuiet(tts, sessionId)
                    if (speakSession.get() == sessionId) onTurnFinished()
                } catch (_: Throwable) {
                    onTurnFinished()
                }
            }
            return res
        }

        val first = turns[0]
        onTurnStart(first.speaker, first.text)
        applyVoiceProfile(tts, first.speaker)
        val baseId = utteranceId ?: "mrdomz_${sessionId}"
        val firstResult = tts.speak(first.text, queueMode, params, "${baseId}_0")

        turnExecutor.execute {
            try {
                for (idx in 1 until turns.size) {
                    if (speakSession.get() != sessionId) return@execute
                    waitUntilQuiet(tts, sessionId)
                    if (speakSession.get() != sessionId) return@execute

                    val turn = turns[idx]
                    onTurnStart(turn.speaker, turn.text)
                    applyVoiceProfile(tts, turn.speaker)
                    val idForTurn = if (idx == turns.lastIndex) utteranceId else "${baseId}_$idx"
                    tts.speak(turn.text, TextToSpeech.QUEUE_FLUSH, params, idForTurn)
                }
                waitUntilQuiet(tts, sessionId)
                if (speakSession.get() == sessionId) {
                    onTurnFinished()
                }
            } catch (_: Throwable) {
                onTurnFinished()
            }
        }
        return firstResult
    }

    @Suppress("DEPRECATION")
    fun speakSmart(
        tts: TextToSpeech?,
        text: String?,
        queueMode: Int,
        params: HashMap<String, String>?
    ): Int {
        if (tts == null || text == null) return TextToSpeech.ERROR
        val turns = parseDialogueTurns(text)
        if (turns.isEmpty()) return TextToSpeech.SUCCESS
        val sessionId = speakSession.incrementAndGet()

        if (turns.size == 1) {
            val t = turns[0]
            onTurnStart(t.speaker, t.text)
            applyVoiceProfile(tts, t.speaker)
            val res = tts.speak(t.text, queueMode, params)
            turnExecutor.execute {
                try {
                    waitUntilQuiet(tts, sessionId)
                    if (speakSession.get() == sessionId) onTurnFinished()
                } catch (_: Throwable) {
                    onTurnFinished()
                }
            }
            return res
        }

        val first = turns[0]
        onTurnStart(first.speaker, first.text)
        applyVoiceProfile(tts, first.speaker)
        val res = tts.speak(first.text, queueMode, params)
        turnExecutor.execute {
            try {
                for (idx in 1 until turns.size) {
                    if (speakSession.get() != sessionId) return@execute
                    waitUntilQuiet(tts, sessionId)
                    if (speakSession.get() != sessionId) return@execute
                    val turn = turns[idx]
                    onTurnStart(turn.speaker, turn.text)
                    applyVoiceProfile(tts, turn.speaker)
                    tts.speak(turn.text, TextToSpeech.QUEUE_FLUSH, params)
                }
                waitUntilQuiet(tts, sessionId)
                if (speakSession.get() == sessionId) onTurnFinished()
            } catch (_: Throwable) {
                onTurnFinished()
            }
        }
        return res
    }

    private fun waitUntilQuiet(tts: TextToSpeech, sessionId: Long) {
        var waited = 0L
        while (waited < 650L && speakSession.get() == sessionId) {
            val speaking = runCatching { tts.isSpeaking }.getOrDefault(false)
            if (speaking) break
            Thread.sleep(50L)
            waited += 50L
        }
        var elapsed = 0L
        while (elapsed < 25000L && speakSession.get() == sessionId) {
            val speaking = runCatching { tts.isSpeaking }.getOrDefault(false)
            if (!speaking) break
            Thread.sleep(70L)
            elapsed += 70L
        }
        Thread.sleep(160L)
    }
}
