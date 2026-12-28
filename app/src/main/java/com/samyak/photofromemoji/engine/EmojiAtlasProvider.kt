package com.samyak.photofromemoji.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.util.SparseArray
import com.samyak.photofromemoji.model.EmojiTile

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
    private val spriteCache = SparseArray<Bitmap>()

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
        synchronized(lock) {
            spriteCache.get(tileId)?.let { return it }
            val glyph = tiles[tileId].glyph
            val bitmap = Bitmap.createBitmap(SPRITE_SIZE_PX, SPRITE_SIZE_PX, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = createEmojiPaint(SPRITE_SIZE_PX * 0.85f)
            drawCenteredGlyph(canvas, glyph, 0f, 0f, SPRITE_SIZE_PX.toFloat(), paint)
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

    private fun buildCatalog(): List<EmojiTile> {
        val glyphs = EmojiPalette.glyphs
        val result = ArrayList<EmojiTile>(glyphs.size)

        val sampleBitmap = Bitmap.createBitmap(SAMPLE_SIZE_PX, SAMPLE_SIZE_PX, Bitmap.Config.ARGB_8888)
        val sampleCanvas = Canvas(sampleBitmap)
        val samplePaint = createEmojiPaint(SAMPLE_SIZE_PX * 0.84f)
        val pixels = IntArray(SAMPLE_SIZE_PX * SAMPLE_SIZE_PX)
        val rect = Rect()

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
            samplePaint.getTextBounds(glyph, 0, glyph.length, rect)
            if (rect.width() <= 0 || rect.height() <= 0) continue

            sampleBitmap.eraseColor(Color.TRANSPARENT)
            drawCenteredGlyph(sampleCanvas, glyph, 0f, 0f, SAMPLE_SIZE_PX.toFloat(), samplePaint)
            sampleBitmap.getPixels(pixels, 0, SAMPLE_SIZE_PX, 0, 0, SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)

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

            // Match against foreground emoji color (with soft coverage weight) so ~55%-coverage
            // skin-tone faces & hands aren't diluted 45% toward black into muddy dark brown.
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

        sampleBitmap.recycle()
        return result
    }

    fun clearCaches() {
        synchronized(lock) {
            for (i in 0 until spriteCache.size()) {
                val bmp = spriteCache.valueAt(i)
                if (!bmp.isRecycled) bmp.recycle()
            }
            spriteCache.clear()
        }
    }

    companion object {
        private const val SAMPLE_SIZE_PX = 20
        const val SPRITE_SIZE_PX = 96
        private const val MIN_COVERAGE = 0.25f
    }
}
