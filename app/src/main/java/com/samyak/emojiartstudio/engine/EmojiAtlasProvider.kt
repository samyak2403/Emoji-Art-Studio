package com.samyak.emojiartstudio.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.util.LruCache
import com.samyak.emojiartstudio.model.EmojiTile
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
            val bitmap = renderNormalizedStampLocked(glyph, SPRITE_SIZE_PX, targetCellCoverage)
            spriteCache.put(tileId, bitmap)
            return bitmap
        }
    }

    /**
     * Paints a pure `#FFFFFF` clean emoji stamp with the exact photo cell RGB via `SRC_IN` —
     * guaranteeing 100% identical brightness, contrast, and hue purity to `Multicolor ♥`.
     */
    fun createCleanStampFilter(targetArgb: Int): ColorFilter {
        return PorterDuffColorFilter(targetArgb, PorterDuff.Mode.SRC_IN)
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
     * Converts a raw color emoji bitmap in-place into a razor-clean `#FFFFFF` solid alpha stamp.
     *  - Solid bodies stay 100% opaque white (zero dull gray noise, exact Multicolor brightness).
     *  - High-contrast dark eyes/smiles/inner lines become crisp laser-cut cutouts so faces stay
     *    instantly recognizable under the 4x loupe.
     *  - Solid monochrome shapes (hearts, circles, stars, moons) stay 100% solid.
     */
    private fun convertToCleanWhiteStampInPlace(pixels: IntArray): Double {
        val hist = IntArray(256)
        var litCount = 0
        for (p in pixels) {
            val a = (p ushr 24) and 0xFF
            if (a <= 40) continue
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val lum = ((r * 77 + g * 150 + b * 29) ushr 8).coerceIn(0, 255)
            hist[lum]++
            litCount++
        }
        if (litCount == 0) return 0.0

        val p75Target = (litCount * 0.75f).toInt().coerceAtLeast(1)
        var acc = 0
        var p75Lum = 180
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= p75Target) {
                p75Lum = v
                break
            }
        }

        // Solid dark shapes (🖤, ⚫, 🌑) have no bright body vs dark eyes — render completely solid.
        val useFeatureCutout = p75Lum >= CUTOUT_MIN_BODY_LUM
        val lowCut = p75Lum * CUTOUT_LOW_RATIO
        val highCut = p75Lum * CUTOUT_HIGH_RATIO
        val span = (highCut - lowCut).coerceAtLeast(1f)

        var alphaSum = 0.0
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = (p ushr 24) and 0xFF
            if (a == 0) {
                pixels[i] = 0
                continue
            }
            val featureAlpha = if (!useFeatureCutout) {
                1f
            } else {
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val lum = (r * 77 + g * 150 + b * 29) / 256f
                when {
                    lum >= highCut -> 1f
                    lum <= lowCut -> FEATURE_CUTOUT_ALPHA
                    else -> {
                        val t = (lum - lowCut) / span
                        val smooth = t * t * (3f - 2f * t)
                        FEATURE_CUTOUT_ALPHA + (1f - FEATURE_CUTOUT_ALPHA) * smooth
                    }
                }
            }
            val outA = (a * featureAlpha).toInt().coerceIn(0, 255)
            pixels[i] = (outA shl 24) or 0x00FFFFFF
            alphaSum += outA / 255.0
        }
        return alphaSum
    }

    /**
     * Renders a curated emoji at native 128px strike size, converts it into a solid `#FFFFFF`
     * clean stamp (preserving crisp eye/smile cutouts), and adaptively scales it so its total
     * lit alpha matches the Multicolor heart baseline (~46% ink / ~54% crisp black gap).
     */
    private fun renderNormalizedStampLocked(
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

        val stampedAlphaSum = convertToCleanWhiteStampInPlace(px)
        raw.setPixels(px, 0, sizePx, 0, 0, sizePx, sizePx)

        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(out)
        val foundBounds = findTightAlphaBounds(px, sizePx, sizePx, scratchSrcRect)
        if (foundBounds && stampedAlphaSum > 0.5) {
            computeAreaNormalizedFitRect(
                src = scratchSrcRect,
                stampedAlphaSum = stampedAlphaSum,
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

    private fun findTightAlphaBounds(
        pixels: IntArray,
        width: Int,
        height: Int,
        outRect: Rect
    ): Boolean {
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                if (((pixels[rowOff + x] ushr 24) and 0xFF) > 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return false
        outRect.set(minX, minY, maxX + 1, maxY + 1)
        return true
    }

    private fun isBoxyRectangle(
        pixels: IntArray,
        width: Int,
        bounds: Rect,
        alphaSum: Double
    ): Boolean {
        val cw = bounds.width()
        val ch = bounds.height()
        if (cw < 6 || ch < 6) return false
        val cropFill = alphaSum / (cw * ch).toDouble()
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

    private fun computeAreaNormalizedFitRect(
        src: Rect,
        stampedAlphaSum: Double,
        canvasSize: Float,
        targetCoverage: Float,
        outDst: RectF
    ) {
        val sw = src.width().coerceAtLeast(1).toFloat()
        val sh = src.height().coerceAtLeast(1).toFloat()
        val maxSide = max(sw, sh)

        val targetAreaPx = targetCoverage * canvasSize * canvasSize
        val scaleByArea = sqrt(targetAreaPx / stampedAlphaSum.coerceAtLeast(1.0)).toFloat()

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
        val glyphs = EmojiPalette.cleanPortraitGlyphs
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
        val aQuad = DoubleArray(4)

        var nextId = 0
        for (glyph in glyphs) {
            if (!samplePaint.hasGlyph(glyph)) continue
            samplePaint.getTextBounds(glyph, 0, glyph.length, boundsRect)
            if (boundsRect.width() <= 0 || boundsRect.height() <= 0) continue

            rawBitmap.eraseColor(Color.TRANSPARENT)
            drawCenteredGlyph(rawCanvas, glyph, 0f, 0f, SAMPLE_SIZE_PX.toFloat(), samplePaint)
            rawBitmap.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)

            val stampedAlphaSum = convertToCleanWhiteStampInPlace(pixels)
            if (stampedAlphaSum <= 0.5) continue
            if (!findTightAlphaBounds(pixels, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, boundsRect)) continue

            val cropW = boundsRect.width().toFloat()
            val cropH = boundsRect.height().toFloat()
            val aspectFill = min(cropW, cropH) / max(cropW, cropH)
            if (aspectFill < MIN_ASPECT_FILL) continue
            val cropFill = (stampedAlphaSum / (cropW * cropH).toDouble()).toFloat()
            if (cropFill < MIN_RAW_CROP_FILL) continue
            if (isBoxyRectangle(pixels, SAMPLE_SIZE_PX, boundsRect, stampedAlphaSum)) continue

            rawBitmap.setPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)
            computeAreaNormalizedFitRect(
                src = boundsRect,
                stampedAlphaSum = stampedAlphaSum,
                canvasSize = SAMPLE_SIZE_PX.toFloat(),
                targetCoverage = heartCoverage,
                outDst = dstRect
            )
            normBitmap.eraseColor(Color.TRANSPARENT)
            normCanvas.drawBitmap(rawBitmap, boundsRect, dstRect, filterPaint)
            normBitmap.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)

            aQuad.fill(0.0)
            var alphaSum = 0.0
            for (y in 0 until SAMPLE_SIZE_PX) {
                val qRow = if (y < half) 0 else 2
                val rowOff = y * SAMPLE_SIZE_PX
                for (x in 0 until SAMPLE_SIZE_PX) {
                    val a = (pixels[rowOff + x] ushr 24) and 0xFF
                    if (a == 0) continue
                    val af = a / 255.0
                    alphaSum += af
                    val qIdx = qRow + if (x < half) 0 else 1
                    aQuad[qIdx] += af
                }
            }

            val coverage = (alphaSum / totalPixels).toFloat()
            if (coverage < MIN_NORMALIZED_COVERAGE) continue

            // Silhouette-only Lab fingerprint (neutral white stamp so edges match photo luminance).
            val quadLab = FloatArray(EmojiMatcher.FLOATS_PER_TILE)
            for (q in 0..3) {
                val qCov = (aQuad[q] / quadPixels).coerceIn(0.0, 1.0).toFloat()
                val base = q * 3
                quadLab[base] = qCov * 100f
                quadLab[base + 1] = 0f
                quadLab[base + 2] = 0f
            }

            result.add(
                EmojiTile(
                    id = nextId++,
                    glyph = glyph,
                    quadLab = quadLab,
                    fgR = 255,
                    fgG = 255,
                    fgB = 255,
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
        private const val CUTOUT_MIN_BODY_LUM = 58
        private const val CUTOUT_LOW_RATIO = 0.34f
        private const val CUTOUT_HIGH_RATIO = 0.58f
        private const val FEATURE_CUTOUT_ALPHA = 0.08f
        private const val MIN_GLYPH_SPAN = 0.58f
        private const val MAX_GLYPH_SPAN = 0.82f
        private const val MIN_ASPECT_FILL = 0.54f
        private const val MIN_RAW_CROP_FILL = 0.36f
        private const val MIN_NORMALIZED_COVERAGE = 0.24f
        private const val CORNER_ZONE_FRACTION = 0.20f
        private const val BOX_MIN_OVERALL_FILL = 0.84
        private const val BOX_CORNER_ALPHA_MIN = 0.72
        private const val MAX_SPRITE_CACHE_BYTES = 40 * 1024 * 1024
    }
}
