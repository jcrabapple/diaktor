package com.hermes.android.audio.readaloud

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import com.hermes.android.audio.chained.SynthesizedAudio
import com.hermes.android.audio.chained.stripMarkdownForSpeech
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReadAloudPhase {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class ReadAloudState(
    val phase: ReadAloudPhase = ReadAloudPhase.IDLE,
    val title: String = "",
    val chunkIndex: Int = 0,
    val chunkCount: Int = 0,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = phase == ReadAloudPhase.LOADING || phase == ReadAloudPhase.PLAYING || phase == ReadAloudPhase.PAUSED
}

/**
 * Pure audio-focus pause state machine:
 * - User pause abandons focus immediately so background music can resume.
 * - Transient focus loss (nav prompt / ring) pauses and auto-resumes when regained,
 *   unless the user manually paused in the meantime.
 * - Permanent focus loss pauses and does NOT auto-resume.
 */
class ReadAloudFocusMachine {
    var userPaused: Boolean = false
        private set
    var pausedByTransientLoss: Boolean = false
        private set

    fun onStartOrUserResume(): Boolean {
        userPaused = false
        pausedByTransientLoss = false
        return true
    }

    fun onUserPause() {
        userPaused = true
        pausedByTransientLoss = false
    }

    fun onTransientFocusLoss(): Boolean {
        if (userPaused) return false
        pausedByTransientLoss = true
        return true
    }

    fun onPermanentFocusLoss() {
        userPaused = true
        pausedByTransientLoss = false
    }

    fun onFocusRegained(): Boolean {
        val shouldResume = pausedByTransientLoss && !userPaused
        pausedByTransientLoss = false
        return shouldResume
    }

    fun reset() {
        userPaused = false
        pausedByTransientLoss = false
    }
}

/**
 * Progressive growing TTS chunker:
 * - Starts with a fast opening chunk (~160 chars) for sub-second first audio.
 * - Grows subsequent chunks up to 3x the previous chunk length (capped at 1,100 chars)
 *   while avoiding splitting inside decimal numbers or dotted filenames.
 */
fun splitReadAloudChunks(
    rawMarkdown: String,
    firstChunkTargetChars: Int = 160,
    maxChunkChars: Int = 1_100,
): List<String> {
    val clean = stripMarkdownForSpeech(rawMarkdown).trim()
    if (clean.isEmpty()) return emptyList()
    if (clean.length <= firstChunkTargetChars) return listOf(clean)

    val chunks = mutableListOf<String>()
    var cursor = 0
    var target = firstChunkTargetChars

    while (cursor < clean.length) {
        val remaining = clean.length - cursor
        if (remaining <= target) {
            val tail = clean.substring(cursor).trim()
            if (tail.any { it.isLetterOrDigit() }) chunks.add(tail)
            break
        }
        val windowEnd = (cursor + target).coerceAtMost(clean.length)
        val cut = findNaturalBoundary(clean, cursor, windowEnd)
        val piece = clean.substring(cursor, cut).trim()
        if (piece.any { it.isLetterOrDigit() }) {
            chunks.add(piece)
            target = (piece.length * 3).coerceIn(firstChunkTargetChars, maxChunkChars)
        }
        cursor = cut
        while (cursor < clean.length && clean[cursor].isWhitespace()) cursor++
    }
    return chunks
}

private fun findNaturalBoundary(text: String, start: Int, maxEnd: Int): Int {
    // 1. Prefer sentence-ending punctuation followed by whitespace (not decimals like 3.14 or notes.md)
    for (i in (maxEnd - 1) downTo (start + 40).coerceAtMost(maxEnd - 1)) {
        val ch = text[i]
        val nextIsWs = (i + 1 >= text.length) || text[i + 1].isWhitespace()
        val prevIsDigit = i > start && text[i - 1].isDigit()
        val nextIsDigitOrLetter = (i + 1 < text.length) && text[i + 1].isLetterOrDigit()
        if ((ch == '.' || ch == '!' || ch == '?' || ch == '…') && nextIsWs && !(ch == '.' && prevIsDigit && nextIsDigitOrLetter)) {
            return i + 1
        }
    }
    // 2. Fallback to clause punctuation
    for (i in (maxEnd - 1) downTo (start + 40).coerceAtMost(maxEnd - 1)) {
        val ch = text[i]
        val nextIsWs = (i + 1 >= text.length) || text[i + 1].isWhitespace()
        if ((ch == ';' || ch == ':' || ch == ',') && nextIsWs) {
            return i + 1
        }
    }
    // 3. Fallback to whitespace
    val ws = text.lastIndexOf(' ', maxEnd - 1)
    return if (ws > start + 20) ws + 1 else maxEnd
}

/**
 * Atomic disk-backed LRU cache for Read Aloud audio takes (24h TTL, 40 files max).
 */
class ReadAloudDiskCache(
    private val cacheDir: File,
    private val maxEntries: Int = 40,
    private val ttlMs: Long = 24L * 60L * 60L * 1_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    fun get(key: String): SynthesizedAudio? = synchronized(lock) {
        if (!cacheDir.exists()) return null
        val hash = sha256Hex(key)
        val match = cacheDir.listFiles()?.firstOrNull { it.name.startsWith("$hash.") } ?: return null
        val age = clockMs() - match.lastModified()
        if (age > ttlMs) {
            runCatching { match.delete() }
            return null
        }
        val bytes = runCatching { match.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { match.setLastModified(clockMs()) }
        val ext = match.extension.lowercase()
        val mime = when (ext) {
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "aac", "m4a" -> "audio/mp4"
            else -> "audio/mpeg"
        }
        SynthesizedAudio(bytes = bytes, mimeType = mime)
    }

    fun put(key: String, audio: SynthesizedAudio) = synchronized(lock) {
        if (audio.bytes.isEmpty()) return
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val hash = sha256Hex(key)
        val ext = when {
            audio.mimeType.contains("wav", ignoreCase = true) -> "wav"
            audio.mimeType.contains("ogg", ignoreCase = true) || audio.mimeType.contains("opus", ignoreCase = true) -> "ogg"
            audio.mimeType.contains("mp4", ignoreCase = true) || audio.mimeType.contains("m4a", ignoreCase = true) -> "m4a"
            else -> "mp3"
        }
        val target = File(cacheDir, "$hash.$ext")
        val tmp = File(cacheDir, "$hash.$ext.tmp")
        runCatching {
            tmp.writeBytes(audio.bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(audio.bytes)
                tmp.delete()
            }
            target.setLastModified(clockMs())
        }
        pruneLocked()
    }

    private fun pruneLocked() {
        val now = clockMs()
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        val alive = mutableListOf<File>()
        for (f in files) {
            if (now - f.lastModified() > ttlMs) {
                runCatching { f.delete() }
            } else {
                alive.add(f)
            }
        }
        if (alive.size > maxEntries) {
            alive.sortedBy { it.lastModified() }
                .take(alive.size - maxEntries)
                .forEach { runCatching { it.delete() } }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}

/**
 * Full-featured Read Aloud controller:
 * - Progressive growing chunk synthesis with lookahead pipelining
 * - Atomic disk LRU cache for instant zero-cost replay
 * - Polite Android `AudioFocus` pause/resume (Spotify/Maps friendly)
 * - Coordinates with `ReadAloudService` (`MediaSession` + lockscreen controls)
 */
class ReadAloudController(
    context: Context,
    private val scope: CoroutineScope,
    private val synthesizeChunk: suspend (text: String) -> SynthesizedAudio?,
    private val onBeforeStart: (() -> Unit)? = null,
    private val onServiceStartRequested: ((title: String) -> Unit)? = null,
    private val onServiceStopRequested: (() -> Unit)? = null,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val diskCache = ReadAloudDiskCache(File(appContext.cacheDir, "read_aloud_takes"))
    private val focusMachine = ReadAloudFocusMachine()
    private val playerLock = Any()

    private val _state = MutableStateFlow(ReadAloudState())
    val state: StateFlow<ReadAloudState> = _state.asStateFlow()

    @Volatile
    private var playJob: Job? = null

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var activeDone: CompletableDeferred<Unit>? = null

    @Volatile
    private var audioFocusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                focusMachine.onPermanentFocusLoss()
                pauseMediaPlayerInternal()
                abandonAudioFocus()
                _state.update {
                    if (it.isActive) it.copy(phase = ReadAloudPhase.PAUSED) else it
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (focusMachine.onTransientFocusLoss()) {
                    pauseMediaPlayerInternal()
                    _state.update {
                        if (it.phase == ReadAloudPhase.PLAYING) it.copy(phase = ReadAloudPhase.PAUSED) else it
                    }
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (focusMachine.onFocusRegained()) {
                    resumeMediaPlayerInternal()
                    _state.update {
                        if (it.phase == ReadAloudPhase.PAUSED) it.copy(phase = ReadAloudPhase.PLAYING) else it
                    }
                }
            }
        }
    }

    fun speak(
        rawText: String,
        title: String = "Hermes Reply",
        cacheScopeKey: String = "default",
    ) {
        val chunks = splitReadAloudChunks(rawText)
        if (chunks.isEmpty()) return

        stop(notifyService = false)
        onBeforeStart?.invoke()
        focusMachine.onStartOrUserResume()
        requestAudioFocus()
        onServiceStartRequested?.invoke(title)

        _state.value = ReadAloudState(
            phase = ReadAloudPhase.LOADING,
            title = title,
            chunkIndex = 0,
            chunkCount = chunks.size,
        )

        playJob = scope.launch(Dispatchers.IO) {
            try {
                suspend fun fetchChunk(idx: Int): SynthesizedAudio? {
                    val chunkText = chunks[idx]
                    val key = "$cacheScopeKey|$idx|$chunkText"
                    diskCache.get(key)?.let { return it }
                    val synthesized = synthesizeChunk(chunkText) ?: return null
                    diskCache.put(key, synthesized)
                    return synthesized
                }

                var nextDeferred: Deferred<SynthesizedAudio?>? = async(Dispatchers.IO) { fetchChunk(0) }
                for (i in chunks.indices) {
                    val currentAudio = nextDeferred?.await()
                    nextDeferred = if (i + 1 < chunks.size) {
                        async(Dispatchers.IO) { fetchChunk(i + 1) }
                    } else {
                        null
                    }
                    if (currentAudio == null) continue
                    _state.update {
                        it.copy(
                            phase = if (focusMachine.userPaused || focusMachine.pausedByTransientLoss) {
                                ReadAloudPhase.PAUSED
                            } else {
                                ReadAloudPhase.PLAYING
                            },
                            chunkIndex = i + 1,
                            chunkCount = chunks.size,
                        )
                    }
                    playChunkWithPauseSupport(currentAudio)
                }
                finishCleanly()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                releaseActivePlayer()
                abandonAudioFocus()
                _state.value = ReadAloudState(
                    phase = ReadAloudPhase.ERROR,
                    title = title,
                    errorMessage = t.message ?: "Read aloud failed",
                )
                onServiceStopRequested?.invoke()
            }
        }
    }

    fun pause() {
        if (_state.value.phase != ReadAloudPhase.PLAYING && _state.value.phase != ReadAloudPhase.LOADING) return
        focusMachine.onUserPause()
        pauseMediaPlayerInternal()
        // Abandon focus immediately on user pause so underlying music (e.g. Spotify) can resume.
        abandonAudioFocus()
        _state.update { it.copy(phase = ReadAloudPhase.PAUSED) }
    }

    fun resume() {
        if (_state.value.phase != ReadAloudPhase.PAUSED) return
        focusMachine.onStartOrUserResume()
        requestAudioFocus()
        resumeMediaPlayerInternal()
        _state.update { it.copy(phase = ReadAloudPhase.PLAYING) }
    }

    fun togglePauseResume() {
        when (_state.value.phase) {
            ReadAloudPhase.PLAYING -> pause()
            ReadAloudPhase.PAUSED -> resume()
            else -> Unit
        }
    }

    fun stop(notifyService: Boolean = true) {
        val job = playJob
        playJob = null
        job?.cancel()
        releaseActivePlayer()
        focusMachine.reset()
        abandonAudioFocus()
        _state.value = ReadAloudState()
        if (notifyService) {
            onServiceStopRequested?.invoke()
        }
    }

    private fun finishCleanly() {
        releaseActivePlayer()
        focusMachine.reset()
        abandonAudioFocus()
        _state.value = ReadAloudState()
        onServiceStopRequested?.invoke()
    }

    private suspend fun playChunkWithPauseSupport(audio: SynthesizedAudio) = withContext(Dispatchers.IO) {
        val ext = when {
            audio.mimeType.contains("wav", ignoreCase = true) -> ".wav"
            audio.mimeType.contains("ogg", ignoreCase = true) || audio.mimeType.contains("opus", ignoreCase = true) -> ".ogg"
            audio.mimeType.contains("mp4", ignoreCase = true) || audio.mimeType.contains("m4a", ignoreCase = true) -> ".m4a"
            else -> ".mp3"
        }
        val tmp = File.createTempFile("diaktor_ra_", ext, appContext.cacheDir)
        try {
            tmp.writeBytes(audio.bytes)
            val done = CompletableDeferred<Unit>()
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(tmp.absolutePath)
                setOnCompletionListener { done.complete(Unit) }
                setOnErrorListener { _, _, _ ->
                    done.complete(Unit)
                    true
                }
                prepare()
            }
            synchronized(playerLock) {
                activePlayer = player
                activeDone = done
                if (!focusMachine.userPaused && !focusMachine.pausedByTransientLoss) {
                    player.start()
                }
            }
            done.await()
        } finally {
            releaseActivePlayer()
            runCatching { tmp.delete() }
        }
    }

    private fun pauseMediaPlayerInternal() {
        synchronized(playerLock) {
            val p = activePlayer ?: return
            runCatching { if (p.isPlaying) p.pause() }
        }
    }

    private fun resumeMediaPlayerInternal() {
        synchronized(playerLock) {
            val p = activePlayer ?: return
            runCatching { if (!p.isPlaying) p.start() }
        }
    }

    private fun releaseActivePlayer() {
        val p: MediaPlayer?
        val d: CompletableDeferred<Unit>?
        synchronized(playerLock) {
            p = activePlayer
            d = activeDone
            activePlayer = null
            activeDone = null
        }
        d?.complete(Unit)
        if (p != null) {
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            audioFocusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                )
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusListener) }
        }
    }
}
