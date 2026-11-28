package com.hermes.android.data.repository

import android.content.Context
import com.hermes.android.protocol.model.CompletionItem
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Atomic disk-backed per-command usage counter for ranking `/` slash autocomplete suggestions
 * so frequently used commands surface first while preserving original tie ordering.
 */
class SlashUsageStore private constructor(
    private val storeFile: File,
) {
    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val lock = Any()
    private val counts = ConcurrentHashMap<String, Int>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    private data class Payload(
        val counts: Map<String, Int> = emptyMap(),
    )

    init {
        loadFromDisk()
    }

    fun recordUse(rawCommand: String) {
        val key = normalizeCommand(rawCommand) ?: return
        synchronized(lock) {
            counts[key] = (counts[key] ?: 0) + 1
            persistLocked()
        }
    }

    fun snapshot(): Map<String, Int> = HashMap(counts)

    fun rankCompletions(items: List<CompletionItem>): List<CompletionItem> =
        rankCompletions(items, snapshot())

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storeFile.exists()) return
            runCatching {
                val decoded = json.decodeFromString(Payload.serializer(), storeFile.readText())
                counts.clear()
                for ((cmd, count) in decoded.counts) {
                    val key = normalizeCommand(cmd)
                    if (key != null && count > 0) {
                        counts[key] = count
                    }
                }
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            storeFile.parentFile?.mkdirs()
            val encoded = json.encodeToString(Payload(counts = HashMap(counts)))
            val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
            tmp.writeText(encoded)
            if (!tmp.renameTo(storeFile)) {
                tmp.copyTo(storeFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val FILE_NAME = "diaktor_slash_usage.json"

        internal fun forFile(file: File): SlashUsageStore = SlashUsageStore(file)

        fun normalizeCommand(raw: String): String? {
            val token = raw.trim().substringBefore(' ').lowercase(Locale.ROOT)
            if (!token.startsWith("/") || token.length < 2) return null
            return token
        }

        /**
         * Sorts [items] by descending local usage count while preserving relative order on ties.
         */
        fun rankCompletions(
            items: List<CompletionItem>,
            usageCounts: Map<String, Int>,
        ): List<CompletionItem> {
            if (items.size <= 1 || usageCounts.isEmpty()) return items
            return items
                .withIndex()
                .sortedWith(
                    compareByDescending<IndexedValue<CompletionItem>> { (_, item) ->
                        val key = normalizeCommand(item.text)
                        if (key != null) usageCounts[key] ?: 0 else 0
                    }.thenBy { it.index }
                )
                .map { it.value }
        }
    }
}
