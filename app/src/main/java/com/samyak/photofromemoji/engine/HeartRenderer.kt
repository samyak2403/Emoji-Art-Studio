package com.samyak.photofromemoji.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

/**
 * Vector Bezier heart renderer for the "Multicolor ♥" mosaic mode.
 * Produces infinitely sharp, plump, symmetrical hearts at any resolution (preview, 4x loupe, 8K export)
 * colored with the exact pixel RGB of each photo cell.
 */
object HeartRenderer {

    @Volatile
    private var cachedCellCoverage: Float = -1f

    /**
     * Measures the exact filled alpha fraction of a single heart cell (roughly ~0.44-0.47),
     * letting Emojis mode match Multicolor's exact dark-gap brightness and dot rhythm.
     */
    fun measureCellCoverage(): Float {
        val existing = cachedCellCoverage
        if (existing > 0f) return existing
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bmp)
            val paint = createHeartPaint()
            val path = Path()
            drawHeart(canvas, path, paint, Color.WHITE, 0f, 0f, size.toFloat())
            val px = IntArray(size * size)
            bmp.getPixels(px, 0, size, 0, 0, size, size)
            var alphaSum = 0.0
            for (p in px) {
                alphaSum += ((p ushr 24) and 0xFF) / 255.0
            }
            val cov = (alphaSum / px.size.toDouble()).toFloat().coerceIn(0.30f, 0.70f)
            cachedCellCoverage = cov
            cov
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    fun createHeartPaint(): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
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
