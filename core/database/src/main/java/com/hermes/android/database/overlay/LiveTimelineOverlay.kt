package com.hermes.android.database.overlay

import com.hermes.android.database.SessionKey
import com.hermes.android.database.security.DatabaseSecretGuard
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class InFlightToolState(
    val toolId: String,
    val name: String,
    val argsJson: String? = null,
    val preview: String? = null,
    val progress: Double = 0.0,
    val total: Double? = null,
    val percent: Int? = null,
    val message: String? = null,
    val startedAtMs: Long,
    val updatedAtMs: Long = startedAtMs,
)

data class LiveStreamOverlay(
    val turnId: String? = null,
    val segment: Int = 0,
    val utf16Offset: Int = 0,
    val accumulatedText: String = "",
    val renderedText: String? = null,
    val reasoningText: String = "",
    val thinkingText: String = "",
    val displayKind: String? = null,
    val inFlightTools: Map<String, InFlightToolState> = emptyMap(),
    val lastSeq: Long? = null,
    val replayEpoch: String? = null,
    val startedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    val hasDraftContent: Boolean
        get() = accumulatedText.isNotEmpty() ||
            reasoningText.isNotEmpty() ||
            thinkingText.isNotEmpty() ||
            inFlightTools.isNotEmpty()
}

/**
 * Volatile in-memory `StateFlow` overlay coalescing `message.delta`, `reasoning.delta`,
 * `thinking.delta`, and `tool.start` / `tool.progress` chunks (`WAVE2_ANDROID_SPEC.md` §4.3).
 *
 * Zero SQLite writes occur while chunks stream here; `HermesDatabaseStore` flushes to Room only on
 * `message.interim`, `message.complete`, `tool.complete`, `voice.transcript.append` ack, or
 * `onLifecyclePause`.
 */
class LiveTimelineOverlay {

    private data class DeltaChunkKey(
        val turnId: String?,
        val segment: Int,
        val utf16Offset: Int,
    )

    private class InternalSessionBuffer(
        var overlay: LiveStreamOverlay,
        val rawAccumulated: StringBuilder = StringBuilder(),
        val redactedAccumulated: StringBuilder = StringBuilder(),
        val rawReasoning: StringBuilder = StringBuilder(),
        val rawThinking: StringBuilder = StringBuilder(),
        val seenChunks: HashSet<DeltaChunkKey> = HashSet(),
        val segmentLengths: HashMap<Int, Int> = HashMap(),
    ) {
        val rawAccumulatedText: String get() = rawAccumulated.toString()
        val rawReasoningText: String get() = rawReasoning.toString()
        val rawThinkingText: String get() = rawThinking.toString()
    }

    private fun appendRedactedWindow(
        redactedBuf: StringBuilder,
        toAppend: String,
    ): String {
        if (toAppend.isEmpty()) return redactedBuf.toString()
        val windowStart = (redactedBuf.length - REDACT_OVERLAP_WINDOW).coerceAtLeast(0)
        val tail = redactedBuf.substring(windowStart) + toAppend
        val redactedTail = DatabaseSecretGuard.redactSecrets(tail)
        redactedBuf.replace(windowStart, redactedBuf.length, redactedTail)
        return redactedBuf.toString()
    }

    private val lock = Any()
    private val buffers = LinkedHashMap<SessionKey, InternalSessionBuffer>()
    private val _overlays = MutableStateFlow<Map<SessionKey, LiveStreamOverlay>>(emptyMap())

    val overlays: StateFlow<Map<SessionKey, LiveStreamOverlay>> = _overlays.asStateFlow()

    fun observeSession(key: SessionKey): Flow<LiveStreamOverlay?> =
        _overlays.map { it[key] }.distinctUntilChanged()

    fun snapshotSession(key: SessionKey): LiveStreamOverlay? =
        synchronized(lock) { buffers[key]?.overlay }

    fun snapshotAll(): Map<SessionKey, LiveStreamOverlay> =
        synchronized(lock) { _overlays.value }

