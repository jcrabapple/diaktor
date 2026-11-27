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

    private data class InternalSessionBuffer(
        val overlay: LiveStreamOverlay,
        val rawAccumulatedText: String = "",
        val rawReasoningText: String = "",
        val rawThinkingText: String = "",
        val seenChunks: Set<DeltaChunkKey> = emptySet(),
        val segmentLengths: Map<Int, Int> = emptyMap(),
    )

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
        val nextRawAcc = if (isNewTurn) {
            rawInitial
        } else {
            if (existing!!.rawAccumulatedText.isEmpty()) rawInitial else existing.rawAccumulatedText
        }
        val nextRawReason = if (isNewTurn) "" else existing!!.rawReasoningText
        val nextRawThink = if (isNewTurn) "" else existing!!.rawThinkingText
        val redactedAcc = DatabaseSecretGuard.redactSecrets(nextRawAcc)
        val nextOverlay = if (isNewTurn) {
            LiveStreamOverlay(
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
            )
        } else {
            val prev = existing!!.overlay
            prev.copy(
                turnId = turnId ?: prev.turnId,
                displayKind = displayKind ?: prev.displayKind,
                accumulatedText = redactedAcc,
                utf16Offset = if (existing.rawAccumulatedText.isEmpty()) rawInitial.length else prev.utf16Offset,
                lastSeq = maxNullableSeq(prev.lastSeq, seq),
                replayEpoch = replayEpoch ?: prev.replayEpoch,
                updatedAtMs = nowMs,
            )
        }
        val nextLengths = if (isNewTurn && rawInitial.isNotEmpty()) {
            mapOf(0 to rawInitial.length)
        } else if (isNewTurn) {
            emptyMap()
        } else if (existing!!.rawAccumulatedText.isEmpty() && rawInitial.isNotEmpty()) {
            existing.segmentLengths + (0 to rawInitial.length)
        } else {
            existing.segmentLengths
        }
        buffers[key] = InternalSessionBuffer(
            overlay = nextOverlay,
            rawAccumulatedText = nextRawAcc,
            rawReasoningText = nextRawReason,
            rawThinkingText = nextRawThink,
            seenChunks = if (isNewTurn) emptySet() else existing!!.seenChunks,
            segmentLengths = nextLengths,
        )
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

        val baseOverlay = if (currentEntry == null || resetForNewTurn) {
            LiveStreamOverlay(
                turnId = turnId,
                inFlightTools = currentEntry?.overlay?.inFlightTools.orEmpty(),
                startedAtMs = nowMs,
                updatedAtMs = nowMs,
            )
        } else {
            currentEntry.overlay
        }
        val baseRawAcc = if (currentEntry == null || resetForNewTurn) "" else currentEntry.rawAccumulatedText
        val baseRawReason = if (currentEntry == null || resetForNewTurn) "" else currentEntry.rawReasoningText
        val baseRawThink = if (currentEntry == null || resetForNewTurn) "" else currentEntry.rawThinkingText
        val baseSeen = if (currentEntry == null || resetForNewTurn) emptySet() else currentEntry.seenChunks
        val baseLengths = if (currentEntry == null || resetForNewTurn) emptyMap() else currentEntry.segmentLengths

        val resolvedTurnId = turnId ?: baseOverlay.turnId
        val resolvedSegment = segment ?: baseOverlay.segment

        // Compute UTF-16 dedup/overlap strictly on raw (unredacted) text so redaction length changes
        // never shift offsets, then redact the full accumulated buffer so secrets split across
        // adjacent deltas are always caught before exposure or persistence (P1-9).
        var toAppend = deltaText
        var nextSeen = baseSeen
        var nextLengths = baseLengths
        var nextOffset = baseOverlay.utf16Offset

        if (utf16Offset != null) {
            val chunkKey = DeltaChunkKey(
                turnId = resolvedTurnId,
                segment = resolvedSegment,
                utf16Offset = utf16Offset,
            )
            if (chunkKey in baseSeen) {
                return@synchronized
            }
            val currentSegLen = baseLengths[resolvedSegment] ?: 0
            toAppend = when {
                utf16Offset + deltaText.length <= currentSegLen -> ""
                utf16Offset < currentSegLen -> deltaText.substring(currentSegLen - utf16Offset)
                else -> deltaText
            }
            val updatedSegLen = maxOf(currentSegLen, utf16Offset + deltaText.length)
            nextSeen = baseSeen + chunkKey
            nextLengths = baseLengths + (resolvedSegment to updatedSegLen)
            nextOffset = updatedSegLen
        } else {
            val updatedSegLen = (baseLengths[resolvedSegment] ?: baseRawAcc.length) + toAppend.length
            nextLengths = baseLengths + (resolvedSegment to updatedSegLen)
            nextOffset = updatedSegLen
        }

        val nextRawAcc = baseRawAcc + toAppend
        val updatedOverlay = baseOverlay.copy(
            turnId = resolvedTurnId,
            segment = resolvedSegment,
            utf16Offset = nextOffset,
            accumulatedText = DatabaseSecretGuard.redactSecrets(nextRawAcc),
            renderedText = sanitizedRendered ?: baseOverlay.renderedText,
            lastSeq = maxNullableSeq(baseOverlay.lastSeq, seq),
            replayEpoch = replayEpoch ?: baseOverlay.replayEpoch,
            startedAtMs = if (baseOverlay.startedAtMs == 0L) nowMs else baseOverlay.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updatedOverlay,
            rawAccumulatedText = nextRawAcc,
            rawReasoningText = baseRawReason,
            rawThinkingText = baseRawThink,
            seenChunks = nextSeen,
            segmentLengths = nextLengths,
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
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
        val nextRawReason = (entry?.rawReasoningText.orEmpty()) + deltaText
        val updated = base.copy(
            reasoningText = DatabaseSecretGuard.redactSecrets(nextRawReason),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
            rawAccumulatedText = entry?.rawAccumulatedText.orEmpty(),
            rawReasoningText = nextRawReason,
            rawThinkingText = entry?.rawThinkingText.orEmpty(),
            seenChunks = entry?.seenChunks.orEmpty(),
            segmentLengths = entry?.segmentLengths.orEmpty(),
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
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
        val nextRawThink = (entry?.rawThinkingText.orEmpty()) + deltaText
        val updated = base.copy(
            thinkingText = DatabaseSecretGuard.redactSecrets(nextRawThink),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
            rawAccumulatedText = entry?.rawAccumulatedText.orEmpty(),
            rawReasoningText = entry?.rawReasoningText.orEmpty(),
            rawThinkingText = nextRawThink,
            seenChunks = entry?.seenChunks.orEmpty(),
            segmentLengths = entry?.segmentLengths.orEmpty(),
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
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
        val toolState = InFlightToolState(
            toolId = toolId,
            name = name,
            argsJson = DatabaseSecretGuard.redactNullable(argsJson),
            preview = DatabaseSecretGuard.redactNullable(preview),
            startedAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        val updated = base.copy(
            inFlightTools = base.inFlightTools + (toolId to toolState),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
            rawAccumulatedText = entry?.rawAccumulatedText.orEmpty(),
            rawReasoningText = entry?.rawReasoningText.orEmpty(),
            rawThinkingText = entry?.rawThinkingText.orEmpty(),
            seenChunks = entry?.seenChunks.orEmpty(),
            segmentLengths = entry?.segmentLengths.orEmpty(),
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
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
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
        val updated = base.copy(
            inFlightTools = base.inFlightTools + (toolId to updatedTool),
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
            rawAccumulatedText = entry?.rawAccumulatedText.orEmpty(),
            rawReasoningText = entry?.rawReasoningText.orEmpty(),
            rawThinkingText = entry?.rawThinkingText.orEmpty(),
            seenChunks = entry?.seenChunks.orEmpty(),
            segmentLengths = entry?.segmentLengths.orEmpty(),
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
            buffers[key] = entry.copy(overlay = nextOverlay)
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
            buffers[key] = entry.copy(
                overlay = nextOverlay,
                rawAccumulatedText = "",
            )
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
}
