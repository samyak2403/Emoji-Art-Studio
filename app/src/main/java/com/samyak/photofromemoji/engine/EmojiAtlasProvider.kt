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

class EmojiAtlasProvider {

    class CatalogPalette(
        val tiles: List<EmojiTile>,
        val tileIds: IntArray,
        val quadLab: FloatArray
    )

    private val lock = Any()

    @Volatile
    private var initialized = false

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
            val built = buildCatalog()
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
            val bitmap = renderNormalizedSpriteLocked(glyph, SPRITE_SIZE_PX)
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
            outMatrix = matrixScratch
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
     * margins, and uniformly centers it inside a balanced padded square (matching HeartRenderer's
     * crisp rhythm so adjacent emoji tiles never collide or leave uneven black gaps).
     */
    private fun renderNormalizedSpriteLocked(glyph: String, sizePx: Int): Bitmap {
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
        if (findTightAlphaBounds(px, sizePx, sizePx, scratchSrcRect)) {
            computeCenteredFitRect(scratchSrcRect, sizePx.toFloat(), GLYPH_PAD_FRACTION, scratchDstRect)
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

    private fun computeCenteredFitRect(
        src: Rect,
        canvasSize: Float,
        padFraction: Float,
        outDst: RectF
    ) {
        val inner = canvasSize * (1f - padFraction * 2f)
        val sw = src.width().coerceAtLeast(1).toFloat()
        val sh = src.height().coerceAtLeast(1).toFloat()
        val scale = inner / max(sw, sh)
        val dw = sw * scale
        val dh = sh * scale
        val left = (canvasSize - dw) * 0.5f
        val top = (canvasSize - dh) * 0.5f
        outDst.set(left, top, left + dw, top + dh)
    }

    private fun buildCatalog(): List<EmojiTile> {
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

            if (!findTightAlphaBounds(pixels, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, boundsRect)) continue

            // Filter out ultra-thin/elongated stick glyphs so every tile maintains plump, uniform
            // visual weight comparable to Multicolor hearts.
            val cropW = boundsRect.width().toFloat()
            val cropH = boundsRect.height().toFloat()
            val aspectFill = min(cropW, cropH) / max(cropW, cropH)
            if (aspectFill < MIN_ASPECT_FILL) continue

            computeCenteredFitRect(boundsRect, SAMPLE_SIZE_PX.toFloat(), GLYPH_PAD_FRACTION, dstRect)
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

            for (y in 0 until SAMPLE_SIZE_PX) {
                val qRow = if (y < half) 0 else 2
                val rowOff = y * SAMPLE_SIZE_PX
                for (x in 0 until SAMPLE_SIZE_PX) {
                    val pixel = pixels[rowOff + x]
                    val a = (pixel ushr 24) and 0xFF
                    if (a == 0) continue
                    val af = a / 255.0
                    alphaSum += af
                    val r = ((pixel ushr 16) and 0xFF) * af
                    val g = ((pixel ushr 8) and 0xFF) * af
                    val b = (pixel and 0xFF) * af
                    rTotal += r
                    gTotal += g
                    bTotal += b
                    val qIdx = qRow + if (x < half) 0 else 1
                    rQuad[qIdx] += r
                    gQuad[qIdx] += g
                    bQuad[qIdx] += b
                    aQuad[qIdx] += af
                }
            }

            val coverage = (alphaSum / totalPixels).toFloat()
            if (coverage < MIN_COVERAGE || alphaSum <= 0.001) continue

            val fgR = (rTotal / alphaSum).toInt().coerceIn(1, 255)
            val fgG = (gTotal / alphaSum).toInt().coerceIn(1, 255)
            val fgB = (bTotal / alphaSum).toInt().coerceIn(1, 255)

            // Exclude near-invisible ultra-dark glyphs so highlights never clip with extreme gain.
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
        private const val GLYPH_PAD_FRACTION = 0.08f
        private const val MIN_COVERAGE = 0.38f
        private const val MIN_ASPECT_FILL = 0.48f
        private const val MIN_FG_LUMINANCE = 18f
        private const val MAX_SPRITE_CACHE_BYTES = 40 * 1024 * 1024
    }
}
