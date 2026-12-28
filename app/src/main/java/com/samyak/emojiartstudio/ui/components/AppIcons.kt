package com.samyak.emojiartstudio.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight, crisp SF-Symbol-inspired stroke icons — avoids pulling the ~20 MB
 * material-icons-extended artifact.
 */
object AppIcons {

    val BackArrow: ImageVector by lazy {
        strokeIcon("BackArrow") {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(11.5f, 5.5f)
            lineTo(5f, 12f)
            lineTo(11.5f, 18.5f)
        }
    }

    val PhotoAdd: ImageVector by lazy {
        strokeIcon("PhotoAdd") {
            // Rounded frame
            moveTo(5f, 5f)
            lineTo(19f, 5f)
            quadTo(21f, 5f, 21f, 7f)
            lineTo(21f, 17f)
            quadTo(21f, 19f, 19f, 19f)
            lineTo(5f, 19f)
            quadTo(3f, 19f, 3f, 17f)
            lineTo(3f, 7f)
            quadTo(3f, 5f, 5f, 5f)
            close()
            // Mountain line
            moveTo(3.5f, 16f)
            lineTo(8.5f, 11f)
            lineTo(13f, 15.5f)
            lineTo(16f, 12.5f)
            lineTo(20.5f, 17f)
            // Sun circle (diamond-rounded)
            moveTo(15.5f, 9f)
            arcTo(1.2f, 1.2f, 0f, true, true, 15.49f, 9f)
        }
    }

    val Loupe: ImageVector by lazy {
        strokeIcon("Loupe") {
            moveTo(11f, 4f)
            arcTo(6.5f, 6.5f, 0f, true, true, 10.99f, 4f)
            close()
            moveTo(16f, 15.5f)
            lineTo(20.5f, 20f)
            // Subtle plus inside lens
            moveTo(11f, 8.2f)
            lineTo(11f, 12.8f)
            moveTo(8.7f, 10.5f)
            lineTo(13.3f, 10.5f)
        }
    }

    val Eye: ImageVector by lazy {
        strokeIcon("Eye") {
            moveTo(2.5f, 12f)
            quadTo(12f, 4.5f, 21.5f, 12f)
            quadTo(12f, 19.5f, 2.5f, 12f)
            close()
            moveTo(12f, 9.2f)
            arcTo(2.8f, 2.8f, 0f, true, true, 11.99f, 9.2f)
        }
    }

    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            moveTo(12f, 4f)
            lineTo(12f, 15f)
            moveTo(7.5f, 11f)
            lineTo(12f, 15.5f)
            lineTo(16.5f, 11f)
            moveTo(5f, 19.5f)
            lineTo(19f, 19.5f)
        }
    }

    val Share: ImageVector by lazy {
        strokeIcon("Share") {
            // Native Android 3-node share graph
            moveTo(18f, 3.8f)
            arcTo(2.2f, 2.2f, 0f, true, true, 17.99f, 3.8f)
            moveTo(6f, 9.8f)
            arcTo(2.2f, 2.2f, 0f, true, true, 5.99f, 9.8f)
            moveTo(18f, 15.8f)
            arcTo(2.2f, 2.2f, 0f, true, true, 17.99f, 15.8f)
            moveTo(8f, 11f)
            lineTo(16f, 7f)
            moveTo(8f, 13f)
            lineTo(16f, 17f)
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            moveTo(6f, 6f)
            lineTo(18f, 18f)
            moveTo(18f, 6f)
            lineTo(6f, 18f)
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            moveTo(5f, 12.5f)
            lineTo(9.8f, 17.3f)
            lineTo(19f, 7f)
        }
    }

    val RotateRight: ImageVector by lazy {
        strokeIcon("RotateRight") {
            moveTo(17.5f, 7.5f)
            arcTo(7.5f, 7.5f, 0f, true, false, 19f, 14f)
            moveTo(14.5f, 3.8f)
            lineTo(18f, 7.5f)
            lineTo(14f, 10.6f)
        }
    }

    val ScaleFrame: ImageVector by lazy {
        strokeIcon("ScaleFrame") {
            // 4 crisp square corner brackets
            moveTo(3.5f, 8.5f); lineTo(3.5f, 3.5f); lineTo(8.5f, 3.5f)
            moveTo(15.5f, 3.5f); lineTo(20.5f, 3.5f); lineTo(20.5f, 8.5f)
            moveTo(20.5f, 15.5f); lineTo(20.5f, 20.5f); lineTo(15.5f, 20.5f)
            moveTo(8.5f, 20.5f); lineTo(3.5f, 20.5f); lineTo(3.5f, 15.5f)
            // Inner centered square
            moveTo(8.5f, 8.5f)
            lineTo(15.5f, 8.5f)
            lineTo(15.5f, 15.5f)
            lineTo(8.5f, 15.5f)
            close()
        }
    }

    val AutoFrame: ImageVector by lazy {
        strokeIcon("AutoFrame") {
            // 4 corner crop brackets
            moveTo(4f, 9f); lineTo(4f, 5.5f); quadTo(4f, 4f, 5.5f, 4f); lineTo(9f, 4f)
            moveTo(15f, 4f); lineTo(18.5f, 4f); quadTo(20f, 4f, 20f, 5.5f); lineTo(20f, 9f)
            moveTo(20f, 15f); lineTo(20f, 18.5f); quadTo(20f, 20f, 18.5f, 20f); lineTo(15f, 20f)
            moveTo(9f, 20f); lineTo(5.5f, 20f); quadTo(4f, 20f, 4f, 18.5f); lineTo(4f, 15f)
            // Inner face target ring
            moveTo(12f, 9f)
            arcTo(3f, 3f, 0f, true, true, 11.99f, 9f)
        }
    }

    private fun strokeIcon(
        name: String,
        build: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit
    ): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero,
                pathBuilder = build
            )
        }.build()
    }
}