    fun onMessageStart(
        key: SessionKey,
        turnId: String? = null,
        initialText: String? = null,
        displayKind: String? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val existing = buffers[key]
        val isNewTurn = existing == null || (turnId != null && existing.overlay.turnId != null && existing.overlay.turnId != turnId)
        val rawInitial = initialText.orEmpty()
        val redactedAcc = DatabaseSecretGuard.redactSecrets(rawInitial)
        val buf = if (isNewTurn) {
            InternalSessionBuffer(
                overlay = LiveStreamOverlay(
                    turnId = turnId,
                    segment = 0,
                    utf16Offset = rawInitial.length,
                    accumulatedText = redactedAcc,
                    displayKind = displayKind,
                    inFlightTools = existing?.overlay?.inFlightTools.orEmpty(),
                    lastSeq = maxNullableSeq(existing?.overlay?.lastSeq, seq),
                    replayEpoch = replayEpoch ?: existing?.overlay?.replayEpoch,
                    startedAtMs = nowMs,
                    updatedAtMs = nowMs,
                ),
            ).apply {
                rawAccumulated.append(rawInitial)
                redactedAccumulated.append(redactedAcc)
                if (rawInitial.isNotEmpty()) segmentLengths[0] = rawInitial.length
            }
        } else {
            val existingBuf = existing!!
            if (existingBuf.rawAccumulated.isEmpty() && rawInitial.isNotEmpty()) {
                existingBuf.rawAccumulated.append(rawInitial)
                existingBuf.redactedAccumulated.append(redactedAcc)
                existingBuf.segmentLengths[0] = rawInitial.length
            }
            val prev = existingBuf.overlay
            existingBuf.overlay = prev.copy(
                turnId = turnId ?: prev.turnId,
                displayKind = displayKind ?: prev.displayKind,
                accumulatedText = existingBuf.redactedAccumulated.toString(),
                utf16Offset = if (prev.utf16Offset == 0) rawInitial.length else prev.utf16Offset,
                lastSeq = maxNullableSeq(prev.lastSeq, seq),
                replayEpoch = replayEpoch ?: prev.replayEpoch,
                updatedAtMs = nowMs,
            )
            existingBuf
        }
        buffers[key] = buf
        publishLocked()
    }

    fun onMessageDelta(
        key: SessionKey,
        deltaText: String,
        turnId: String? = null,
        segment: Int? = null,
        utf16Offset: Int? = null,
        rendered: String? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val sanitizedRendered = DatabaseSecretGuard.redactNullable(rendered)

        val currentEntry = buffers[key]
        val resetForNewTurn = currentEntry != null &&
            turnId != null &&
            currentEntry.overlay.turnId != null &&
            currentEntry.overlay.turnId != turnId

        val buf = if (currentEntry == null || resetForNewTurn) {
            InternalSessionBuffer(
                overlay = LiveStreamOverlay(
                    turnId = turnId,
                    inFlightTools = currentEntry?.overlay?.inFlightTools.orEmpty(),
                    startedAtMs = nowMs,
                    updatedAtMs = nowMs,
                )
            ).also { buffers[key] = it }
        } else {
            currentEntry
        }
        val baseOverlay = buf.overlay
        val resolvedTurnId = turnId ?: baseOverlay.turnId
        val resolvedSegment = segment ?: baseOverlay.segment

        // Compute UTF-16 dedup/overlap strictly on raw (unredacted) lengths so redaction length
        // changes never shift offsets, then redact using a trailing overlap window (`PERF-H1`) so
        // secrets split across adjacent deltas are caught in O(1) amortized time per delta.
        var toAppend = deltaText
        val nextOffset: Int
        if (utf16Offset != null) {
            val chunkKey = DeltaChunkKey(
                turnId = resolvedTurnId,
                segment = resolvedSegment,
                utf16Offset = utf16Offset,
            )
            if (!buf.seenChunks.add(chunkKey)) {
                return@synchronized
            }
            val currentSegLen = buf.segmentLengths[resolvedSegment] ?: 0
            toAppend = when {
                utf16Offset + deltaText.length <= currentSegLen -> ""
                utf16Offset < currentSegLen -> deltaText.substring(currentSegLen - utf16Offset)
                else -> deltaText
            }
            val updatedSegLen = maxOf(currentSegLen, utf16Offset + deltaText.length)
            buf.segmentLengths[resolvedSegment] = updatedSegLen
            nextOffset = updatedSegLen
        } else {
            val updatedSegLen = (buf.segmentLengths[resolvedSegment] ?: buf.rawAccumulated.length) + toAppend.length
            buf.segmentLengths[resolvedSegment] = updatedSegLen
            nextOffset = updatedSegLen
        }

        buf.rawAccumulated.append(toAppend)
        val redactedAcc = appendRedactedWindow(buf.redactedAccumulated, toAppend)
        buf.overlay = baseOverlay.copy(
            turnId = resolvedTurnId,
            segment = resolvedSegment,
            utf16Offset = nextOffset,
            accumulatedText = redactedAcc,
            renderedText = sanitizedRendered ?: baseOverlay.renderedText,
            lastSeq = maxNullableSeq(baseOverlay.lastSeq, seq),
            replayEpoch = replayEpoch ?: baseOverlay.replayEpoch,
            startedAtMs = if (baseOverlay.startedAtMs == 0L) nowMs else baseOverlay.startedAtMs,
            updatedAtMs = nowMs,
        )
        publishLocked()
    }

    fun onReasoningDelta(
        key: SessionKey,
        deltaText: String,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val buf = buffers.getOrPut(key) {
            InternalSessionBuffer(overlay = LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs))
        }
        buf.rawReasoning.append(deltaText)
        val base = buf.overlay
        buf.overlay = base.copy(
            reasoningText = DatabaseSecretGuard.redactSecrets(buf.rawReasoning.toString()),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        publishLocked()
    }

