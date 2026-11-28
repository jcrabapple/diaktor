package com.hermes.android.os

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.hermes.android.HermesApplication
import com.hermes.android.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translucent Android Share Sheet receiver (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`).
 *
 * Copies any shared `content://` URIs into private app cache immediately before temporary read
 * grants expire, resolves Direct Share shortcut targets when present, stages the payload in
 * [HermesApplication.stageSharedDraft], and hands off to `MainActivity` without auto-sending.
 */
class ShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HermesApplication
        val incoming = intent ?: run {
            finish()
            return
        }

        val combinedText = SharePayloadExtractor.combineSharedText(
            subject = incoming.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            text = incoming.getCharSequenceExtra(Intent.EXTRA_TEXT),
        )
        val uris: List<Uri> = when (incoming.action) {
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java))
            else -> emptyList()
        }

        val shortcutId = incoming.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
        val shortcutIntent = shortcutId?.let { id ->
            runCatching {
                ShortcutManagerCompat.getDynamicShortcuts(this).firstOrNull { it.id == id }?.intent
            }.getOrNull()
        }
        val targetSessionId = shortcutIntent?.getStringExtra(DiaktorLaunchIntents.EXTRA_SESSION_ID)
        val targetProfileName = shortcutIntent?.getStringExtra(DiaktorLaunchIntents.EXTRA_PROFILE_NAME)
        val targetSessionTitle = shortcutIntent?.getStringExtra(DiaktorLaunchIntents.EXTRA_SESSION_TITLE)

        app.appScope.launch(Dispatchers.IO) {
            val sharedDir = File(cacheDir, SHARED_CACHE_DIR).apply { mkdirs() }
            SharePayloadExtractor.pruneStaleCacheFiles(sharedDir)

            val skippedNames = mutableListOf<String>()
            val attachments = uris
                .take(SharePayloadExtractor.MAX_SHARED_FILES)
                .mapNotNull { uri -> copyUriToPrivateCache(uri, sharedDir, skippedNames) }

            withContext(Dispatchers.Main) {
                if (skippedNames.isNotEmpty()) {
                    val maxMb = SharePayloadExtractor.MAX_ATTACHMENT_BYTES / (1024L * 1024L)
                    Toast.makeText(
                        applicationContext,
                        getString(R.string.share_files_skipped, skippedNames.joinToString(", "), maxMb),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                val draft = SharedDraft(
                    text = combinedText,
                    attachments = attachments,
                    targetSessionId = targetSessionId,
                    targetProfileName = targetProfileName,
                    targetSessionTitle = targetSessionTitle,
                )
                if (!draft.isEmpty) {
                    app.stageSharedDraft(draft)
                    startActivity(DiaktorLaunchIntents.openSharedDraftIntent(this@ShareActivity))
                }
                finish()
            }
        }
    }

    private fun copyUriToPrivateCache(
        uri: Uri,
        sharedDir: File,
        skippedNames: MutableList<String>,
    ): SharedAttachment? {
        if (!SharePayloadExtractor.isSafeExternalShareUri(uri.scheme, uri.authority, packageName)) {
            return null
        }
        val rawName = queryDisplayName(uri) ?: uri.lastPathSegment
        val safeName = SharePayloadExtractor.sanitizeFileName(rawName, fallback = "shared_file")
        val targetFile = File(sharedDir, "${System.nanoTime()}-$safeName")
        val mimeType = runCatching { contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: inferMimeFromName(safeName)

        val copiedOk = runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > SharePayloadExtractor.MAX_ATTACHMENT_BYTES) {
                            return@use false
                        }
                        output.write(buffer, 0, read)
                    }
                    true
                }
            } ?: false
        }.getOrDefault(false)

        if (!copiedOk) {
            runCatching { targetFile.delete() }
            skippedNames += safeName
            return null
        }

        return SharedAttachment(
            localPath = targetFile.absolutePath,
            displayName = safeName,
            mimeType = mimeType,
            sizeBytes = targetFile.length(),
        )
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun inferMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".txt") || lower.endsWith(".md") -> "text/plain"
            lower.endsWith(".json") -> "application/json"
            else -> "application/octet-stream"
        }
    }

    companion object {
        const val SHARED_CACHE_DIR = "shared"
    }
}
