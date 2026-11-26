package com.hermes.android.protocol.ws

/**
 * Bounded LRU tracker (`REPLAY_CURSOR_MAX = 256`) for per-session `(replayEpoch, lastSeq)` watermarks
 * (`WAVE2_ANDROID_SPEC.md` §3.4.1).
 */
class ReplayCursorTracker(
    private val maxEntries: Int = REPLAY_CURSOR_MAX,
) {
    data class EvictedCursor(
        val sessionId: String,
        val cursor: ReplayCursor,
    )

    sealed interface SeqDecision {
        data class Accept(val evicted: EvictedCursor? = null) : SeqDecision
        data object DuplicateOrStale : SeqDecision
    }

    private val lock = Any()
    private val lru = LinkedHashMap<String, ReplayCursor>(16, 0.75f, true)

    fun seedCursor(sessionId: String, replayEpoch: String?, lastSeq: Long): EvictedCursor? = synchronized(lock) {
        if (sessionId.isBlank()) return null
        val existing = lru[sessionId]
        val nextCursor = if (existing != null && existing.replayEpoch == replayEpoch) {
            ReplayCursor(replayEpoch = replayEpoch, lastSeq = maxOf(existing.lastSeq, lastSeq))
        } else {
            ReplayCursor(replayEpoch = replayEpoch, lastSeq = lastSeq.coerceAtLeast(0L))
        }
        lru[sessionId] = nextCursor
        evictOverflowLocked()
    }

    fun evaluateAndAdvance(
        sessionId: String,
        replayEpoch: String?,
        seq: Long?,
    ): SeqDecision = synchronized(lock) {
        if (sessionId.isBlank() || seq == null) {
            return SeqDecision.Accept(null)
        }
        val current = lru[sessionId]
        if (current != null) {
            val epochMatches = current.replayEpoch == null || replayEpoch == null || current.replayEpoch == replayEpoch
            if (epochMatches && seq <= current.lastSeq) {
                return SeqDecision.DuplicateOrStale
            }
        }
        val resolvedEpoch = replayEpoch ?: current?.replayEpoch
        lru[sessionId] = ReplayCursor(replayEpoch = resolvedEpoch, lastSeq = seq)
        SeqDecision.Accept(evictOverflowLocked())
    }

    fun resetForGap(sessionId: String, newEpoch: String?): EvictedCursor? = synchronized(lock) {
        if (sessionId.isBlank()) return null
        lru[sessionId] = ReplayCursor(replayEpoch = newEpoch, lastSeq = 0L)
        evictOverflowLocked()
    }

    fun get(sessionId: String): ReplayCursor? = synchronized(lock) {
        lru[sessionId]
    }

    fun remove(sessionId: String): ReplayCursor? = synchronized(lock) {
        lru.remove(sessionId)
    }

    fun clear() = synchronized(lock) {
        lru.clear()
    }

    fun snapshot(): Map<String, ReplayCursor> = synchronized(lock) {
        LinkedHashMap(lru)
    }

    private fun evictOverflowLocked(): EvictedCursor? {
        if (lru.size <= maxEntries) return null
        val eldest = lru.entries.iterator().next()
        lru.remove(eldest.key)
        return EvictedCursor(sessionId = eldest.key, cursor = eldest.value)
    }

    companion object {
        const val REPLAY_CURSOR_MAX = 256
    }
}