    fun onThinkingDelta(
        key: SessionKey,
        deltaText: String,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val buf = buffers.getOrPut(key) {
            InternalSessionBuffer(overlay = LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs))
        }
        buf.rawThinking.append(deltaText)
        val base = buf.overlay
        buf.overlay = base.copy(
            thinkingText = DatabaseSecretGuard.redactSecrets(buf.rawThinking.toString()),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        publishLocked()
    }

    fun onToolStart(
        key: SessionKey,
        toolId: String,
        name: String,
        argsJson: String? = null,
        preview: String? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val buf = buffers.getOrPut(key) {
            InternalSessionBuffer(overlay = LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs))
        }
        val base = buf.overlay
        val toolState = InFlightToolState(
            toolId = toolId,
            name = name,
            argsJson = DatabaseSecretGuard.redactToolArgs(name, argsJson),
            preview = DatabaseSecretGuard.redactNullable(preview),
            startedAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        buf.overlay = base.copy(
            inFlightTools = base.inFlightTools + (toolId to toolState),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        publishLocked()
    }

    fun onToolProgress(
        key: SessionKey,
        toolId: String,
        name: String,
        progress: Double,
        total: Double? = null,
        percent: Int? = null,
        message: String? = null,
        seq: Long? = null,
        replayEpoch: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val buf = buffers.getOrPut(key) {
            InternalSessionBuffer(overlay = LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs))
        }
        val base = buf.overlay
        val existingTool = base.inFlightTools[toolId]
        val updatedTool = InFlightToolState(
            toolId = toolId,
            name = name,
            argsJson = existingTool?.argsJson,
            preview = existingTool?.preview,
            progress = progress,
            total = total ?: existingTool?.total,
            percent = percent ?: existingTool?.percent,
            message = DatabaseSecretGuard.redactNullable(message) ?: existingTool?.message,
            startedAtMs = existingTool?.startedAtMs ?: nowMs,
            updatedAtMs = nowMs,
        )
        buf.overlay = base.copy(
            inFlightTools = base.inFlightTools + (toolId to updatedTool),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        publishLocked()
    }

    fun consumeTool(key: SessionKey, toolId: String): InFlightToolState? = synchronized(lock) {
        val entry = buffers[key] ?: return@synchronized null
        val tool = entry.overlay.inFlightTools[toolId] ?: return@synchronized null
        val remainingTools = entry.overlay.inFlightTools - toolId
        val nextOverlay = entry.overlay.copy(inFlightTools = remainingTools)
        if (!nextOverlay.hasDraftContent) {
            buffers.remove(key)
        } else {
            entry.overlay = nextOverlay
        }
        publishLocked()
        tool
    }

    fun clearSegmentText(key: SessionKey): LiveStreamOverlay? = synchronized(lock) {
        val entry = buffers[key] ?: return@synchronized null
        val prior = entry.overlay
        val nextOverlay = prior.copy(
            accumulatedText = "",
            renderedText = null,
            utf16Offset = 0,
        )
        if (!nextOverlay.hasDraftContent) {
            buffers.remove(key)
        } else {
            entry.overlay = nextOverlay
            entry.rawAccumulated.setLength(0)
            entry.redactedAccumulated.setLength(0)
        }
        publishLocked()
        prior
    }

    fun clearTurn(key: SessionKey, turnId: String? = null): LiveStreamOverlay? = synchronized(lock) {
        val entry = buffers[key] ?: return@synchronized null
        if (turnId != null && entry.overlay.turnId != null && entry.overlay.turnId != turnId) {
            return@synchronized null
        }
        val prior = entry.overlay
        if (prior.inFlightTools.isEmpty()) {
            buffers.remove(key)
        } else {
            buffers[key] = InternalSessionBuffer(
                overlay = LiveStreamOverlay(
                    inFlightTools = prior.inFlightTools,
                    lastSeq = prior.lastSeq,
                    replayEpoch = prior.replayEpoch,
                    startedAtMs = prior.startedAtMs,
                    updatedAtMs = prior.updatedAtMs,
                ),
            )
        }
        publishLocked()
        prior
    }

    fun clearSession(key: SessionKey) = synchronized(lock) {
        if (buffers.remove(key) != null) {
            publishLocked()
        }
    }

    fun clearServer(serverId: String) = synchronized(lock) {
        val keysToRemove = buffers.keys.filter { it.serverId == serverId }
        if (keysToRemove.isNotEmpty()) {
            keysToRemove.forEach(buffers::remove)
            publishLocked()
        }
    }

    private fun publishLocked() {
        _overlays.value = buffers.mapValues { (_, v) -> v.overlay }
    }

    private fun maxNullableSeq(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    companion object {
        private const val REDACT_OVERLAP_WINDOW = 256
    }
}
