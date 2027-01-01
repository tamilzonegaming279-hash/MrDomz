package ai.skydive.agent.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.service.McpState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Ultra-Low-Latency Synchronized Streaming Voice Pipeline for JARVIS:
 *
 * - **Strict API-Key Lock Law**: Whenever Cartesia Sonic 3.6 or Gemini TTS API key is configured,
 *   always speaks through that provider (never silently downgrades to robotic local TTS).
 * - **Persistent Cartesia WebSocket + Single-AudioTrack Clause Streaming**:
 *   Streams clauses as soon as the brain emits sentence 1, keeping a single gapless 44.1 kHz
 *   16-bit PCM `AudioTrack` open across multi-sentence turns.
 * - **Per-Turn Isolated Cancellation Token & `trackLock`**: Eliminates cross-turn races
 *   and prevents concurrent `AudioTrack.release()` crashes while an IO write is in flight.
 * - **Zero Duplicate Audio**: Deduplicates normalized clauses within an active turn.
 */
class NaturalVoicePipeline(
    private val context: Context,
    private val fallbackTts: TtsProvider
) {

    companion object {
        internal fun resolveVoiceRoute(
            activePref: String,
            hasCartesiaKey: Boolean,
            hasCartesiaVoice: Boolean,
            cartesiaEnabled: Boolean,
            hasGeminiKey: Boolean,
            geminiTtsEnabled: Boolean,
            hasLocalNeuralServer: Boolean
        ): String = when {
            activePref == "offline" -> "offline"
            activePref == "cartesia" -> "cartesia"
            activePref == "gemini" -> "gemini"
            activePref == "local_tts" -> if (hasLocalNeuralServer) "local_tts" else "offline"
            cartesiaEnabled && hasCartesiaKey && hasCartesiaVoice -> "cartesia"
            cartesiaEnabled && hasCartesiaKey && !hasCartesiaVoice -> "cartesia_no_voice"
            geminiTtsEnabled && hasGeminiKey -> "gemini"
            hasLocalNeuralServer -> "local_tts"
            else -> "offline"
        }

        internal fun isApiVoiceRoute(route: String): Boolean =
            route in setOf("cartesia", "cartesia_no_voice", "gemini")

        internal fun shouldSuppressLocalTts(
            activePref: String,
            hasCartesiaKey: Boolean,
            cartesiaEnabled: Boolean,
            hasGeminiKey: Boolean,
            geminiTtsEnabled: Boolean
        ): Boolean {
            if (activePref == "offline" || activePref == "local_tts") return false
            if (activePref == "cartesia" || activePref == "gemini") return true
            return (cartesiaEnabled && hasCartesiaKey) || (geminiTtsEnabled && hasGeminiKey)
        }
    }

    private data class QueuedClause(
        val cleanText: String,
        val languageTag: String,
        val allowCloudNeural: Boolean,
        val turnEpoch: Long,
        val onStart: () -> Unit,
        val onQueueDrained: () -> Unit
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val trackLock = Any()
    private val cacheLock = Any()
    private val cloudPlaying = AtomicBoolean(false)
    private val localTtsCooldownUntilMs = AtomicLong(0L)
    private val turnEpochCounter = AtomicLong(1L)
    private val spokenClausesInTurn = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var activeTurnCancel = AtomicBoolean(false)
    @Volatile private var activePlayer: MediaPlayer? = null
    @Volatile private var activeAudioTrack: AudioTrack? = null
    @Volatile private var activeStreamJob: Job? = null
    @Volatile private var clauseChannel: Channel<QueuedClause>? = null

    init {
        cleanOrphanedTempWavs()
    }

    private fun cleanOrphanedTempWavs() {
        runCatching {
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.isFile && f.extension == "wav" &&
                    (f.name.startsWith("jarvis_tts_") || f.name.startsWith("local_tts_") || f.name.startsWith("voice_preview_"))
                ) {
                    f.delete()
                }
            }
        }
    }

    private fun cartesiaCacheDir(): File = File(context.cacheDir, "cartesia_pcm_cache")

    private fun cartesiaCacheFile(
        text: String,
        voiceId: String,
        modelId: String,
        langCode: String,
        speed: Float,
        volume: Float
    ): File {
        val raw = "$voiceId|$modelId|$langCode|${(speed * 100).toInt()}|${(volume * 100).toInt()}|${text.lowercase(Locale.US)}"
        val hex = MessageDigest.getInstance("SHA-1")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .take(10)
            .joinToString("") { "%02x".format(it) }
        return File(cartesiaCacheDir(), "$hex.pcm")
    }

    private fun trimCartesiaCache(maxFiles: Int = 40) {
        synchronized(cacheLock) {
            runCatching {
                val files = cartesiaCacheDir().listFiles()?.filter { it.extension == "pcm" } ?: return
                if (files.size <= maxFiles) return
                files.sortedBy { it.lastModified() }.take(files.size - maxFiles).forEach { it.delete() }
            }
        }
    }

    fun prewarmSession() {
        if (!ai.skydive.agent.brain.FastRoute.online(context)) return
        val key = AgentPrefs.getCartesiaApiKey(context)
        if (AgentPrefs.isCartesiaEnabled(context) && key.isNotEmpty()) {
            CartesiaWebSocketPool.prewarm(key)
        }
    }

    /**
     * Immediately halts all active audio output, cancels server-side WebSocket & HTTP streams,
     * detaches & releases active AudioTrack under [trackLock], and clears pending clauses.
     */
    fun stopAll() {
        turnEpochCounter.incrementAndGet()
        spokenClausesInTurn.clear()
        val prevCancel = activeTurnCancel
        prevCancel.set(true)
        cloudVoices.release(prevCancel)
        cloudPlaying.set(false)
        McpState.setSpeakAmplitude(0f)

        CartesiaWebSocketPool.cancelAllActiveContexts()
        CartesiaTtsClient.abortActiveStream()

        val ch = clauseChannel
        clauseChannel = null
        runCatching { ch?.close() }

        activeStreamJob?.cancel()
        activeStreamJob = null

        stopPlayerAndTrack(interruptTrack = true)
        fallbackTts.stop()
    }

    fun release() {
        stopAll()
        CartesiaWebSocketPool.closeAll()
        cleanOrphanedTempWavs()
        runCatching { scope.cancel() }
    }

    fun isSpeaking(): Boolean = cloudPlaying.get() || fallbackTts.isSpeaking()

    fun isReady(): Boolean =
        AgentPrefs.hasLocalNeuralTtsConfigured(context) || AgentPrefs.hasCartesiaConfigured(context) || fallbackTts.isReady()

    fun speakNatural(
        text: String,
        languageTag: String,
        allowCloudNeural: Boolean = true,
        onStart: () -> Unit = {},
        onDone: () -> Unit = {}
    ) {
        if (allowCloudNeural && currentVoiceRoute() == "gemini" && ai.skydive.agent.core.MrDomzLiveSpeaker.canUseGeminiHd(context)) {
            ai.skydive.agent.core.MrDomzLiveSpeaker.stopAll()
            ai.skydive.agent.core.MrDomzLiveSpeaker.speakNaturalGeminiHd(
                context = context,
                text = text,
                onStart = onStart,
                onDone = onDone
            )
            return
        }

        val clean = AndroidTtsProvider.stripMarkdownForSpeech(text)
        if (clean.isEmpty()) {
            onDone()
            return
        }

        activeTurnCancel.set(true)
        CartesiaWebSocketPool.cancelAllActiveContexts()
        CartesiaTtsClient.abortActiveStream()
        val turnCancel = AtomicBoolean(false)
        activeTurnCancel = turnCancel

        val newEpoch = turnEpochCounter.incrementAndGet()
        spokenClausesInTurn.clear()
        spokenClausesInTurn.add(normalizeClauseKey(clean))

        val route = currentVoiceRoute()
        if (route == "cartesia") {
            startOrAppendCartesiaStream(
                cleanText = clean,
                languageTag = languageTag,
                epoch = newEpoch,
                turnCancel = turnCancel,
                isNewTurn = true,
                onStart = onStart,
                onDone = onDone
            )
            return
        }

        dispatchNonCartesiaRoute(
            route = route,
            clean = clean,
            languageTag = languageTag,
            allowCloudNeural = allowCloudNeural,
            turnCancel = turnCancel,
            onStart = {
                JarvisSessionManager.onFirstAudioFramePlayed()
                onStart()
            },
            onDone = onDone
        )
    }

    fun enqueueNaturalClause(
        text: String,
        languageTag: String,
        allowCloudNeural: Boolean = true,
        onStart: () -> Unit = {},
        onDone: () -> Unit = {}
    ): Boolean {
        val clean = AndroidTtsProvider.stripMarkdownForSpeech(text)
        if (clean.isEmpty()) return false
        val normSig = normalizeClauseKey(clean)
        if (!spokenClausesInTurn.add(normSig)) {
            return false
        }

        val curEpoch = turnEpochCounter.get()
        val ch = clauseChannel
        if (currentVoiceRoute() == "cartesia" && ch != null && activeStreamJob?.isActive == true && !activeTurnCancel.get()) {
            return ch.trySend(
                QueuedClause(
                    cleanText = clean,
                    languageTag = languageTag,
                    allowCloudNeural = allowCloudNeural,
                    turnEpoch = curEpoch,
                    onStart = onStart,
                    onQueueDrained = onDone
                )
            ).isSuccess
        }
        return false
    }

    private fun normalizeClauseKey(clean: String): String =
        clean.lowercase(Locale.US).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun hasApiVoiceConnected(): Boolean = isApiVoiceRoute(currentVoiceRoute())

    private fun isCloudVoiceLocked(): Boolean {
        val activePref = AgentPrefs.getActiveVoiceProvider(context)
        return shouldSuppressLocalTts(
            activePref = activePref,
            hasCartesiaKey = AgentPrefs.getCartesiaApiKey(context).isNotEmpty(),
            cartesiaEnabled = AgentPrefs.isCartesiaEnabled(context),
            hasGeminiKey = AgentPrefs.getEffectiveGeminiApiKey(context).isNotEmpty(),
            geminiTtsEnabled = AgentPrefs.isCloudNeuralTtsEnabled(context)
        )
    }

    private fun currentVoiceRoute(): String {
        val activePref = AgentPrefs.getActiveVoiceProvider(context)
        val cartesiaKey = AgentPrefs.getCartesiaApiKey(context)
        val cartesiaVoiceId = AgentPrefs.getCartesiaVoiceId(context)
        val cartesiaEnabled = AgentPrefs.isCartesiaEnabled(context)
        val geminiKey = AgentPrefs.getEffectiveGeminiApiKey(context)
        val geminiTtsEnabled = AgentPrefs.isCloudNeuralTtsEnabled(context)
        val localTtsUrl = AgentPrefs.getLocalTtsUrl(context)
        val hasLocalNeural = localTtsUrl.isNotBlank() && LocalNeuralTtsClient.isValidServerUrl(localTtsUrl)

        val locked = shouldSuppressLocalTts(
            activePref = activePref,
            hasCartesiaKey = cartesiaKey.isNotEmpty(),
            cartesiaEnabled = cartesiaEnabled,
            hasGeminiKey = geminiKey.isNotEmpty(),
            geminiTtsEnabled = geminiTtsEnabled
        )
        if (!ai.skydive.agent.brain.FastRoute.online(context) && !locked) return "offline"

        return resolveVoiceRoute(
            activePref = activePref,
            hasCartesiaKey = cartesiaKey.isNotEmpty(),
            hasCartesiaVoice = cartesiaVoiceId.isNotEmpty(),
            cartesiaEnabled = cartesiaEnabled,
            hasGeminiKey = geminiKey.isNotBlank(),
            geminiTtsEnabled = geminiTtsEnabled,
            hasLocalNeuralServer = hasLocalNeural
        )
    }

    private fun stopPlayerAndTrack(interruptTrack: Boolean = false) {
        val prevPlayer = activePlayer
        activePlayer = null
        if (prevPlayer != null) {
            runCatching { prevPlayer.stop(); prevPlayer.release() }
        }
        val prevTrack = synchronized(trackLock) {
            val t = activeAudioTrack
            activeAudioTrack = null
            t
        }
        releaseTrackSafely(prevTrack, interruptTrack)
    }

    private fun releaseTrackSafely(track: AudioTrack?, interrupt: Boolean) {
        if (track == null) return
        if (interrupt) {
            runCatching { VoiceDrain.interrupt(track) }
        }
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    private fun startOrAppendCartesiaStream(
        cleanText: String,
        languageTag: String,
        epoch: Long,
        turnCancel: AtomicBoolean,
        isNewTurn: Boolean,
        onStart: () -> Unit,
        onDone: () -> Unit
    ) {
        val cartesiaKey = AgentPrefs.getCartesiaApiKey(context)
        val cartesiaVoiceId = AgentPrefs.getCartesiaVoiceId(context)
        if (cartesiaKey.isEmpty() || cartesiaVoiceId.isEmpty()) {
            val err = if (cartesiaKey.isEmpty()) {
                "Missing Cartesia API key — add it in Settings → Voice"
            } else {
                "Pick a Cartesia speaker in Settings → Voice"
            }
            McpState.appendLog(err)
            McpState.setCaption(err)
            onDone()
            return
        }

        if (!isNewTurn) {
            val existing = clauseChannel
            if (existing != null && activeStreamJob?.isActive == true && !turnCancel.get()) {
                val sent = existing.trySend(
                    QueuedClause(cleanText, languageTag, true, epoch, onStart, onDone)
                ).isSuccess
                if (sent) return
            }
        }

        val prevChannel = clauseChannel
        clauseChannel = null
        runCatching { prevChannel?.close() }
        activeStreamJob?.cancel()
        stopPlayerAndTrack(interruptTrack = false)

        val ch = Channel<QueuedClause>(capacity = 256)
        clauseChannel = ch
        ch.trySend(QueuedClause(cleanText, languageTag, true, epoch, onStart, onDone))

        cloudVoices.claim(turnCancel)
        fallbackTts.stop()

        activeStreamJob = scope.launch {
            val sampleRate = CartesiaTtsClient.DEFAULT_SAMPLE_RATE
            val modelId = AgentPrefs.getCartesiaModelId(context)
            val speed = AgentPrefs.getCartesiaSpeed(context)
            val volume = AgentPrefs.getCartesiaVolume(context)

            var track: AudioTrack? = null
            var firedStart = false
            var totalBytesWritten = 0L
            var latestOnDone = onDone

            fun ensureSharedTrack(): AudioTrack? {
                synchronized(trackLock) {
                    activeAudioTrack?.let { return it }
                    val minBuf = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    ).coerceAtLeast(4096)
                    val built = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(maxOf(minBuf * 4, 35_280))
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    if (built.state != AudioTrack.STATE_INITIALIZED) {
                        runCatching { built.release() }
                        return null
                    }
                    track = built
                    activeAudioTrack = built
                    return built
                }
            }

            fun writePcmToTrack(audioTrack: AudioTrack, merged: ByteArray, evenLen: Int, current: QueuedClause) {
                if (evenLen <= 0 || turnCancel.get() || turnEpochCounter.get() != epoch) return
                if (!firedStart) {
                    firedStart = true
                    JarvisLoudAudioEngine.applySoftFadeInPcm16(merged, evenLen, rampSamples = 132)
                    cloudPlaying.set(true)
                    synchronized(trackLock) {
                        if (!turnCancel.get() && activeAudioTrack === audioTrack) {
                            runCatching { audioTrack.play() }
                        }
                    }
                    JarvisSessionManager.onFirstAudioFramePlayed()
                    scope.launch(Dispatchers.Main) { current.onStart() }
                }
                var off = 0
                while (off < evenLen && !turnCancel.get() && turnEpochCounter.get() == epoch) {
                    val w = synchronized(trackLock) {
                        if (activeAudioTrack !== audioTrack || turnCancel.get()) -1
                        else audioTrack.write(merged, off, evenLen - off, AudioTrack.WRITE_NON_BLOCKING)
                    }
                    if (w > 0) {
                        off += w
                        totalBytesWritten += w
                    } else if (w == 0) {
                        Thread.sleep(3L)
                    } else {
                        break
                    }
                }
            }

            try {
                var nextClause: QueuedClause? = ch.receiveCatching().getOrNull()
                while (nextClause != null && !turnCancel.get() && turnEpochCounter.get() == epoch) {
                    val current = nextClause
                    latestOnDone = current.onQueueDrained
                    val subChunks = AndroidTtsProvider.splitIntoSpeakableChunks(current.cleanText, maxChunkChars = 340)
                    val langCode = CartesiaTtsClient.resolveLanguageCode(current.cleanText, current.languageTag)

                    for ((subIndex, sub) in subChunks.withIndex()) {
                        if (turnCancel.get() || turnEpochCounter.get() != epoch) break
                        val shouldCache = subChunks.size == 1 && sub.length <= 140
                        val cacheFile = if (shouldCache) {
                            cartesiaCacheFile(sub, cartesiaVoiceId, modelId, langCode, speed, volume)
                        } else null

                        if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 1024L) {
                            val audioTrack = ensureSharedTrack() ?: break
                            val buf = ByteArray(4096)
                            var carryOdd = -1
                            var lastAmpMs = 0L
                            cacheFile.inputStream().use { ins ->
                                while (!turnCancel.get() && turnEpochCounter.get() == epoch) {
                                    val r = ins.read(buf)
                                    if (r <= 0) break
                                    val merged = if (carryOdd >= 0) {
                                        ByteArray(r + 1).also {
                                            it[0] = carryOdd.toByte()
                                            System.arraycopy(buf, 0, it, 1, r)
                                        }
                                    } else buf.copyOf(r)
                                    val evenLen = if ((merged.size and 1) == 1) {
                                        carryOdd = merged[merged.size - 1].toInt() and 0xFF
                                        merged.size - 1
                                    } else {
                                        carryOdd = -1
                                        merged.size
                                    }
                                    if (evenLen <= 0) continue
                                    val now = System.currentTimeMillis()
                                    if (now - lastAmpMs >= 40L) {
                                        lastAmpMs = now
                                        McpState.setSpeakAmplitude(computeRms(merged, evenLen))
                                    }
                                    writePcmToTrack(audioTrack, merged, evenLen, current)
                                }
                            }
                        } else {
                            var lastErr: String? = null
                            val audioTrack = ensureSharedTrack() ?: break
                            val tmpCache = cacheFile?.let { File(it.parentFile, "${it.name}.tmp") }
                            var cacheOut: FileOutputStream? = null
                            if (tmpCache != null) {
                                runCatching {
                                    tmpCache.parentFile?.mkdirs()
                                    cacheOut = FileOutputStream(tmpCache)
                                }
                            }
                            var carryOdd = -1
                            var lastAmpMs = 0L
                            val handleRawChunk: (ByteArray) -> Unit = { rawBytes ->
                                if (!turnCancel.get() && turnEpochCounter.get() == epoch && rawBytes.isNotEmpty()) {
                                    val merged = if (carryOdd >= 0) {
                                        ByteArray(rawBytes.size + 1).also {
                                            it[0] = carryOdd.toByte()
                                            System.arraycopy(rawBytes, 0, it, 1, rawBytes.size)
                                        }
                                    } else rawBytes
                                    val evenLen = if ((merged.size and 1) == 1) {
                                        carryOdd = merged[merged.size - 1].toInt() and 0xFF
                                        merged.size - 1
                                    } else {
                                        carryOdd = -1
                                        merged.size
                                    }
                                    if (evenLen > 0 && !turnCancel.get()) {
                                        val now = System.currentTimeMillis()
                                        if (now - lastAmpMs >= 40L) {
                                            lastAmpMs = now
                                            McpState.setSpeakAmplitude(computeRms(merged, evenLen))
                                        }
                                        runCatching { cacheOut?.write(merged, 0, evenLen) }
                                        writePcmToTrack(audioTrack, merged, evenLen, current)
                                    }
                                }
                            }

                            val wsTurn = CartesiaWebSocketPool.openTurnSession(
                                apiKey = cartesiaKey,
                                voiceId = cartesiaVoiceId,
                                language = langCode,
                                modelId = modelId,
                                sampleRate = sampleRate,
                                speed = speed,
                                volume = volume
                            )
                            var ok = false
                            var singleClauseStreamed = true
                            if (wsTurn != null) {
                                val initial = subChunks.drop(subIndex)
                                val fallbackClauses = Collections.synchronizedList(initial.toMutableList())
                                val producerJob = scope.launch {
                                    for ((pIdx, part) in initial.withIndex()) {
                                        if (turnCancel.get() || turnEpochCounter.get() != epoch) return@launch
                                        val bufDelay = if (pIdx == 0) 0 else 60
                                        if (!wsTurn.pushChunk("$part ", maxBufferDelayMs = bufDelay)) return@launch
                                    }
                                    while (!turnCancel.get() && turnEpochCounter.get() == epoch) {
                                        val late = withTimeoutOrNull(140L) {
                                            ch.receiveCatching().getOrNull()
                                        } ?: break
                                        latestOnDone = late.onQueueDrained
                                        val extraSubs = AndroidTtsProvider.splitIntoSpeakableChunks(late.cleanText, maxChunkChars = 260)
                                        for (es in extraSubs) {
                                            if (turnCancel.get() || turnEpochCounter.get() != epoch) break
                                            singleClauseStreamed = false
                                            fallbackClauses.add(es)
                                            wsTurn.pushChunk("$es ", maxBufferDelayMs = 60)
                                        }
                                    }
                                    wsTurn.finishInputs()
                                }
                                ok = wsTurn.drainAudio(
                                    cancelled = turnCancel,
                                    onPcmChunk = handleRawChunk,
                                    onError = { msg -> lastErr = msg }
                                )
                                producerJob.cancel()
                                producerJob.join()

                                if (!ok && !turnCancel.get() && turnEpochCounter.get() == epoch) {
                                    val snapshot = synchronized(fallbackClauses) { fallbackClauses.toList() }
                                    for (fbText in snapshot) {
                                        if (turnCancel.get() || turnEpochCounter.get() != epoch) break
                                        val fbOk = CartesiaTtsClient.streamPcmChunks(
                                            text = fbText,
                                            apiKey = cartesiaKey,
                                            voiceId = cartesiaVoiceId,
                                            language = langCode,
                                            modelId = modelId,
                                            speed = speed,
                                            volume = volume,
                                            cancelled = turnCancel,
                                            onPcmChunk = handleRawChunk,
                                            onError = { msg -> lastErr = msg }
                                        )
                                        if (fbOk) ok = true
                                    }
                                }
                            } else {
                                ok = CartesiaTtsClient.streamPcmChunks(
                                    text = sub,
                                    apiKey = cartesiaKey,
                                    voiceId = cartesiaVoiceId,
                                    language = langCode,
                                    modelId = modelId,
                                    speed = speed,
                                    volume = volume,
                                    cancelled = turnCancel,
                                    onPcmChunk = handleRawChunk,
                                    onError = { msg -> lastErr = msg }
                                )
                            }

                            runCatching { cacheOut?.flush(); cacheOut?.close() }
                            if (tmpCache != null && cacheFile != null) {
                                if (singleClauseStreamed && ok && !turnCancel.get() && tmpCache.length() > 1024L) {
                                    runCatching {
                                        if (cacheFile.exists()) cacheFile.delete()
                                        tmpCache.renameTo(cacheFile)
                                        trimCartesiaCache()
                                    }
                                } else {
                                    runCatching { tmpCache.delete() }
                                }
                            }

                            if (!ok && !turnCancel.get()) {
                                kotlinx.coroutines.delay(250L)
                                if (!turnCancel.get() && turnEpochCounter.get() == epoch) {
                                    ok = CartesiaTtsClient.streamPcmChunks(
                                        text = sub,
                                        apiKey = cartesiaKey,
                                        voiceId = cartesiaVoiceId,
                                        language = langCode,
                                        modelId = modelId,
                                        speed = speed,
                                        volume = volume,
                                        cancelled = turnCancel,
                                        onPcmChunk = handleRawChunk,
                                        onError = { msg -> lastErr = msg }
                                    )
                                }
                            }

                            if (!ok && !turnCancel.get()) {
                                val friendly = lastErr?.take(110) ?: "Cartesia Sonic 3.6 couldn't reach API."
                                McpState.appendLog("Cartesia TTS error (strict API mode — no local fallback): $friendly")
                                McpState.setCaption("Cartesia: $friendly")
                                JarvisSessionManager.recordRequestFailure()
                                break
                            }
                            if (wsTurn != null) break
                        }
                    }

                    nextClause = ch.tryReceive().getOrNull()
                    if (nextClause == null && firedStart && !turnCancel.get()) {
                        val activeTrk = track
                        if (activeTrk != null) {
                            val totalFrames = totalBytesWritten / 2L
                            var waited = 0
                            while (!turnCancel.get() && waited < 1400) {
                                val lateArrival = ch.tryReceive().getOrNull()
                                if (lateArrival != null) {
                                    nextClause = lateArrival
                                    break
                                }
                                val head = runCatching { activeTrk.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(totalFrames)
                                if (head >= totalFrames) break
                                kotlinx.coroutines.delay(20L)
                                waited += 20
                            }
                        }
                    }
                }
            } finally {
                val trk = synchronized(trackLock) {
                    val t = activeAudioTrack
                    if (t === track) activeAudioTrack = null
                    t
                } ?: track
                releaseTrackSafely(trk, interrupt = turnCancel.get() || turnEpochCounter.get() != epoch)
                cloudVoices.release(turnCancel)
                if (turnEpochCounter.get() == epoch) {
                    cloudPlaying.set(false)
                    McpState.setSpeakAmplitude(0f)
                    runCatching { ch.close() }
                    if (clauseChannel === ch) clauseChannel = null
                    if (!turnCancel.get()) {
                        withContext(Dispatchers.Main) { latestOnDone() }
                    }
                }
            }
        }.also { job ->
            job.invokeOnCompletion { cloudVoices.release(turnCancel) }
        }
    }

    private fun computeRms(pcm: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        val samples = length / 2
        var i = 0
        while (i + 1 < length) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        return (sqrt(sumSq / samples).toFloat() * 3.4f).coerceIn(0f, 1f)
    }

    private fun dispatchNonCartesiaRoute(
        route: String,
        clean: String,
        languageTag: String,
        allowCloudNeural: Boolean,
        turnCancel: AtomicBoolean,
        onStart: () -> Unit,
        onDone: () -> Unit
    ) {
        val activePref = AgentPrefs.getActiveVoiceProvider(context)
        val geminiKey = AgentPrefs.getEffectiveGeminiApiKey(context)
        val localTtsUrl = AgentPrefs.getLocalTtsUrl(context)
        val hasLocalNeural = localTtsUrl.isNotBlank() && LocalNeuralTtsClient.isValidServerUrl(localTtsUrl)

        val apiConnected = isApiVoiceRoute(route) || isCloudVoiceLocked()
        if (!allowCloudNeural && !apiConnected) {
            fallbackTts.speak(clean, languageTag, onStart, onDone, preferInstantLocal = true)
            return
        }

        when (route) {
            "cartesia_no_voice" -> {
                McpState.appendLog("Cartesia key saved — pick a speaker in Settings → Voice")
                McpState.setCaption("Pick a Cartesia speaker in Settings → Voice")
                onDone()
            }
            "gemini" -> {
                if (geminiKey.isBlank()) {
                    McpState.appendLog("Missing Gemini API key — add it in Settings → Voice")
                    McpState.setCaption("Add a Gemini API key in Settings → Voice")
                    onDone()
                    return
                }
                val geminiVoice = AgentPrefs.getGeminiVoiceName(context)
                val fullText = clean.take(1200)
                cloudVoices.claim(turnCancel)
                fallbackTts.stop()
                scope.launch {
                    val outFile = File(context.cacheDir, "jarvis_tts_${System.nanoTime()}.wav")
                    val (wavFile, err) = SmartVoiceKeyHub.synthesizeGeminiWavWithError(fullText, geminiKey, geminiVoice, outFile)
                    if (turnCancel.get()) {
                        cloudVoices.release(turnCancel)
                        runCatching { outFile.delete() }
                        runCatching { wavFile?.delete() }
                        return@launch
                    }
                    if (wavFile != null && wavFile.exists() && wavFile.length() > 128L) {
                        playWavFileStrict(wavFile, turnCancel, onStart, onDone = {
                            cloudVoices.release(turnCancel)
                            onDone()
                        }, onError = { playErr ->
                            cloudVoices.release(turnCancel)
                            McpState.appendLog("Gemini TTS playback error: $playErr")
                            McpState.setCaption("Gemini voice error — check key or speaker")
                        })
                    } else {
                        cloudVoices.release(turnCancel)
                        runCatching { outFile.delete() }
                        val friendly = err?.take(110) ?: "Gemini voice unavailable (check quota or key)."
                        McpState.appendLog("Gemini TTS error (strict API mode — no local fallback): $friendly")
                        McpState.setCaption("Gemini: $friendly")
                        JarvisSessionManager.recordRequestFailure()
                        withContext(Dispatchers.Main) { onDone() }
                    }
                }.also { job ->
                    job.invokeOnCompletion { err ->
                        if (err != null) cloudVoices.release(turnCancel)
                    }
                }
            }
            "local_tts" -> {
                val now = System.currentTimeMillis()
                if (hasLocalNeural && clean.length <= 500 && now >= localTtsCooldownUntilMs.get()) {
                    val langCode = CartesiaTtsClient.resolveLanguageCode(clean, languageTag)
                    val voiceId = AgentPrefs.getLocalTtsVoice(context)
                    scope.launch {
                        val outFile = File(context.cacheDir, "local_tts_${System.nanoTime()}.wav")
                        val wavFile = LocalNeuralTtsClient.synthesizeToFile(clean, localTtsUrl, voiceId, langCode, outFile)
                        if (turnCancel.get()) {
                            runCatching { outFile.delete() }
                            runCatching { wavFile?.delete() }
                            return@launch
                        }
                        if (wavFile != null) {
                            playWavFileWithFallback(wavFile, turnCancel, clean, languageTag, onStart, onDone)
                        } else {
                            runCatching { outFile.delete() }
                            localTtsCooldownUntilMs.set(System.currentTimeMillis() + 60_000L)
                            withContext(Dispatchers.Main) {
                                if (isCloudVoiceLocked()) {
                                    McpState.appendLog("Suppressed robotic local TTS while cloud voice is configured")
                                    onDone()
                                } else {
                                    fallbackTts.speak(clean, languageTag, onStart, onDone, preferInstantLocal = !allowCloudNeural)
                                }
                            }
                        }
                    }
                    return
                }
                if (isCloudVoiceLocked()) {
                    McpState.appendLog("Suppressed robotic local TTS while cloud voice is configured")
                    onDone()
                } else {
                    fallbackTts.speak(clean, languageTag, onStart, onDone, preferInstantLocal = !allowCloudNeural)
                }
            }
            else -> {
                if (isCloudVoiceLocked()) {
                    McpState.appendLog("Suppressed robotic local TTS while cloud voice is configured")
                    McpState.setCaption("Reconnecting cloud voice…")
                    onDone()
                } else {
                    fallbackTts.speak(clean, languageTag, onStart, onDone, preferInstantLocal = !allowCloudNeural || activePref == "offline")
                }
            }
        }
    }

    private suspend fun playWavFileStrict(
        wavFile: File,
        turnCancel: AtomicBoolean,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) = withContext(Dispatchers.Main) {
        if (turnCancel.get()) {
            cloudVoices.release(turnCancel)
            runCatching { wavFile.delete() }
            return@withContext
        }
        runCatching {
            stopPlayerAndTrack(interruptTrack = true)
            fallbackTts.stop()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(wavFile.absolutePath)
                setOnPreparedListener { player ->
                    if (turnCancel.get() || activePlayer !== player) {
                        cloudVoices.release(turnCancel)
                        runCatching { player.release() }
                        runCatching { wavFile.delete() }
                        return@setOnPreparedListener
                    }
                    cloudPlaying.set(true)
                    onStart()
                    player.start()
                }
                setOnCompletionListener { player ->
                    if (activePlayer === player) {
                        cloudPlaying.set(false)
                        activePlayer = null
                    }
                    runCatching { player.release() }
                    runCatching { wavFile.delete() }
                    if (!turnCancel.get()) onDone()
                }
                setOnErrorListener { player, what, _ ->
                    if (activePlayer === player) {
                        cloudPlaying.set(false)
                        activePlayer = null
                    }
                    runCatching { player.release() }
                    runCatching { wavFile.delete() }
                    if (!turnCancel.get()) {
                        onError("MediaPlayer error $what")
                        onDone()
                    }
                    true
                }
            }
            activePlayer = mp
            mp.prepareAsync()
        }.onFailure { e ->
            cloudPlaying.set(false)
            runCatching { wavFile.delete() }
            if (!turnCancel.get()) {
                onError(e.message ?: "Playback failed")
                onDone()
            }
        }
    }

    private suspend fun playWavFileWithFallback(
        wavFile: File,
        turnCancel: AtomicBoolean,
        cleanText: String,
        languageTag: String,
        onStart: () -> Unit,
        onDone: () -> Unit
    ) = withContext(Dispatchers.Main) {
        if (turnCancel.get()) {
            cloudVoices.release(turnCancel)
            runCatching { wavFile.delete() }
            return@withContext
        }
        runCatching {
            stopPlayerAndTrack(interruptTrack = true)
            fallbackTts.stop()
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(wavFile.absolutePath)
                setOnPreparedListener { player ->
                    if (turnCancel.get() || activePlayer !== player) {
                        cloudVoices.release(turnCancel)
                        runCatching { player.release() }
                        runCatching { wavFile.delete() }
                        return@setOnPreparedListener
                    }
                    cloudPlaying.set(true)
                    onStart()
                    player.start()
                }
                setOnCompletionListener { player ->
                    if (activePlayer === player) {
                        cloudPlaying.set(false)
                        activePlayer = null
                    }
                    runCatching { player.release() }
                    runCatching { wavFile.delete() }
                    if (!turnCancel.get()) onDone()
                }
                setOnErrorListener { player, _, _ ->
                    if (activePlayer === player) {
                        cloudPlaying.set(false)
                        activePlayer = null
                    }
                    runCatching { player.release() }
                    runCatching { wavFile.delete() }
                    if (!turnCancel.get()) {
                        if (isCloudVoiceLocked()) {
                            McpState.appendLog("Suppressed robotic local TTS on MediaPlayer error")
                            onDone()
                        } else {
                            fallbackTts.speak(cleanText, languageTag, onStart, onDone)
                        }
                    }
                    true
                }
            }
            activePlayer = mp
            mp.prepareAsync()
        }.onFailure {
            cloudPlaying.set(false)
            runCatching { wavFile.delete() }
            if (!turnCancel.get()) {
                if (isCloudVoiceLocked()) {
                    McpState.appendLog("Suppressed robotic local TTS on playback failure")
                    onDone()
                } else {
                    fallbackTts.speak(cleanText, languageTag, onStart, onDone)
                }
            }
        }
    }
}
