package com.hermes.android.audio.chained

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

private val StreamJson = Json { ignoreUnknownKeys = true }

/**
 * Stateful streaming filter that strips `<think>...</think>` blocks from incremental LLM deltas
 * so internal reasoning tokens are never spoken aloud by `/api/audio/speak-stream`.
 */
internal class ThinkBlockDeltaFilter {
    private val pending = StringBuilder()
    private var insideThink = false

    @Synchronized
    fun filter(delta: String): String {
        if (delta.isEmpty()) return ""
        pending.append(delta)
        val out = StringBuilder()
        while (pending.isNotEmpty()) {
            val s = pending.toString()
            if (insideThink) {
                val endIdx = s.indexOf("</think>", ignoreCase = true)
                if (endIdx >= 0) {
                    pending.delete(0, endIdx + "</think>".length)
                    insideThink = false
                } else {
                    // Keep last 8 chars in case `</think>` spans a delta boundary.
                    if (pending.length > 8) {
                        pending.delete(0, pending.length - 8)
                    }
                    break
                }
            } else {
                val startIdx = s.indexOf("<think", ignoreCase = true)
                if (startIdx >= 0) {
                    if (startIdx > 0) out.append(s, 0, startIdx)
                    val closeAngle = s.indexOf('>', startIdx)
                    if (closeAngle >= 0) {
                        pending.delete(0, closeAngle + 1)
                        insideThink = true
                    } else {
                        pending.delete(0, startIdx)
                        break
                    }
                } else {
                    // Keep up to 6 trailing chars if `<` might start `<think`.
                    val lastLt = s.lastIndexOf('<')
                    if (lastLt >= 0 && s.length - lastLt < 7) {
                        if (lastLt > 0) out.append(s, 0, lastLt)
                        pending.delete(0, lastLt)
                        break
                    } else {
                        out.append(s)
                        pending.setLength(0)
                    }
                }
            }
        }
        return out.toString()
    }

    @Synchronized
    fun flush(): String {
        if (insideThink) {
            pending.setLength(0)
            return ""
        }
        val rest = pending.toString()
        pending.setLength(0)
        return rest
    }
}

/**
 * Opens a live Hermes `/api/audio/speak-stream` WebSocket session backed by [AndroidStreamingMediaPcmPlayer].
 * Returns `null` if the socket cannot connect within [connectTimeoutMs] so the caller falls back cleanly.
 */
