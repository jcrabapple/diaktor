package com.hermes.android.os

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

data class EncodedImageAttachment(
    val bytes: ByteArray,
    val mimeType: String,
    val filename: String,
)

/**
 * Prepares local image files for JSON-RPC `image.attach_bytes` / `file.attach` upload:
 * - Decodes HEIC/HEIF/AVIF/BMP/JPEG/PNG/WebP with automatic EXIF orientation via [ImageDecoder] (API 28+).
 * - Downscales oversized phone camera photos and compresses to JPEG so the resulting Base64
 *   payload stays comfortably below typical 1 MB WebSocket frame limits.
 * - Passes through already-small standard images (JPEG/PNG/WebP/GIF <= 512 KB) untouched.
 */
object ImageAttachmentEncoder {
    private const val PASSTHROUGH_MAX_BYTES = 512 * 1024
    private const val TARGET_MAX_RAW_BYTES = 680 * 1024
    private const val DEFAULT_MAX_DIM_PX = 1600
    private val PASSTHROUGH_MIMES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif")

    fun encodeForUpload(
        file: File,
        originalFilename: String,
        originalMimeType: String?,
    ): EncodedImageAttachment {
        val rawBytes = file.readBytes()
        if (rawBytes.isEmpty()) {
            throw IllegalStateException("Image file is empty")
        }
        val lowerMime = originalMimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val isStandardMime = lowerMime in PASSTHROUGH_MIMES
        if (isStandardMime && rawBytes.size <= PASSTHROUGH_MAX_BYTES) {
            val normalizedMime = if (lowerMime == "image/jpg") "image/jpeg" else lowerMime
            return EncodedImageAttachment(
                bytes = rawBytes,
                mimeType = normalizedMime,
                filename = originalFilename,
            )
        }

        val decoded = decodeScaledBitmap(file, DEFAULT_MAX_DIM_PX)
            ?: return EncodedImageAttachment(
                bytes = rawBytes,
                mimeType = lowerMime.ifBlank { "image/jpeg" },
                filename = originalFilename,
            )

        val compressed = try {
            compressToBudget(decoded)
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }

        val jpegName = replaceExtension(originalFilename, "jpg")
        return EncodedImageAttachment(
            bytes = compressed,
            mimeType = "image/jpeg",
            filename = jpegName,
        )
    }

    private fun decodeScaledBitmap(file: File, maxDimPx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val viaDecoder = runCatching {
                val source = ImageDecoder.createSource(file)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = maxOf(w, h)
                    if (longest > maxDimPx && longest > 0) {
                        val scale = maxDimPx.toFloat() / longest.toFloat()
                        decoder.setTargetSize(
                            (w * scale).toInt().coerceAtLeast(1),
                            (h * scale).toInt().coerceAtLeast(1),
                        )
                    }
                }
            }.getOrNull()
            if (viaDecoder != null) return viaDecoder
        }

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            while ((w / sample) > maxDimPx || (h / sample) > maxDimPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val longest = maxOf(bmp.width, bmp.height)
            if (longest > maxDimPx) {
                val scale = maxDimPx.toFloat() / longest.toFloat()
                val scaled = Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== bmp) bmp.recycle()
                scaled
            } else {
                bmp
            }
        }.getOrNull()
    }

    private fun compressToBudget(bitmap: Bitmap): ByteArray {
        val qualities = intArrayOf(85, 75, 65, 55)
        var current = bitmap
        var ownsCurrent = false
        try {
            var lastBytes = ByteArray(0)
            for (scaleStep in 0..1) {
                for (q in qualities) {
                    val out = ByteArrayOutputStream()
                    current.compress(Bitmap.CompressFormat.JPEG, q, out)
                    lastBytes = out.toByteArray()
                    if (lastBytes.size <= TARGET_MAX_RAW_BYTES) {
                        return lastBytes
                    }
                }
                if (scaleStep == 0 && maxOf(current.width, current.height) > 1024) {
                    val nextW = (current.width * 0.7f).toInt().coerceAtLeast(1)
                    val nextH = (current.height * 0.7f).toInt().coerceAtLeast(1)
                    val resized = Bitmap.createScaledBitmap(current, nextW, nextH, true)
                    if (ownsCurrent && resized !== current) current.recycle()
                    current = resized
                    ownsCurrent = true
                }
            }
            return lastBytes
        } finally {
            if (ownsCurrent && !current.isRecycled) current.recycle()
        }
    }

    private fun replaceExtension(filename: String, newExt: String): String {
        val clean = filename.trim().ifBlank { "image.$newExt" }
        val dot = clean.lastIndexOf('.')
        return if (dot > 0 && dot < clean.length - 1) {
            "${clean.substring(0, dot)}.$newExt"
        } else {
            "$clean.$newExt"
        }
    }
}
