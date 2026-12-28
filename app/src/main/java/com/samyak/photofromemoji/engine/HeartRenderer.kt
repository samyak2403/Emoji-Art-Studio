package com.samyak.photofromemoji.engine

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/**
 * Vector Bezier heart renderer for the "Multicolor ♥" mosaic mode.
 * Produces infinitely sharp, plump, symmetrical hearts at any resolution (preview, 4x loupe, 4.8K export)
 * colored with the exact pixel RGB of each photo cell.
 */
object HeartRenderer {

    fun createHeartPaint(): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
    }

    fun setHeartPath(path: Path, left: Float, top: Float, cellSize: Float) {
        path.rewind()
        val pad = cellSize * 0.09f
        val w = cellSize - pad * 2f
        val h = cellSize - pad * 2f
        val x0 = left + pad
        val y0 = top + pad

        val cx = x0 + w * 0.5f
        val topDipY = y0 + h * 0.25f
        val bottomTipY = y0 + h * 0.91f

        path.moveTo(cx, bottomTipY)
        // Left side curve up to left lobe
        path.cubicTo(
            x0 + w * 0.10f, y0 + h * 0.65f,
            x0 - w * 0.04f, y0 + h * 0.35f,
            x0 + w * 0.16f, y0 + h * 0.16f
        )
        // Left lobe arch into center cleft
        path.cubicTo(
            x0 + w * 0.30f, y0 + h * 0.03f,
            x0 + w * 0.46f, y0 + h * 0.09f,
            cx, topDipY
        )
        // Center cleft over right lobe arch
        path.cubicTo(
            x0 + w * 0.54f, y0 + h * 0.09f,
            x0 + w * 0.70f, y0 + h * 0.03f,
            x0 + w * 0.84f, y0 + h * 0.16f
        )
        // Right lobe down to bottom tip
        path.cubicTo(
            x0 + w * 1.04f, y0 + h * 0.35f,
            x0 + w * 0.90f, y0 + h * 0.65f,
            cx, bottomTipY
        )
        path.close()
    }

    fun drawHeart(
        canvas: Canvas,
        path: Path,
        paint: Paint,
        colorArgb: Int,
        left: Float,
        top: Float,
        cellSize: Float
    ) {
        paint.color = colorArgb
        setHeartPath(path, left, top, cellSize)
        canvas.drawPath(path, paint)
    }
}