suspend fun openHermesStreamingTts(
    client: OkHttpClient,
    request: Request,
    pcmPlayer: AndroidStreamingMediaPcmPlayer,
    onSpeakingStarted: () -> Unit,
    onOutputRms: (Float) -> Unit,
    connectTimeoutMs: Long = 4_000L,
): StreamingTtsSession? {
    val opened = CompletableDeferred<Boolean>()
    val playbackDone = CompletableDeferred<Boolean>()
    val interrupted = AtomicBoolean(false)
    val socketClosed = AtomicBoolean(false)
    val playedAnyAudio = AtomicBoolean(false)
    val startedNotified = AtomicBoolean(false)
    val sentAnyText = AtomicBoolean(false)
    val thinkFilter = ThinkBlockDeltaFilter()
    val sessionGen = pcmPlayer.beginSession()

    val sampleRateHz = AtomicInteger(24_000)
    val channels = AtomicInteger(1)

    val ws = client.newWebSocket(
        request,
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!opened.isCompleted) opened.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (interrupted.get()) return
                val obj = runCatching { StreamJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                when (obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                    "start" -> {
                        obj["sample_rate"]?.jsonPrimitive?.intOrNull?.let { sampleRateHz.set(it) }
                        obj["channels"]?.jsonPrimitive?.intOrNull?.let { channels.set(it) }
                        if (startedNotified.compareAndSet(false, true)) {
                            onSpeakingStarted()
                        }
                    }
                    "end" -> {
                        val ok = playedAnyAudio.get() || !sentAnyText.get()
                        if (!playbackDone.isCompleted) playbackDone.complete(ok)
                    }
                    "fallback", "error" -> {
                        if (!playbackDone.isCompleted) playbackDone.complete(playedAnyAudio.get())
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (interrupted.get() || bytes.size == 0) return
                if (startedNotified.compareAndSet(false, true)) {
                    onSpeakingStarted()
                }
                val wrote = pcmPlayer.writePcm(
                    pcmBytes = bytes.toByteArray(),
                    sampleRateHz = sampleRateHz.get(),
                    channels = channels.get(),
                    expectedGeneration = sessionGen,
                    onRms = onOutputRms,
                )
                if (wrote) {
                    playedAnyAudio.set(true)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socketClosed.set(true)
                if (!opened.isCompleted) opened.complete(false)
                if (!playbackDone.isCompleted) {
                    playbackDone.complete(playedAnyAudio.get())
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socketClosed.set(true)
                if (!opened.isCompleted) opened.complete(false)
                if (!playbackDone.isCompleted) playbackDone.complete(playedAnyAudio.get())
            }
        },
    )

    val isOpen = try {
        withTimeoutOrNull(connectTimeoutMs) { opened.await() } == true
    } catch (ce: CancellationException) {
        runCatching { ws.cancel() }
        pcmPlayer.flushAndStop()
        throw ce
    }
    if (!isOpen) {
        runCatching { ws.cancel() }
        pcmPlayer.flushAndStop()
        return null
    }

    return object : StreamingTtsSession {
        override fun sendTextDelta(delta: String) {
            if (interrupted.get() || delta.isEmpty()) return
            val filtered = thinkFilter.filter(delta)
            if (filtered.isEmpty()) return
            sentAnyText.set(true)
            val payload = buildJsonObject { put("text", filtered) }.toString()
            ws.send(payload)
        }

        override suspend fun finishAndAwaitPlayback(): Boolean {
            if (interrupted.get()) return true
            if (socketClosed.get()) return playedAnyAudio.get()
            val tail = thinkFilter.flush()
            if (tail.isNotEmpty()) {
                sentAnyText.set(true)
                ws.send(buildJsonObject { put("text", tail) }.toString())
            }
            if (!ws.send(buildJsonObject { put("done", true) }.toString())) {
                return playedAnyAudio.get()
            }
            val ok = withTimeoutOrNull(120_000L) { playbackDone.await() } ?: playedAnyAudio.get()
            runCatching { ws.close(1000, "done") }
            if (interrupted.get()) {
                pcmPlayer.flushAndStop()
            }
            return ok
        }

        override fun interrupt() {
            if (interrupted.compareAndSet(false, true)) {
                pcmPlayer.flushAndStop()
                runCatching { ws.send(buildJsonObject { put("stop", true) }.toString()) }
                runCatching { ws.close(1000, "interrupt") }
                if (!playbackDone.isCompleted) playbackDone.complete(true)
            }
        }
    }
}

/**
 * Opens a live Hermes `/api/audio/transcribe-stream` WebSocket session for real-time partial and
 * final speech transcription while the user speaks.
 */
suspend fun openHermesStreamingStt(
    client: OkHttpClient,
    request: Request,
    sampleRateHz: Int = 16_000,
    onPartialTranscript: (String) -> Unit,
    connectTimeoutMs: Long = 3_000L,
): StreamingSttSession? {
    val opened = CompletableDeferred<Boolean>()
    val finalTranscript = CompletableDeferred<String>()
    val closed = AtomicBoolean(false)
    val sendLock = Any()
    val preOpenQueue = ArrayDeque<ByteArray>()
    var preOpenBytes = 0
    val isReady = AtomicBoolean(false)

    val ws = client.newWebSocket(
        request,
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(buildJsonObject { put("sample_rate", sampleRateHz) }.toString())
                synchronized(sendLock) {
                    isReady.set(true)
                    while (preOpenQueue.isNotEmpty()) {
                        val chunk = preOpenQueue.removeFirst()
                        webSocket.send(chunk.toByteString())
                    }
                    preOpenBytes = 0
                }
                if (!opened.isCompleted) opened.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (closed.get()) return
                val obj = runCatching { StreamJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                when (obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                    "partial" -> {
                        val partial = obj["text"]?.jsonPrimitive?.contentOrNull
                            ?: obj["transcript"]?.jsonPrimitive?.contentOrNull
                            ?: ""
                        if (partial.isNotBlank()) {
                            onPartialTranscript(partial)
                        }
                    }
                    "final" -> {
                        val transcript = obj["transcript"]?.jsonPrimitive?.contentOrNull
                            ?: obj["text"]?.jsonPrimitive?.contentOrNull
                            ?: ""
                        if (!finalTranscript.isCompleted) finalTranscript.complete(transcript.trim())
                    }
                    "error" -> {
                        if (!finalTranscript.isCompleted) finalTranscript.complete("")
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!opened.isCompleted) opened.complete(false)
                if (!finalTranscript.isCompleted) finalTranscript.complete("")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!opened.isCompleted) opened.complete(false)
                if (!finalTranscript.isCompleted) finalTranscript.complete("")
            }
        },
    )

    val ok = try {
        withTimeoutOrNull(connectTimeoutMs) { opened.await() } == true
    } catch (ce: CancellationException) {
        runCatching { ws.cancel() }
        throw ce
    }
    if (!ok) {
        runCatching { ws.cancel() }
        return null
    }

    return object : StreamingSttSession {
        override fun sendPcm(pcmBytes: ByteArray) {
            if (closed.get() || pcmBytes.isEmpty()) return
            synchronized(sendLock) {
                if (closed.get()) return
                if (isReady.get()) {
                    ws.send(pcmBytes.toByteString())
                } else if (preOpenBytes + pcmBytes.size <= 96_000) {
                    preOpenQueue.addLast(pcmBytes.copyOf())
                    preOpenBytes += pcmBytes.size
                }
            }
        }

        override suspend fun finishAndGetTranscript(): String {
            if (closed.get()) return ""
            runCatching { ws.send(buildJsonObject { put("eos", true) }.toString()) }
            val result = withTimeoutOrNull(6_000L) { finalTranscript.await() }.orEmpty()
            closed.set(true)
            runCatching { ws.close(1000, "done") }
            return result
        }

        override fun cancel() {
            if (closed.compareAndSet(false, true)) {
                synchronized(sendLock) {
                    preOpenQueue.clear()
                    preOpenBytes = 0
                }
                if (!finalTranscript.isCompleted) finalTranscript.complete("")
                runCatching { ws.close(1000, "cancel") }
            }
        }
    }
}
