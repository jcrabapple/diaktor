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
        val sanitizedInitial = DatabaseSecretGuard.redactSecrets(initialText)
        val nextOverlay = if (isNewTurn) {
            LiveStreamOverlay(
                turnId = turnId,
                segment = 0,
                utf16Offset = sanitizedInitial.length,
                accumulatedText = sanitizedInitial,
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
                accumulatedText = if (prev.accumulatedText.isEmpty()) sanitizedInitial else prev.accumulatedText,
                utf16Offset = if (prev.accumulatedText.isEmpty()) sanitizedInitial.length else prev.utf16Offset,
                lastSeq = maxNullableSeq(prev.lastSeq, seq),
                replayEpoch = replayEpoch ?: prev.replayEpoch,
                updatedAtMs = nowMs,
            )
        }
        val nextLengths = if (isNewTurn && sanitizedInitial.isNotEmpty()) {
            mapOf(0 to sanitizedInitial.length)
        } else if (isNewTurn) {
            emptyMap()
        } else {
            existing!!.segmentLengths
        }
        buffers[key] = InternalSessionBuffer(
            overlay = nextOverlay,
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
        val sanitizedDelta = DatabaseSecretGuard.redactSecrets(deltaText)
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
        val baseSeen = if (currentEntry == null || resetForNewTurn) emptySet() else currentEntry.seenChunks
        val baseLengths = if (currentEntry == null || resetForNewTurn) emptyMap() else currentEntry.segmentLengths

        val resolvedTurnId = turnId ?: baseOverlay.turnId
        val resolvedSegment = segment ?: baseOverlay.segment

        var toAppend = sanitizedDelta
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
                utf16Offset + sanitizedDelta.length <= currentSegLen -> ""
                utf16Offset < currentSegLen -> sanitizedDelta.substring(currentSegLen - utf16Offset)
                else -> sanitizedDelta
            }
            val updatedSegLen = maxOf(currentSegLen, utf16Offset + sanitizedDelta.length)
            nextSeen = baseSeen + chunkKey
            nextLengths = baseLengths + (resolvedSegment to updatedSegLen)
            nextOffset = updatedSegLen
        } else {
            val updatedSegLen = (baseLengths[resolvedSegment] ?: baseOverlay.accumulatedText.length) + toAppend.length
            nextLengths = baseLengths + (resolvedSegment to updatedSegLen)
            nextOffset = updatedSegLen
        }

        val updatedOverlay = baseOverlay.copy(
            turnId = resolvedTurnId,
            segment = resolvedSegment,
            utf16Offset = nextOffset,
            accumulatedText = baseOverlay.accumulatedText + toAppend,
            renderedText = sanitizedRendered ?: baseOverlay.renderedText,
            lastSeq = maxNullableSeq(baseOverlay.lastSeq, seq),
            replayEpoch = replayEpoch ?: baseOverlay.replayEpoch,
            startedAtMs = if (baseOverlay.startedAtMs == 0L) nowMs else baseOverlay.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updatedOverlay,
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
        val sanitized = DatabaseSecretGuard.redactSecrets(deltaText)
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
        val updated = base.copy(
            reasoningText = base.reasoningText + sanitized,
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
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
        val sanitized = DatabaseSecretGuard.redactSecrets(deltaText)
        val entry = buffers[key]
        val base = entry?.overlay ?: LiveStreamOverlay(startedAtMs = nowMs, updatedAtMs = nowMs)
        val updated = base.copy(
            thinkingText = base.thinkingText + sanitized,
            lastSeq = maxNullableSeq(base.lastSeq, seq),
            replayEpoch = replayEpoch ?: base.replayEpoch,
            startedAtMs = if (base.startedAtMs == 0L) nowMs else base.startedAtMs,
            updatedAtMs = nowMs,
        )
        buffers[key] = InternalSessionBuffer(
            overlay = updated,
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
            buffers[key] = entry.copy(overlay = nextOverlay)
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
