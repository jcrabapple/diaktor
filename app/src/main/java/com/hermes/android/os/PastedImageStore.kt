package com.hermes.android.os

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Safely imports image or file `content://` URIs from clipboard/Gboard image paste or Android's
 * system Photo/Document Picker into Diaktor's private `cacheDir/shared/` directory so they feed
 * directly into the composer attachment chip and `image.attach_bytes` / `file.attach` upload path.
 */
class PastedImageStore(
    private val context: Context,
) {
    suspend fun importUri(
        uri: Uri,
        requireImage: Boolean = false,
    ): Result<SharedAttachment> = withContext(Dispatchers.IO) {
        runCatching {
            if (!SharePayloadExtractor.isSafeExternalShareUri(uri.scheme, uri.authority, context.packageName)) {
                throw IllegalArgumentException("Unsupported or private attachment URI")
            }
            val resolver = context.contentResolver
            val rawMime = resolver.getType(uri)?.trim()?.lowercase(Locale.ROOT)
            val displayNameFromResolver = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()

            val fallbackExt = rawMime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                ?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) }
            val fallbackName = if (requireImage) {
                "pasted_image.${fallbackExt ?: "png"}"
            } else {
                "attachment.${fallbackExt ?: "bin"}"
            }
            val safeName = SharePayloadExtractor.sanitizeFileName(displayNameFromResolver ?: uri.lastPathSegment, fallbackName)
            var mimeType = rawMime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: inferMimeFromFileName(safeName)

            val sharedDir = File(context.cacheDir, ShareActivity.SHARED_CACHE_DIR).apply { mkdirs() }
            SharePayloadExtractor.pruneStaleCacheFiles(sharedDir)
            val target = File(sharedDir, "${System.nanoTime()}-$safeName")

            val copied = resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > SharePayloadExtractor.MAX_ATTACHMENT_BYTES) {
                            return@use false
                        }
                        out.write(buf, 0, n)
                    }
                    total > 0L
                }
            } ?: false

            if (!copied) {
                runCatching { target.delete() }
                val maxMb = SharePayloadExtractor.MAX_ATTACHMENT_BYTES / (1024L * 1024L)
                throw IllegalStateException("File is empty or exceeds $maxMb MB limit")
            }

            if (!mimeType.startsWith("image/", ignoreCase = true)) {
                val sniffed = sniffImageMime(target)
                if (sniffed != null) {
                    mimeType = sniffed
                }
            }
            if (requireImage && !mimeType.startsWith("image/", ignoreCase = true)) {
                runCatching { target.delete() }
                throw IllegalArgumentException("Selected item is not a supported image")
            }

            SharedAttachment(
                localPath = target.absolutePath,
                displayName = safeName,
                mimeType = mimeType,
                sizeBytes = target.length(),
            )
        }
    }

    private fun sniffImageMime(file: File): String? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        opts.outMimeType?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.startsWith("image/") }
    }.getOrNull()

    private fun inferMimeFromFileName(name: String): String {
        val ext = name.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.ROOT)
        return com.hermes.android.ui.chat.HostMediaExtractor.inferMimeType(ext)
    }
}
