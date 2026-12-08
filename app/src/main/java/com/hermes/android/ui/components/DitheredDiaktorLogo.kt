package com.hermes.android.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val BAYER_4X4 = arrayOf(
    intArrayOf(0, 8, 2, 10),
    intArrayOf(12, 4, 14, 6),
    intArrayOf(3, 11, 1, 9),
    intArrayOf(15, 7, 13, 5),
)

private data class WingBladePolygon(
    val xs: FloatArray,
    val ys: FloatArray,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val minTone: Float,
    val maxTone: Float,
)

private val DIAKTOR_BLADES: List<WingBladePolygon> by lazy {
    listOf(
        // Upper sweeping wing blade: M5,57 L19,25 L59,5 C56,12 51,18 44,21.5 L23.5,31.5 L12.5,54.5 Z
        buildBladePolygon(
            points = buildList {
                add(5f to 57f)
                add(19f to 25f)
                add(59f to 5f)
                addCubicPoints(59f, 5f, 56f, 12f, 51f, 18f, 44f, 21.5f)
                add(23.5f to 31.5f)
                add(12.5f to 54.5f)
            },
            startX = 5f,
            startY = 57f,
            endX = 59f,
            endY = 5f,
            minTone = 0.42f,
            maxTone = 0.96f,
        ),
        // Middle feather blade: M23.5,36.5 L53.5,21.5 C50.5,28 45.5,33 38.5,36.5 L20,45.5 Z
        buildBladePolygon(
            points = buildList {
                add(23.5f to 36.5f)
                add(53.5f to 21.5f)
                addCubicPoints(53.5f, 21.5f, 50.5f, 28f, 45.5f, 33f, 38.5f, 36.5f)
                add(20f to 45.5f)
            },
            startX = 20f,
            startY = 45.5f,
            endX = 53.5f,
            endY = 21.5f,
            minTone = 0.34f,
            maxTone = 0.82f,
        ),
        // Lower precision blade: M17,51.5 L47,36.5 C44,42.5 39,47 32,50 L14.5,57 Z
        buildBladePolygon(
            points = buildList {
                add(17f to 51.5f)
                add(47f to 36.5f)
                addCubicPoints(47f, 36.5f, 44f, 42.5f, 39f, 47f, 32f, 50f)
                add(14.5f to 57f)
            },
            startX = 14.5f,
            startY = 57f,
            endX = 47f,
            endY = 36.5f,
            minTone = 0.28f,
            maxTone = 0.68f,
        ),
    )
}

private fun MutableList<Pair<Float, Float>>.addCubicPoints(
    x0: Float,
    y0: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    x3: Float,
    y3: Float,
    steps: Int = 8,
) {
    for (i in 1..steps) {
        val t = i.toFloat() / steps
        val mt = 1f - t
        val mt2 = mt * mt
        val t2 = t * t
        val x = mt2 * mt * x0 + 3f * mt2 * t * x1 + 3f * mt * t2 * x2 + t2 * t * x3
        val y = mt2 * mt * y0 + 3f * mt2 * t * y1 + 3f * mt * t2 * y2 + t2 * t * y3
        add(x to y)
    }
}

private fun buildBladePolygon(
    points: List<Pair<Float, Float>>,
    startX: Float,
    startY: Float,
    endX: Float,
    endY: Float,
    minTone: Float,
    maxTone: Float,
): WingBladePolygon = WingBladePolygon(
    xs = FloatArray(points.size) { points[it].first },
    ys = FloatArray(points.size) { points[it].second },
    startX = startX,
    startY = startY,
    endX = endX,
    endY = endY,
    minTone = minTone,
    maxTone = maxTone,
)

private fun WingBladePolygon.contains(px: Float, py: Float): Boolean {
    var inside = false
    var j = xs.lastIndex
    for (i in xs.indices) {
        val xi = xs[i]
        val yi = ys[i]
        val xj = xs[j]
        val yj = ys[j]
        val intersects = ((yi > py) != (yj > py)) &&
            (px < (xj - xi) * (py - yi) / (yj - yi) + xi)
        if (intersects) inside = !inside
        j = i
    }
    return inside
}

private fun WingBladePolygon.toneAt(px: Float, py: Float): Float {
    val dx = endX - startX
    val dy = endY - startY
    val lenSq = (dx * dx + dy * dy).coerceAtLeast(1e-4f)
    val t = (((px - startX) * dx + (py - startY) * dy) / lenSq).coerceIn(0f, 1f)
    return minTone + (maxTone - minTone) * t
}

/**
 * Renders the Diaktor three-blade wing emblem rasterized through a 4x4 ordered Bayer dithering
 * matrix and tinted at a dimmed watermark opacity that adapts to the active theme.
 */
@Composable
fun DitheredDiaktorLogo(
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    gridSize: Int = 48,
    alpha: Float = 0.36f,
    primaryTint: Color = MaterialTheme.colorScheme.primary,
    secondaryTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val primaryArgb = primaryTint.toArgb()
    val secondaryArgb = secondaryTint.toArgb()
    val ditheredBitmap = remember(gridSize, alpha, primaryArgb, secondaryArgb) {
        buildDitheredDiaktorLogoBitmap(
            gridSize = gridSize,
            alpha = alpha,
            primaryTint = primaryTint,
            secondaryTint = secondaryTint,
        ).asImageBitmap()
    }

    Canvas(
        modifier = modifier
            .size(size)
            .testTag("new_chat_dithered_logo"),
    ) {
        drawImage(
            image = ditheredBitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(ditheredBitmap.width, ditheredBitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
            filterQuality = FilterQuality.None,
        )
    }
}

internal fun buildDitheredDiaktorLogoBitmap(
    gridSize: Int = 48,
    alpha: Float = 0.36f,
    primaryTint: Color,
    secondaryTint: Color,
): Bitmap {
    val dim = gridSize.coerceAtLeast(16)
    val outBitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
    val dstPixels = IntArray(dim * dim)
    val clampedAlpha = alpha.coerceIn(0.05f, 1f)
    val maxDiag = (2f * (dim - 1)).coerceAtLeast(1f)
    val invScale = 64f / dim
    val blades = DIAKTOR_BLADES
    val subOffsets = floatArrayOf(0.25f, 0.75f)

    for (y in 0 until dim) {
        val bayerRow = BAYER_4X4[y and 3]
        val rowOffset = y * dim
        for (x in 0 until dim) {
            var toneSum = 0f
            var hits = 0
            for (sy in subOffsets) {
                val vy = (y + sy) * invScale
                for (sx in subOffsets) {
                    val vx = (x + sx) * invScale
                    for (blade in blades) {
                        if (blade.contains(vx, vy)) {
                            toneSum += blade.toneAt(vx, vy)
                            hits++
                            break
                        }
                    }
                }
            }
            if (hits == 0) continue
            val density = toneSum / 4f
            val threshold = (bayerRow[x and 3] + 0.5f) / 16f
            if (density > threshold) {
                val diagProgress = ((x + (dim - 1 - y)) / maxDiag).coerceIn(0f, 1f)
                val dotColor = lerp(secondaryTint, primaryTint, diagProgress)
                    .copy(alpha = clampedAlpha)
                dstPixels[rowOffset + x] = dotColor.toArgb()
            }
        }
    }

    outBitmap.setPixels(dstPixels, 0, dim, 0, 0, dim, dim)
    return outBitmap
}
