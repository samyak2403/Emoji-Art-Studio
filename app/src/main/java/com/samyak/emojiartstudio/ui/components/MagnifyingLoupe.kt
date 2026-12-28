package com.samyak.emojiartstudio.ui.components

import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.samyak.emojiartstudio.engine.EmojiAtlasProvider
import com.samyak.emojiartstudio.engine.HeartRenderer
import com.samyak.emojiartstudio.model.MosaicMode
import com.samyak.emojiartstudio.model.MosaicResult
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

@Composable
fun MagnifyingLoupe(
    result: MosaicResult,
    atlasProvider: EmojiAtlasProvider,
    imageRect: Rect,
    touchPosition: Offset,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val radiusPx = with(density) { 82.dp.toPx() }
    val fingerOffsetPx = with(density) { 104.dp.toPx() }
    val bezelWidthPx = with(density) { 6.dp.toPx() }
    val rimWidthPx = with(density) { 1.2.dp.toPx() }
    val handleLengthPx = with(density) { 58.dp.toPx() }
    val handleWidthPx = with(density) { 14.dp.toPx() }

    val visibleCellsAcross = 9.5f
    val zoomedCellPx = (radiusPx * 2f) / visibleCellsAcross

    val spritePaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    }
    val heartPaint = remember { HeartRenderer.createHeartPaint() }
    val heartPath = remember { AndroidPath() }
    val dstRect = remember { RectF() }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (imageRect.width <= 0f || imageRect.height <= 0f) return@Canvas

        val sampleX = touchPosition.x.coerceIn(imageRect.left, imageRect.right)
        val sampleY = touchPosition.y.coerceIn(imageRect.top, imageRect.bottom)

        val desiredCenterY = sampleY - fingerOffsetPx
        val lensCenterX = sampleX.coerceIn(radiusPx + 12f, size.width - radiusPx - 12f)
        val lensCenterY = if (desiredCenterY - radiusPx < 16f) {
            (sampleY + fingerOffsetPx).coerceAtMost(size.height - radiusPx - 16f)
        } else {
            desiredCenterY
        }
        val lensCenter = Offset(lensCenterX, lensCenterY)

        drawCircle(
            color = Color.Black.copy(alpha = 0.55f),
            radius = radiusPx + bezelWidthPx + 4f,
            center = lensCenter + Offset(0f, 8f)
        )

        val handleAngleRad = Math.toRadians(45.0)
        val hxStart = lensCenter.x + (radiusPx + bezelWidthPx * 0.4f) * cos(handleAngleRad).toFloat()
        val hyStart = lensCenter.y + (radiusPx + bezelWidthPx * 0.4f) * sin(handleAngleRad).toFloat()
        val hxEnd = hxStart + handleLengthPx * cos(handleAngleRad).toFloat()
        val hyEnd = hyStart + handleLengthPx * sin(handleAngleRad).toFloat()
        drawLine(
            color = Color(0xFF1F1F22),
            start = Offset(hxStart, hyStart),
            end = Offset(hxEnd, hyEnd),
            strokeWidth = handleWidthPx + 3f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color(0xFF3A3A3D),
            start = Offset(hxStart, hyStart),
            end = Offset(hxEnd, hyEnd),
            strokeWidth = handleWidthPx - 2f,
            cap = StrokeCap.Round
        )

        val normX = ((sampleX - imageRect.left) / imageRect.width).coerceIn(0f, 1f)
        val normY = ((sampleY - imageRect.top) / imageRect.height).coerceIn(0f, 1f)
        val centerCol = normX * result.columns
        val centerRow = normY * result.rows

        val halfSpan = visibleCellsAcross * 0.5f + 1f
        val startCol = (floor(centerCol - halfSpan).toInt()).coerceAtLeast(0)
        val endCol = (floor(centerCol + halfSpan).toInt()).coerceAtMost(result.columns - 1)
        val startRow = (floor(centerRow - halfSpan).toInt()).coerceAtLeast(0)
        val endRow = (floor(centerRow + halfSpan).toInt()).coerceAtMost(result.rows - 1)

        val clipCircle = Path().apply {
            addOval(
                Rect(
                    offset = Offset(lensCenter.x - radiusPx, lensCenter.y - radiusPx),
                    size = Size(radiusPx * 2f, radiusPx * 2f)
                )
            )
        }

        clipPath(clipCircle) {
            drawRect(
                color = Color(result.backgroundColorArgb),
                topLeft = Offset(lensCenter.x - radiusPx, lensCenter.y - radiusPx),
                size = Size(radiusPx * 2f, radiusPx * 2f)
            )

            val nativeCanvas = drawContext.canvas.nativeCanvas
            val cols = result.columns

            when (result.mode) {
                MosaicMode.EMOJIS -> {
                    val tileIds = result.tileIds
                    val colors = result.cellColors
                    var lastColor = 0
                    var hasFilter = false
                    for (row in startRow..endRow) {
                        val rowOffset = row * cols
                        val cellTop = lensCenter.y + (row - centerRow) * zoomedCellPx
                        for (col in startCol..endCol) {
                            val idx = rowOffset + col
                            val tid = tileIds[idx]
                            if (tid < 0) continue
                            val color = colors[idx]
                            if ((color ushr 24) == 0) continue
                            val sprite = atlasProvider.getSprite(tid) ?: continue
                            val cellLeft = lensCenter.x + (col - centerCol) * zoomedCellPx
                            if (!hasFilter || color != lastColor) {
                                lastColor = color
                                hasFilter = true
                                spritePaint.colorFilter = atlasProvider.createCleanStampFilter(color)
                            }
                            dstRect.set(
                                cellLeft,
                                cellTop,
                                cellLeft + zoomedCellPx,
                                cellTop + zoomedCellPx
                            )
                            nativeCanvas.drawBitmap(sprite, null, dstRect, spritePaint)
                        }
                    }
                }

                MosaicMode.MULTICOLOR -> {
                    val colors = result.cellColors
                    for (row in startRow..endRow) {
                        val rowOffset = row * cols
                        val cellTop = lensCenter.y + (row - centerRow) * zoomedCellPx
                        for (col in startCol..endCol) {
                            val color = colors[rowOffset + col]
                            if ((color ushr 24) == 0) continue
                            val r = (color ushr 16) and 0xFF
                            val g = (color ushr 8) and 0xFF
                            val b = color and 0xFF
                            if (r + g + b < 4) continue
                            val cellLeft = lensCenter.x + (col - centerCol) * zoomedCellPx
                            HeartRenderer.drawHeart(
                                canvas = nativeCanvas,
                                path = heartPath,
                                paint = heartPaint,
                                colorArgb = color,
                                left = cellLeft,
                                top = cellTop,
                                cellSize = zoomedCellPx
                            )
                        }
                    }
                }
            }

            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = radiusPx * 0.85f,
                center = lensCenter + Offset(-radiusPx * 0.35f, -radiusPx * 0.45f)
            )
        }

        drawCircle(
            color = Color(0xFF343438),
            radius = radiusPx + bezelWidthPx * 0.5f,
            center = lensCenter,
            style = Stroke(width = bezelWidthPx)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.24f),
            radius = radiusPx + bezelWidthPx - rimWidthPx * 0.5f,
            center = lensCenter,
            style = Stroke(width = rimWidthPx)
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.55f),
            radius = radiusPx,
            center = lensCenter,
            style = Stroke(width = rimWidthPx)
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = 5f,
            center = Offset(sampleX, sampleY),
            style = Stroke(width = 2f)
        )
    }
}
