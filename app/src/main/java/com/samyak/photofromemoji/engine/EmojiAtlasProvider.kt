package com.samyak.photofromemoji.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.LruCache
import com.samyak.photofromemoji.model.EmojiTile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class EmojiAtlasProvider {

    class CatalogPalette(
        val tiles: List<EmojiTile>,
        val tileIds: IntArray,
        val quadLab: FloatArray
    )

    private val lock = Any()

    @Volatile
    private var initialized = false

    @Volatile
    private var targetCellCoverage: Float = DEFAULT_HEART_COVERAGE

    private var tiles: List<EmojiTile> = emptyList()
    private var cachedPalette: CatalogPalette? = null

    private val spriteCache = object : LruCache<Int, Bitmap>(MAX_SPRITE_CACHE_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    // Reusable scratch buffers (guarded by lock) to avoid per-sprite allocations.
    private var scratchBitmap: Bitmap? = null
    private var scratchCanvas: Canvas? = null
    private var scratchPaint: Paint? = null
    private var scratchPixels: IntArray? = null
    private val scratchSrcRect = Rect()
    private val scratchDstRect = RectF()
    private val scratchFilterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            targetCellCoverage = HeartRenderer.measureCellCoverage()
            val built = buildCatalog(targetCellCoverage)
            tiles = built

            val n = built.size
            val ids = IntArray(n)
            val flatQuadLab = FloatArray(n * EmojiMatcher.FLOATS_PER_TILE)
            for (i in 0 until n) {
                val tile = built[i]
                ids[i] = tile.id
                System.arraycopy(
                    tile.quadLab,
                    0,
                    flatQuadLab,
                    i * EmojiMatcher.FLOATS_PER_TILE,
                    EmojiMatcher.FLOATS_PER_TILE
                )
            }
            cachedPalette = CatalogPalette(built, ids, flatQuadLab)
            initialized = true
        }
    }

    fun getPalette(): CatalogPalette {
        ensureInitialized()
        return cachedPalette!!
    }

    fun getSprite(tileId: Int): Bitmap? {
        ensureInitialized()
        if (tileId !in tiles.indices) return null
        spriteCache.get(tileId)?.let { return it }
        synchronized(lock) {
            spriteCache.get(tileId)?.let { return it }
            val glyph = tiles[tileId].glyph
            val bitmap = renderNormalizedSpriteLocked(glyph, SPRITE_SIZE_PX, targetCellCoverage)
            spriteCache.put(tileId, bitmap)
            return bitmap
        }
    }

    fun createTrueColorFilter(
        tileId: Int,
        targetArgb: Int,
        matrixScratch: FloatArray
    ): ColorMatrixColorFilter? {
        ensureInitialized()
        if (tileId !in tiles.indices) return null
        val tile = tiles[tileId]
        EmojiMatcher.computeTrueColorMatrix(
            targetArgb = targetArgb,
            fgR = tile.fgR,
            fgG = tile.fgG,
            fgB = tile.fgB,
            coverage = tile.coverage,
            outMatrix = matrixScratch,
            referenceCoverage = targetCellCoverage
        )
        return ColorMatrixColorFilter(matrixScratch)
    }

    fun createEmojiPaint(textSizePx: Float): Paint {
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            textSize = textSizePx
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }
    }

    fun drawCenteredGlyph(
        canvas: Canvas,
        glyph: String,
        left: Float,
        top: Float,
        cellSize: Float,
        paint: Paint
    ) {
        val fm = paint.fontMetrics
        val cx = left + cellSize * 0.5f
        val baseline = top + cellSize * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(glyph, cx, baseline, paint)
    }

    private fun ensureScratchLocked() {
        if (scratchBitmap == null || scratchBitmap?.isRecycled == true) {
            val bmp = Bitmap.createBitmap(SPRITE_SIZE_PX, SPRITE_SIZE_PX, Bitmap.Config.ARGB_8888)
            scratchBitmap = bmp
            scratchCanvas = Canvas(bmp)
            scratchPaint = createEmojiPaint(SPRITE_SIZE_PX * 0.86f)
            scratchPixels = IntArray(SPRITE_SIZE_PX * SPRITE_SIZE_PX)
        }
    }

    /**
     * Renders a glyph at native 128px NotoColorEmoji strike size, tightly crops transparent
     * margins, and adaptively area-scales it to match the Multicolor heart's exact lit pixel
     * footprint (~46% ink / ~54% black gap) so white backgrounds and skin match seamlessly.
     */
    private fun renderNormalizedSpriteLocked(
        glyph: String,
        sizePx: Int,
        heartCoverage: Float
    ): Bitmap {
        ensureScratchLocked()
        val raw = scratchBitmap!!
        val rawCanvas = scratchCanvas!!
        val paint = scratchPaint!!
        val px = scratchPixels!!

        raw.eraseColor(Color.TRANSPARENT)
        drawCenteredGlyph(rawCanvas, glyph, 0f, 0f, sizePx.toFloat(), paint)
        raw.getPixels(px, 0, sizePx, 0, 0, sizePx, sizePx)

        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(out)
        val rawAlphaSum = findTightAlphaBoundsAndSum(px, sizePx, sizePx, scratchSrcRect)
        if (rawAlphaSum > 0.5) {
            computeAreaNormalizedFitRect(
                src = scratchSrcRect,
                rawAlphaSum = rawAlphaSum,
                canvasSize = sizePx.toFloat(),
                targetCoverage = heartCoverage,
                outDst = scratchDstRect
            )
            outCanvas.drawBitmap(raw, scratchSrcRect, scratchDstRect, scratchFilterPaint)
        } else {
            outCanvas.drawBitmap(raw, 0f, 0f, scratchFilterPaint)
        }
        return out
    }

    private fun findTightAlphaBoundsAndSum(
        pixels: IntArray,
        width: Int,
        height: Int,
        outRect: Rect
    ): Double {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        var alphaSum = 0.0
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val a = (pixels[rowOff + x] ushr 24) and 0xFF
                if (a > 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                if (a > 0) {
                    alphaSum += a / 255.0
                }
            }
        }
        if (maxX < minX || maxY < minY) return 0.0
        outRect.set(minX, minY, maxX + 1, maxY + 1)
        return alphaSum
    }

    /**
     * Detects rigid full-corner rectangular glyphs (solid boxes, cards, frames, walls)
     * that create a harsh graph-paper checkerboard across bright backgrounds.
     */
    private fun isBoxyRectangle(
        pixels: IntArray,
        width: Int,
        bounds: Rect,
        rawAlphaSum: Double
    ): Boolean {
        val cw = bounds.width()
        val ch = bounds.height()
        if (cw < 6 || ch < 6) return false
        val cropFill = rawAlphaSum / (cw * ch).toDouble()
        if (cropFill < BOX_MIN_OVERALL_FILL) return false

        val zoneW = max(1, (cw * CORNER_ZONE_FRACTION).toInt())
        val zoneH = max(1, (ch * CORNER_ZONE_FRACTION).toInt())

        val tl = measureRegionAlpha(pixels, width, bounds.left, bounds.top, zoneW, zoneH)
        val tr = measureRegionAlpha(pixels, width, bounds.right - zoneW, bounds.top, zoneW, zoneH)
        val bl = measureRegionAlpha(pixels, width, bounds.left, bounds.bottom - zoneH, zoneW, zoneH)
        val br = measureRegionAlpha(pixels, width, bounds.right - zoneW, bounds.bottom - zoneH, zoneW, zoneH)
        return tl >= BOX_CORNER_ALPHA_MIN &&
            tr >= BOX_CORNER_ALPHA_MIN &&
            bl >= BOX_CORNER_ALPHA_MIN &&
            br >= BOX_CORNER_ALPHA_MIN
    }

    private fun measureRegionAlpha(
        pixels: IntArray,
        stride: Int,
        startX: Int,
        startY: Int,
        regionW: Int,
        regionH: Int
    ): Double {
        var sum = 0.0
        val count = (regionW * regionH).coerceAtLeast(1).toDouble()
        for (y in startY until startY + regionH) {
            val rowOff = y * stride
            for (x in startX until startX + regionW) {
                sum += ((pixels[rowOff + x] ushr 24) and 0xFF) / 255.0
            }
        }
        return sum / count
    }

    /**
     * Scales each emoji uniformly so its visible alpha area matches the Multicolor heart baseline,
     * clamped inside `[MIN_GLYPH_SPAN, MAX_GLYPH_SPAN]` so every tile keeps crisp dark spacing.
     */
    private fun computeAreaNormalizedFitRect(
        src: Rect,
        rawAlphaSum: Double,
        canvasSize: Float,
        targetCoverage: Float,
        outDst: RectF
    ) {
        val sw = src.width().coerceAtLeast(1).toFloat()
        val sh = src.height().coerceAtLeast(1).toFloat()
        val maxSide = max(sw, sh)

        val targetAreaPx = targetCoverage * canvasSize * canvasSize
        val scaleByArea = sqrt(targetAreaPx / rawAlphaSum.coerceAtLeast(1.0)).toFloat()

        val minScale = (canvasSize * MIN_GLYPH_SPAN) / maxSide
        val maxScale = (canvasSize * MAX_GLYPH_SPAN) / maxSide
        val scale = scaleByArea.coerceIn(minScale, maxScale)

        val dw = sw * scale
        val dh = sh * scale
        val left = (canvasSize - dw) * 0.5f
        val top = (canvasSize - dh) * 0.5f
        outDst.set(left, top, left + dw, top + dh)
    }

    private fun buildCatalog(heartCoverage: Float): List<EmojiTile> {
        val glyphs = EmojiPalette.glyphs
        val result = ArrayList<EmojiTile>(glyphs.size)

        val rawBitmap = Bitmap.createBitmap(SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, Bitmap.Config.ARGB_8888)
        val rawCanvas = Canvas(rawBitmap)
        val normBitmap = Bitmap.createBitmap(SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, Bitmap.Config.ARGB_8888)
        val normCanvas = Canvas(normBitmap)
        val samplePaint = createEmojiPaint(SAMPLE_SIZE_PX * 0.86f)
        val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val pixels = IntArray(SAMPLE_SIZE_PX * SAMPLE_SIZE_PX)
        val boundsRect = Rect()
        val dstRect = RectF()

        val half = SAMPLE_SIZE_PX / 2
        val quadPixels = (half * half).toDouble()
        val totalPixels = pixels.size.toDouble()

        val rQuad = DoubleArray(4)
        val gQuad = DoubleArray(4)
        val bQuad = DoubleArray(4)
        val aQuad = DoubleArray(4)
        val tmpLab = FloatArray(3)

        var nextId = 0
        for (glyph in glyphs) {
            if (!samplePaint.hasGlyph(glyph)) continue
            samplePaint.getTextBounds(glyph, 0, glyph.length, boundsRect)
            if (boundsRect.width() <= 0 || boundsRect.height() <= 0) continue

            rawBitmap.eraseColor(Color.TRANSPARENT)
            drawCenteredGlyph(rawCanvas, glyph, 0f, 0f, SAMPLE_SIZE_PX.toFloat(), samplePaint)
            rawBitmap.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)

            val rawAlphaSum = findTightAlphaBoundsAndSum(pixels, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, boundsRect)
            if (rawAlphaSum <= 0.5) continue

            // Filter out ultra-thin/elongated stick glyphs and rigid rectangular wall blocks.
            val cropW = boundsRect.width().toFloat()
            val cropH = boundsRect.height().toFloat()
            val aspectFill = min(cropW, cropH) / max(cropW, cropH)
            if (aspectFill < MIN_ASPECT_FILL) continue
            val rawCropFill = (rawAlphaSum / (cropW * cropH).toDouble()).toFloat()
            if (rawCropFill < MIN_RAW_CROP_FILL) continue
            if (isBoxyRectangle(pixels, SAMPLE_SIZE_PX, boundsRect, rawAlphaSum)) continue

            computeAreaNormalizedFitRect(
                src = boundsRect,
                rawAlphaSum = rawAlphaSum,
                canvasSize = SAMPLE_SIZE_PX.toFloat(),
                targetCoverage = heartCoverage,
                outDst = dstRect
            )
            normBitmap.eraseColor(Color.TRANSPARENT)
            normCanvas.drawBitmap(rawBitmap, boundsRect, dstRect, filterPaint)
            normBitmap.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)

            rQuad.fill(0.0)
            gQuad.fill(0.0)
            bQuad.fill(0.0)
            aQuad.fill(0.0)
            var alphaSum = 0.0
            var rTotal = 0.0
            var gTotal = 0.0
            var bTotal = 0.0
            var maxLum = 0f

            for (y in 0 until SAMPLE_SIZE_PX) {
                val qRow = if (y < half) 0 else 2
                val rowOff = y * SAMPLE_SIZE_PX
                for (x in 0 until SAMPLE_SIZE_PX) {
                    val pixel = pixels[rowOff + x]
                    val a = (pixel ushr 24) and 0xFF
                    if (a == 0) continue
                    val af = a / 255.0
                    alphaSum += af
                    val ri = (pixel ushr 16) and 0xFF
                    val gi = (pixel ushr 8) and 0xFF
                    val bi = pixel and 0xFF
                    val r = ri * af
                    val g = gi * af
                    val b = bi * af
                    rTotal += r
                    gTotal += g
                    bTotal += b
                    if (a > 24) {
                        val lum = 0.2126f * ri + 0.7152f * gi + 0.0722f * bi
                        if (lum > maxLum) maxLum = lum
                    }
                    val qIdx = qRow + if (x < half) 0 else 1
                    rQuad[qIdx] += r
                    gQuad[qIdx] += g
                    bQuad[qIdx] += b
                    aQuad[qIdx] += af
                }
            }

            val coverage = (alphaSum / totalPixels).toFloat()
            if (coverage < MIN_NORMALIZED_COVERAGE || alphaSum <= 0.001) continue

            // Robust body color: ignore very dark internal outlines/eyes/mouths so they don't
            // artificially depress fgLum and over-brighten the emoji's face/body.
            val darkFloor = if (maxLum > 42f) max(22f, maxLum * 0.25f) else 0f
            var bodyAlpha = 0.0
            var bodyR = 0.0
            var bodyG = 0.0
            var bodyB = 0.0
            if (darkFloor > 0f) {
                for (pixel in pixels) {
                    val a = (pixel ushr 24) and 0xFF
                    if (a <= 16) continue
                    val ri = (pixel ushr 16) and 0xFF
                    val gi = (pixel ushr 8) and 0xFF
                    val bi = pixel and 0xFF
                    val lum = 0.2126f * ri + 0.7152f * gi + 0.0722f * bi
                    if (lum < darkFloor) continue
                    val af = a / 255.0
                    bodyAlpha += af
                    bodyR += ri * af
                    bodyG += gi * af
                    bodyB += bi * af
                }
            }

            val fgR: Int
            val fgG: Int
            val fgB: Int
            if (bodyAlpha > alphaSum * 0.25) {
                fgR = (bodyR / bodyAlpha).toInt().coerceIn(1, 255)
                fgG = (bodyG / bodyAlpha).toInt().coerceIn(1, 255)
                fgB = (bodyB / bodyAlpha).toInt().coerceIn(1, 255)
            } else {
                fgR = (rTotal / alphaSum).toInt().coerceIn(1, 255)
                fgG = (gTotal / alphaSum).toInt().coerceIn(1, 255)
                fgB = (bTotal / alphaSum).toInt().coerceIn(1, 255)
            }

            val fgLum = 0.2126f * fgR + 0.7152f * fgG + 0.0722f * fgB
            if (fgLum < MIN_FG_LUMINANCE) continue

            val quadLab = FloatArray(EmojiMatcher.FLOATS_PER_TILE)
            for (q in 0..3) {
                val qa = aQuad[q]
                val qCov = (qa / quadPixels).coerceIn(0.0, 1.0)
                val qR: Int
                val qG: Int
                val qB: Int
                if (qa > 0.5) {
                    val weight = if (qCov < 0.22) qCov / 0.22 * 0.75 else (0.70 + 0.30 * qCov)
                    qR = ((rQuad[q] / qa) * weight).toInt().coerceIn(0, 255)
                    qG = ((gQuad[q] / qa) * weight).toInt().coerceIn(0, 255)
                    qB = ((bQuad[q] / qa) * weight).toInt().coerceIn(0, 255)
                } else {
                    qR = 0; qG = 0; qB = 0
                }
                ColorSpace.rgbToLab(qR, qG, qB, tmpLab)
                val base = q * 3
                quadLab[base] = tmpLab[0]
                quadLab[base + 1] = tmpLab[1]
                quadLab[base + 2] = tmpLab[2]
            }

            result.add(
                EmojiTile(
                    id = nextId++,
                    glyph = glyph,
                    quadLab = quadLab,
                    fgR = fgR,
                    fgG = fgG,
                    fgB = fgB,
                    coverage = coverage
                )
            )
        }

        rawBitmap.recycle()
        normBitmap.recycle()
        return result
    }

    fun trimSpriteCache() {
        spriteCache.evictAll()
    }

    fun clearCaches() {
        synchronized(lock) {
            spriteCache.evictAll()
            scratchBitmap?.let { if (!it.isRecycled) it.recycle() }
            scratchBitmap = null
            scratchCanvas = null
            scratchPaint = null
            scratchPixels = null
        }
    }

    companion object {
        private const val SAMPLE_SIZE_PX = 48
        const val SPRITE_SIZE_PX = 128
        private const val DEFAULT_HEART_COVERAGE = 0.46f
        private const val MIN_GLYPH_SPAN = 0.56f
        private const val MAX_GLYPH_SPAN = 0.80f
        private const val MIN_ASPECT_FILL = 0.50f
        private const val MIN_RAW_CROP_FILL = 0.34f
        private const val MIN_NORMALIZED_COVERAGE = 0.24f
        private const val MIN_FG_LUMINANCE = 18f
        private const val CORNER_ZONE_FRACTION = 0.20f
        private const val BOX_MIN_OVERALL_FILL = 0.84
        private const val BOX_CORNER_ALPHA_MIN = 0.72
        private const val MAX_SPRITE_CACHE_BYTES = 40 * 1024 * 1024
    }
}
