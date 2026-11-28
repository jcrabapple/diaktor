package com.hermes.android.data.repository

import android.content.Context
import com.hermes.android.database.security.DatabaseSecretGuard
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Disk-persisted per-chat unsent draft store keyed by `(serverId, profileName, sessionId)`.
 *
 * Security invariant: runs every persisted draft through [DatabaseSecretGuard.redactSecrets]
 * before writing atomically to app-private storage (`filesDir/diaktor_drafts.json`), ensuring
 * process death never wipes a composed prompt while keeping raw bearer tokens/tickets off disk.
 */
class DraftStore(
    private val storageFile: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "diaktor_drafts.json"))

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val cache = ConcurrentHashMap<String, String>()
    private val _drafts = MutableStateFlow<Map<String, String>>(emptyMap())
    val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()

    init {
        loadFromDisk()
    }

    fun keyFor(serverId: String, profileName: String, sessionId: String?): String =
        "$serverId|$profileName|${sessionId.orEmpty()}"

    fun get(serverId: String, profileName: String, sessionId: String?): String =
        cache[keyFor(serverId, profileName, sessionId)].orEmpty()

    fun put(serverId: String, profileName: String, sessionId: String?, text: String) {
        val key = keyFor(serverId, profileName, sessionId)
        val trimmed = text
        if (trimmed.isBlank()) {
            if (cache.remove(key) != null) {
                publishAndPersist()
            }
            return
        }
        val safe = DatabaseSecretGuard.redactSecrets(trimmed)
        if (cache[key] != safe) {
            cache[key] = safe
            publishAndPersist()
        }
    }

    fun clear(serverId: String, profileName: String, sessionId: String?) {
        val key = keyFor(serverId, profileName, sessionId)
        if (cache.remove(key) != null) {
            publishAndPersist()
        }
    }

    fun migrateNewChatDraft(serverId: String, profileName: String, newSessionId: String) {
        val newChatKey = keyFor(serverId, profileName, null)
        val existing = cache.remove(newChatKey) ?: return
        if (existing.isNotBlank()) {
            cache[keyFor(serverId, profileName, newSessionId)] = existing
        }
        publishAndPersist()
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

    private fun publishAndPersist() {
        val snapshot = HashMap(cache)
        _drafts.value = snapshot
        runCatching {
            storageFile.parentFile?.mkdirs()
            val encoded = json.encodeToString(mapSerializer, snapshot)
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(encoded, Charsets.UTF_8)
            if (storageFile.exists()) storageFile.delete()
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(encoded, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
