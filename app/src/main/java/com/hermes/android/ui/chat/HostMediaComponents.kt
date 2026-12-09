package com.hermes.android.ui.chat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hermes.android.ui.components.DiaktorHaptics
import com.hermes.android.ui.components.LocalDiaktorHapticsEnabled
import androidx.core.content.FileProvider
import com.hermes.android.os.SharePayloadExtractor
import com.hermes.android.protocol.client.DownloadedHostFile
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Process-scoped cache for decoded inline `MEDIA:<path>` thumbnails + disk export cache so
 * scrolling long transcripts never re-downloads or re-decodes images.
 */
object HostMediaCache {
    private const val DISK_CACHE_DIR = "host_media"
    private const val DISK_TTL_MS = 24L * 60L * 60L * 1000L
    private const val PRUNE_INTERVAL_MS = 10L * 60L * 1000L

    @Volatile
    private var lastPruneMs: Long = 0L

    private val maxCacheKb: Int =
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(4 * 1024, 32 * 1024)

    private val bitmapCache = object : LruCache<String, ImageBitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }

    fun getBitmap(path: String): ImageBitmap? = bitmapCache.get(path)

    fun putBitmap(path: String, bmp: ImageBitmap) {
        bitmapCache.put(path, bmp)
    }

    fun evictBitmaps() {
        bitmapCache.evictAll()
    }

    fun cacheFileFor(context: Context, path: String, displayName: String): File {
        val dir = File(context.cacheDir, DISK_CACHE_DIR).apply { mkdirs() }
        pruneStaleIfDue(dir)
        val hash = sha256Prefix(path)
        val safeName = SharePayloadExtractor.sanitizeFileName(displayName, "attachment")
        return File(dir, "$hash-$safeName")
    }

    fun decodeDownsampled(bytes: ByteArray, maxDimPx: Int = 768): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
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
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }.getOrNull()

    fun decodeDownsampledFile(file: File, maxDimPx: Int = 768): ImageBitmap? = runCatching {
        if (!file.isFile || file.length() <= 0L) return null
        val path = file.absolutePath
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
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
        BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
    }.getOrNull()

    fun shareCachedFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(context, "Unable to share file", Toast.LENGTH_SHORT).show()
        }
    }

    fun openCachedFile(context: Context, file: File, mimeType: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            shareCachedFile(context, file, mimeType, file.name)
        }
    }

    private fun pruneStaleIfDue(dir: File) {
        val now = System.currentTimeMillis()
        if (now - lastPruneMs < PRUNE_INTERVAL_MS) return
        lastPruneMs = now
        dir.listFiles()?.forEach { f ->
            if (f.isFile && (now - f.lastModified()) > DISK_TTL_MS) {
                runCatching { f.delete() }
            }
        }
    }

    private fun sha256Prefix(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

@Composable
fun HostMediaAttachmentStrip(
    directives: List<HostMediaDirective>,
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)?,
    modifier: Modifier = Modifier,
) {
    if (directives.isEmpty()) return
    var zoomedImage by remember { mutableStateOf<Triple<ImageBitmap, File?, HostMediaDirective>?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("host_media_strip"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (directive in directives) {
            if (directive.kind == HostMediaKind.IMAGE) {
                InlineHostImageCard(
                    directive = directive,
                    onDownloadHostMedia = onDownloadHostMedia,
                    onOpenZoom = { bmp, file -> zoomedImage = Triple(bmp, file, directive) },
                )
            } else {
                HostFileAttachmentCard(
                    directive = directive,
                    onDownloadHostMedia = onDownloadHostMedia,
                )
            }
        }
    }

    zoomedImage?.let { (bitmap, cachedFile, directive) ->
        FullScreenImageZoomDialog(
            bitmap = bitmap,
            directive = directive,
            cachedFile = cachedFile,
            onDismiss = { zoomedImage = null },
        )
    }
}

@Composable
private fun InlineHostImageCard(
    directive: HostMediaDirective,
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)?,
    onOpenZoom: (ImageBitmap, File?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var bitmap by remember(directive.path) { mutableStateOf(HostMediaCache.getBitmap(directive.path)) }
    var cachedFile by remember(directive.path) { mutableStateOf<File?>(null) }
    var loading by remember(directive.path) { mutableStateOf(bitmap == null && onDownloadHostMedia != null) }
    var errorMsg by remember(directive.path) { mutableStateOf<String?>(null) }
    var retryNonce by remember(directive.path) { mutableIntStateOf(0) }

    LaunchedEffect(directive.path, retryNonce, onDownloadHostMedia) {
        if (onDownloadHostMedia == null) return@LaunchedEffect
        val (targetFile, existsOnDisk) = withContext(Dispatchers.IO) {
            val f = HostMediaCache.cacheFileFor(context, directive.path, directive.displayName)
            f to (f.isFile && f.length() > 0L)
        }
        if (bitmap != null && existsOnDisk) {
            cachedFile = targetFile
            loading = false
            return@LaunchedEffect
        }
        loading = true
        errorMsg = null
        // Check local disk cache directly via decodeFile (avoids full encoded byte-array copy in RAM).
        if (existsOnDisk) {
            val decoded = withContext(Dispatchers.IO) { HostMediaCache.decodeDownsampledFile(targetFile) }
            if (decoded != null) {
                HostMediaCache.putBitmap(directive.path, decoded)
                bitmap = decoded
                cachedFile = targetFile
                loading = false
                return@LaunchedEffect
            }
        }
        onDownloadHostMedia(directive.path)
            .onSuccess { downloaded ->
                withContext(Dispatchers.IO) {
                    runCatching { targetFile.writeBytes(downloaded.bytes) }
                }
                val decoded = withContext(Dispatchers.Default) { HostMediaCache.decodeDownsampled(downloaded.bytes) }
                if (decoded != null) {
                    HostMediaCache.putBitmap(directive.path, decoded)
                    bitmap = decoded
                    cachedFile = targetFile
                } else {
                    errorMsg = "Could not decode image"
                }
            }
            .onFailure { err ->
                errorMsg = err.message?.take(72)?.ifBlank { null } ?: "Unable to load image"
            }
        loading = false
    }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("host_media_image_${directive.displayName}"),
    ) {
        when {
            bitmap != null -> {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = directive.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 320.dp)
                            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                            .background(cs.surfaceContainerLowest)
                            .clickable { onOpenZoom(bitmap!!, cachedFile) },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = directive.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        cachedFile?.let { file ->
                            IconButton(
                                onClick = { HostMediaCache.shareCachedFile(context, file, directive.mimeType, directive.displayName) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = "Share ${directive.displayName}",
                                    tint = cs.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
            loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = cs.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Loading ${directive.displayName}…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { retryNonce++ }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BrokenImage,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = directive.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = errorMsg ?: directive.path,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (onDownloadHostMedia != null) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Retry image download",
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostFileAttachmentCard(
    directive: HostMediaDirective,
    onDownloadHostMedia: (suspend (String) -> Result<DownloadedHostFile>)?,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(directive.path) { mutableStateOf(false) }
    var errorMsg by remember(directive.path) { mutableStateOf<String?>(null) }

    val icon = when (directive.kind) {
        HostMediaKind.PDF -> Icons.Outlined.Description
        HostMediaKind.AUDIO -> Icons.Outlined.AudioFile
        HostMediaKind.VIDEO -> Icons.Outlined.VideoFile
        else -> Icons.Outlined.InsertDriveFile
    }

    fun fetchAndHandle(openDirectly: Boolean) {
        if (busy || onDownloadHostMedia == null) return
        scope.launch {
            busy = true
            errorMsg = null
            val (targetFile, existing) = withContext(Dispatchers.IO) {
                val file = HostMediaCache.cacheFileFor(context, directive.path, directive.displayName)
                file to (file.isFile && file.length() > 0L)
            }
            val readyFile = if (existing) {
                Result.success(targetFile to directive.mimeType)
            } else {
                onDownloadHostMedia(directive.path).mapCatching { downloaded ->
                    withContext(Dispatchers.IO) { targetFile.writeBytes(downloaded.bytes) }
                    targetFile to downloaded.contentType.ifBlank { directive.mimeType }
                }
            }
            busy = false
            readyFile.onSuccess { (file, mime) ->
                if (openDirectly) {
                    HostMediaCache.openCachedFile(context, file, mime)
                } else {
                    HostMediaCache.shareCachedFile(context, file, mime, directive.displayName)
                }
            }.onFailure { err ->
                errorMsg = err.message?.take(72)?.ifBlank { null } ?: "Download failed"
            }
        }
    }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !busy && onDownloadHostMedia != null) { fetchAndHandle(openDirectly = true) }
            .testTag("host_media_file_${directive.displayName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = cs.primary,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = directive.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = errorMsg ?: directive.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (errorMsg != null) cs.error else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onDownloadHostMedia != null) {
                IconButton(
                    onClick = { fetchAndHandle(openDirectly = false) },
                    enabled = !busy,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share ${directive.displayName}",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = "Open ${directive.displayName}",
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun FullScreenImageZoomDialog(
    bitmap: ImageBitmap,
    directive: HostMediaDirective,
    cachedFile: File?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hapticsEnabled = LocalDiaktorHapticsEnabled.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(raw: Offset, currentScale: Float): Offset {
        if (currentScale <= 1.01f || viewportSize.width <= 0 || viewportSize.height <= 0) return Offset.Zero
        val maxX = (viewportSize.width * (currentScale - 1f)) / 2f
        val maxY = (viewportSize.height * (currentScale - 1f)) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        offset = clampOffset(offset + panChange, nextScale)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .onSizeChanged { viewportSize = it }
                .testTag("host_media_zoom_dialog"),
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = directive.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(hapticsEnabled) {
                        detectTapGestures(
                            onDoubleTap = {
                                DiaktorHaptics.tick(view, hapticsEnabled)
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                    offset = Offset.Zero
                                }
                            },
                        )
                    }
                    .transformable(state = transformState)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = CircleShape,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close viewer",
                            tint = Color.White,
                        )
                    }
                }
                Text(
                    text = directive.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                cachedFile?.let { file ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = CircleShape,
                    ) {
                        IconButton(
                            onClick = { HostMediaCache.shareCachedFile(context, file, directive.mimeType, directive.displayName) },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share image",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}
