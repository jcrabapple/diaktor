package com.hermes.android.data.repository

import android.content.Context
import com.hermes.android.database.security.DatabaseSecretGuard
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Disk-persisted per-chat unsent draft store keyed by `(serverId, profileName, sessionId)`.
 *
 * Security & performance invariants:
 * - Runs every persisted draft through [DatabaseSecretGuard.redactSecrets] before writing atomically
 *   to app-private storage (`filesDir/diaktor_drafts.json`).
 * - Production instances (`asyncPersist = true`) debounce flash writes (350ms) onto a single
 *   serialized daemon I/O thread so composer keystrokes never block the Main thread, and use atomic
 *   `tmp.renameTo(storageFile)` without deleting the existing file first (`PERF-B2` / `ARCH-H8`).
 */
class DraftStore(
    private val storageFile: File,
    private val asyncPersist: Boolean = false,
) {
    constructor(context: Context) : this(
        storageFile = File(context.applicationContext.filesDir, "diaktor_drafts.json"),
        asyncPersist = true,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val cache = ConcurrentHashMap<String, String>()
    private val _drafts = MutableStateFlow<Map<String, String>>(emptyMap())
    val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()

    private val writeLock = Any()
    private val pendingWrite = AtomicReference<ScheduledFuture<*>?>(null)

    init {
        loadFromDisk()
    }

    fun keyFor(serverId: String, profileName: String, sessionId: String?): String =
        "$serverId|$profileName|${sessionId.orEmpty()}"

    fun get(serverId: String, profileName: String, sessionId: String?): String =
        cache[keyFor(serverId, profileName, sessionId)].orEmpty()

    fun put(serverId: String, profileName: String, sessionId: String?, text: String) {
        val key = keyFor(serverId, profileName, sessionId)
        if (text.isBlank()) {
            if (cache.remove(key) != null) {
                publishAndSchedulePersist(immediate = false)
            }
            return
        }
        val safe = DatabaseSecretGuard.redactSecrets(text)
        if (cache[key] != safe) {
            cache[key] = safe
            publishAndSchedulePersist(immediate = false)
        }
    }

    fun clear(serverId: String, profileName: String, sessionId: String?) {
        val key = keyFor(serverId, profileName, sessionId)
        if (cache.remove(key) != null) {
            publishAndSchedulePersist(immediate = true)
        }
    }

    fun migrateNewChatDraft(serverId: String, profileName: String, newSessionId: String) {
        val newChatKey = keyFor(serverId, profileName, null)
        val existing = cache.remove(newChatKey) ?: return
        if (existing.isNotBlank()) {
            cache[keyFor(serverId, profileName, newSessionId)] = existing
        }
        publishAndSchedulePersist(immediate = true)
    }

    fun flush() {
        if (!asyncPersist) return
        pendingWrite.getAndSet(null)?.cancel(false)
        val snapshot = HashMap(cache)
        runCatching {
            ioExecutor.execute { persistSnapshot(snapshot) }
        }
    }

    fun sessionIdsWithDrafts(serverId: String, profileName: String): Set<String> {
        val prefix = "$serverId|$profileName|"
        return cache.entries
            .asSequence()
            .filter { it.key.startsWith(prefix) && it.value.isNotBlank() }
            .map { it.key.removePrefix(prefix) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun loadFromDisk() {
        if (!storageFile.exists()) return
        val raw = runCatching { storageFile.readText(Charsets.UTF_8) }.getOrNull() ?: return
        val decoded = runCatching { json.decodeFromString(mapSerializer, raw) }.getOrNull() ?: return
        cache.clear()
        decoded.forEach { (k, v) ->
            if (v.isNotBlank()) cache[k] = DatabaseSecretGuard.redactSecrets(v)
        }
        _drafts.value = HashMap(cache)
    }

    private fun publishAndSchedulePersist(immediate: Boolean) {
        val snapshot = HashMap(cache)
        _drafts.value = snapshot
        if (!asyncPersist) {
            persistSnapshot(snapshot)
            return
        }
        pendingWrite.getAndSet(null)?.cancel(false)
        if (immediate) {
            runCatching { ioExecutor.execute { persistSnapshot(HashMap(cache)) } }
        } else {
            val future = runCatching {
                ioExecutor.schedule(
                    { persistSnapshot(HashMap(cache)) },
                    PERSIST_DEBOUNCE_MS,
                    TimeUnit.MILLISECONDS,
                )
            }.getOrNull()
            pendingWrite.set(future)
        }
    }

    private fun persistSnapshot(snapshot: Map<String, String>) {
        synchronized(writeLock) {
            runCatching {
                val parent = storageFile.parentFile
                parent?.mkdirs()
                val encoded = json.encodeToString(mapSerializer, snapshot)
                val tmp = File(parent, "${storageFile.name}.${System.nanoTime()}.tmp")
                tmp.writeText(encoded, Charsets.UTF_8)
                // Atomic rename without deleting storageFile beforehand (eliminates crash data-loss window).
                if (!tmp.renameTo(storageFile)) {
                    tmp.copyTo(storageFile, overwrite = true)
                    tmp.delete()
                }
            }
        }
    }

    companion object {
        private const val PERSIST_DEBOUNCE_MS = 350L
        private val ioExecutor = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "diaktor-draft-io").apply { isDaemon = true }
        }
    }
}
