package com.hermes.android.wear.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Pure Compose vector icons for `:wear`, eliminating the 25 MB `material-icons-extended` dependency.
 */
object WearIcons {
    val Mic: ImageVector by lazy {
        ImageVector.Builder("Mic", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(12f, 14f)
                curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
                verticalLineTo(5f)
                curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
                curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
                verticalLineTo(11f)
                curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
                close()
                moveTo(17.3f, 11f)
                curveTo(17.3f, 14f, 14.76f, 16.1f, 12f, 16.1f)
                curveTo(9.24f, 16.1f, 6.7f, 14f, 6.7f, 11f)
                horizontalLineTo(5f)
                curveTo(5f, 14.41f, 7.72f, 17.23f, 11f, 17.72f)
                verticalLineTo(21f)
                horizontalLineTo(13f)
                verticalLineTo(17.72f)
                curveTo(16.28f, 17.23f, 19f, 14.41f, 19f, 11f)
                horizontalLineTo(17.3f)
                close()
            }
        }.build()
    }

    val MicOff: ImageVector by lazy {
        ImageVector.Builder("MicOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 3f)
                lineTo(21f, 21f)
                moveTo(9f, 9f)
                verticalLineTo(11f)
                curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
                curveTo(12.55f, 14f, 13.06f, 13.85f, 13.5f, 13.59f)
                moveTo(15f, 9.5f)
                verticalLineTo(5f)
                curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
                curveTo(10.6f, 2f, 9.43f, 2.96f, 9.1f, 4.26f)
                moveTo(17f, 11f)
                curveTo(17f, 11.75f, 16.83f, 12.46f, 16.54f, 13.1f)
                moveTo(7f, 11f)
                curveTo(7f, 13.76f, 9.24f, 16f, 12f, 16f)
                curveTo(12.91f, 16f, 13.76f, 15.76f, 14.5f, 15.33f)
                moveTo(12f, 16f)
                verticalLineTo(21f)
                moveTo(9f, 21f)
                horizontalLineTo(15f)
            }
        }.build()
    }

    val StopSquare: ImageVector by lazy {
        ImageVector.Builder("StopSquare", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(7f, 7f)
                horizontalLineTo(17f)
                verticalLineTo(17f)
                horizontalLineTo(7f)
                close()
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder("Check", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 12.5f)
                lineTo(10f, 17.5f)
                lineTo(19.5f, 7.5f)
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
        }.build()
    }

    val Shield: ImageVector by lazy {
        ImageVector.Builder("Shield", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 2.5f)
                lineTo(4.5f, 5.8f)
                verticalLineTo(11.3f)
                curveTo(4.5f, 16.3f, 7.7f, 20.8f, 12f, 22f)
                curveTo(16.3f, 20.8f, 19.5f, 16.3f, 19.5f, 11.3f)
                verticalLineTo(5.8f)
                close()
            }
        }.build()
    }

    val Lock: ImageVector by lazy {
        ImageVector.Builder("Lock", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7f, 11f)
                verticalLineTo(8f)
                curveTo(7f, 5.24f, 9.24f, 3f, 12f, 3f)
                curveTo(14.76f, 3f, 17f, 5.24f, 17f, 8f)
                verticalLineTo(11f)
                moveTo(6f, 11f)
                horizontalLineTo(18f)
                verticalLineTo(20f)
                horizontalLineTo(6f)
                close()
            }
        }.build()
    }

    val ErrorOutline: ImageVector by lazy {
        ImageVector.Builder("ErrorOutline", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3f)
                curveTo(16.97f, 3f, 21f, 7.03f, 21f, 12f)
                curveTo(21f, 16.97f, 16.97f, 21f, 12f, 21f)
                curveTo(7.03f, 21f, 3f, 16.97f, 3f, 12f)
                curveTo(3f, 7.03f, 7.03f, 3f, 12f, 3f)
                moveTo(12f, 8f)
                verticalLineTo(12.5f)
                moveTo(12f, 16f)
                verticalLineTo(16.2f)
            }
        }.build()
    }

    val WatchLink: ImageVector by lazy {
        ImageVector.Builder("WatchLink", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9.5f, 14.5f)
                lineTo(14.5f, 9.5f)
                moveTo(8f, 12f)
                lineTo(6.5f, 13.5f)
                curveTo(5.12f, 14.88f, 5.12f, 17.12f, 6.5f, 18.5f)
                curveTo(7.88f, 19.88f, 10.12f, 19.88f, 11.5f, 18.5f)
                lineTo(13f, 17f)
                moveTo(16f, 12f)
                lineTo(17.5f, 10.5f)
                curveTo(18.88f, 9.12f, 18.88f, 6.88f, 17.5f, 5.5f)
                curveTo(16.12f, 4.12f, 13.88f, 4.12f, 12.5f, 5.5f)
                lineTo(11f, 7f)
            }
        }.build()
    }
}
