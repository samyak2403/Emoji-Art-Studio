package com.samyak.emojiartstudio.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.samyak.emojiartstudio.model.BannerAsset
import com.samyak.emojiartstudio.model.MosaicMode
import com.samyak.emojiartstudio.model.MosaicResult
import com.samyak.emojiartstudio.model.ProcessingParticles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class EmojiMosaicEngine(
    val atlasProvider: EmojiAtlasProvider = EmojiAtlasProvider()
) {

    suspend fun generate(
        source: Bitmap,
        mode: MosaicMode = MosaicMode.EMOJIS,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): MosaicResult = withContext(Dispatchers.Default) {
        val startMs = System.currentTimeMillis()
        onProgress(0.08f, "Preparing palette…")

        val palette = atlasProvider.getPalette()
        val tileCount = palette.tileIds.size
        currentCoroutineContext().ensureActive()

        val (cols, rows) = EmojiMatcher.calculateAutoGridSize(
            sourceWidth = source.width,
            sourceHeight = source.height
        )

        val subW = cols * 2
        val subH = rows * 2
        val sampled = Bitmap.createScaledBitmap(source, subW, subH, true)
        val subPixels = IntArray(subW * subH)
        sampled.getPixels(subPixels, 0, subW, 0, 0, subW, subH)
        if (sampled != source) sampled.recycle()

        val subAlpha = IntArray(subPixels.size) { i -> (subPixels[i] ushr 24) and 0xFF }
        EmojiMatcher.autoEnhanceArgbPixels(subPixels, subW, subH)
        onProgress(0.24f, "Matching emojis…")

        val cellCount = cols * rows
        val tileIds = IntArray(cellCount)
        val cellColors = IntArray(cellCount)

        val palIds = palette.tileIds
        val palQuadLab = palette.quadLab

        val workers = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val completedRows = AtomicInteger(0)

        coroutineScope {
            val chunkSize = ((rows + workers - 1) / workers).coerceAtLeast(1)
            (0 until workers).map { workerIdx ->
                val yStart = workerIdx * chunkSize
                val yEnd = min(rows, yStart + chunkSize)
                async {
                    if (yStart >= yEnd) return@async
                    val targetQuad = FloatArray(EmojiMatcher.FLOATS_PER_TILE)
                    val labTmp = FloatArray(3)

                    for (y in yStart until yEnd) {
                        ensureActive()
                        val subRow0 = (y * 2) * subW
                        val subRow1 = subRow0 + subW
                        val outRow = y * cols

                        for (x in 0 until cols) {
                            val sx0 = x * 2
                            val sx1 = sx0 + 1
                            val p0 = subPixels[subRow0 + sx0]
                            val p1 = subPixels[subRow0 + sx1]
                            val p2 = subPixels[subRow1 + sx0]
                            val p3 = subPixels[subRow1 + sx1]

                            val aAvg = (subAlpha[subRow0 + sx0] + subAlpha[subRow0 + sx1] +
                                subAlpha[subRow1 + sx0] + subAlpha[subRow1 + sx1]) ushr 2

                            val outIdx = outRow + x
                            if (aAvg < 12) {
                                tileIds[outIdx] = -1
                                cellColors[outIdx] = Color.TRANSPARENT
                                continue
                            }

                            ColorSpace.argbToLab(p0, labTmp)
                            targetQuad[0] = labTmp[0]; targetQuad[1] = labTmp[1]; targetQuad[2] = labTmp[2]
                            ColorSpace.argbToLab(p1, labTmp)
                            targetQuad[3] = labTmp[0]; targetQuad[4] = labTmp[1]; targetQuad[5] = labTmp[2]
                            ColorSpace.argbToLab(p2, labTmp)
                            targetQuad[6] = labTmp[0]; targetQuad[7] = labTmp[1]; targetQuad[8] = labTmp[2]
                            ColorSpace.argbToLab(p3, labTmp)
                            targetQuad[9] = labTmp[0]; targetQuad[10] = labTmp[1]; targetQuad[11] = labTmp[2]

                            val bestIdx = EmojiMatcher.findBestQuadrantIndex(
                                targetQuadLab = targetQuad,
                                targetOffset = 0,
                                paletteQuadLab = palQuadLab,
                                tileCount = tileCount,
                                cellX = x,
                                cellY = y
                            )
                            tileIds[outIdx] = palIds[bestIdx]
                            cellColors[outIdx] = EmojiMatcher.averageQuadArgb(p0, p1, p2, p3)
                        }

                        val done = completedRows.incrementAndGet()
                        if (done % 14 == 0) {
                            onProgress(0.24f + (done.toFloat() / rows) * 0.46f, "Matching emojis…")
                        }
                    }
                }
            }.awaitAll()
        }

        val usedSet = HashSet<Int>(512)
        for (id in tileIds) if (id >= 0) usedSet.add(id)

        onProgress(0.72f, "Rendering portrait…")
        val previewBitmap = renderBitmapForMode(
            mode = mode,
            cols = cols,
            rows = rows,
            tileIds = tileIds,
            cellColors = cellColors,
            backgroundColor = Color.BLACK,
            maxDimension = PREVIEW_MAX_DIMENSION,
            maxPixels = PREVIEW_MAX_PIXELS,
            maxCellPx = PREVIEW_MAX_CELL_PX,
            onProgress = { renderFrac ->
                onProgress(0.72f + renderFrac * 0.26f, "Rendering portrait…")
            }
        )

        val elapsed = System.currentTimeMillis() - startMs
        onProgress(1f, "Done")

        MosaicResult(
            previewBitmap = previewBitmap,
            mode = mode,
            columns = cols,
            rows = rows,
            tileIds = tileIds,
            cellColors = cellColors,
            uniqueEmojiCount = usedSet.size,
            renderTimeMs = elapsed,
            backgroundColorArgb = Color.BLACK
        )
    }

    suspend fun generateMulticolorBanner(
        source: Bitmap,
        targetColumns: Int = 136,
        cellPx: Int = 18
    ): Bitmap = generateMulticolorBannerAsset(source, targetColumns, cellPx).bitmap

    suspend fun generateMulticolorBannerAsset(
        source: Bitmap,
        targetColumns: Int = 136,
        cellPx: Int = 18
    ): BannerAsset = withContext(Dispatchers.Default) {
        val trimmed = trimTransparentBounds(source)
        val cols = targetColumns.coerceIn(64, 160)
        val aspect = trimmed.height.toFloat() / trimmed.width.coerceAtLeast(1).toFloat()
        val rows = (cols * aspect).toInt().coerceIn(64, 240)

        val sampled = Bitmap.createScaledBitmap(trimmed, cols, rows, true)
        if (trimmed != source && trimmed != sampled && !trimmed.isRecycled) trimmed.recycle()
        val pixels = IntArray(cols * rows)
        sampled.getPixels(pixels, 0, cols, 0, 0, cols, rows)
        if (sampled != source) sampled.recycle()

        val alphaMask = IntArray(pixels.size) { idx -> (pixels[idx] ushr 24) and 0xFF }
        EmojiMatcher.autoEnhanceArgbPixels(pixels, cols, rows)

        val output = Bitmap.createBitmap(cols * cellPx, rows * cellPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)

        val heartPaint = HeartRenderer.createHeartPaint()
        val heartPath = Path()
        val cellF = cellPx.toFloat()

        // First pass: render full-resolution crisp heart bitmap & count visible heart cells.
        val visibleColors = IntArray(cols * rows)
        var visibleCount = 0
        for (y in 0 until rows) {
            currentCoroutineContext().ensureActive()
            val rowOff = y * cols
            val top = y * cellF
            for (x in 0 until cols) {
                val idx = rowOff + x
                val a = alphaMask[idx]
                if (a < 14) continue
                val c = pixels[idx]
                val r = (((c ushr 16) and 0xFF) * a) / 255
                val g = (((c ushr 8) and 0xFF) * a) / 255
                val b = ((c and 0xFF) * a) / 255
                if (r + g + b < 6) continue
                val finalColor = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                visibleColors[idx] = finalColor
                visibleCount++
                HeartRenderer.drawHeart(
                    canvas = canvas,
                    path = heartPath,
                    paint = heartPaint,
                    colorArgb = finalColor,
                    left = x * cellF,
                    top = top,
                    cellSize = cellF
                )
            }
        }

        buildBannerParticles(
            bitmap = output,
            cols = cols,
            rows = rows,
            visibleColors = visibleColors,
            visibleCount = visibleCount
        )
    }

    private fun buildBannerParticles(
        bitmap: Bitmap,
        cols: Int,
        rows: Int,
        visibleColors: IntArray,
        visibleCount: Int
    ): BannerAsset {
        val targetMax = BANNER_PARTICLE_TARGET
        val stride = if (visibleCount > targetMax) (visibleCount.toDouble() / targetMax.toDouble()) else 1.0
        val capacity = min(visibleCount, targetMax + 64).coerceAtLeast(0)

        val normX = FloatArray(capacity)
        val normY = FloatArray(capacity)
        val colors = IntArray(capacity)
        val startOX = FloatArray(capacity)
        val startOY = FloatArray(capacity)
        val arcX = FloatArray(capacity)
        val arcY = FloatArray(capacity)
        val delays = FloatArray(capacity)
        val scales = FloatArray(capacity)

        var seen = 0
        var nextPick = 0.0
        var out = 0
        val colsF = cols.toFloat().coerceAtLeast(1f)
        val rowsF = rows.toFloat().coerceAtLeast(1f)

        for (y in 0 until rows) {
            val rowOff = y * cols
            for (x in 0 until cols) {
                val col = visibleColors[rowOff + x]
                if (col == 0) continue
                if (seen >= nextPick && out < capacity) {
                    val tx = (x + 0.5f) / colsF
                    val ty = (y + 0.5f) / rowsF
                    normX[out] = tx
                    normY[out] = ty
                    colors[out] = col

                    // Deterministic hash per particle so dust scatters organically from all 4 edges.
                    var h = (x * 73856093) xor (y * 19349663) xor (out * 83492791)
                    h = h xor (h ushr 16)
                    val angle = ((h and 0xFFFF) / 65535.0) * PI * 2.0
                    val dist = 0.52f + (((h ushr 16) and 0xFF) / 255f) * 0.72f
                    val ox = cos(angle).toFloat() * dist
                    val oy = sin(angle).toFloat() * dist
                    startOX[out] = ox
                    startOY[out] = oy

                    // Gentle perpendicular arc drift for silky curved flight paths.
                    val perpSign = if ((h and 1) == 0) 1f else -1f
                    val curveMag = (0.08f + (((h ushr 8) and 0xFF) / 255f) * 0.16f) * perpSign
                    arcX[out] = -sin(angle).toFloat() * curveMag
                    arcY[out] = cos(angle).toFloat() * curveMag

                    // Outer particles start slightly earlier so the silhouette forms ahead of the core.
                    val radialDist = sqrt((tx - 0.5f) * (tx - 0.5f) + (ty - 0.45f) * (ty - 0.45f))
                    val jitter = (((h ushr 24) and 0xFF) / 255f) * 0.24f
                    val edgeLead = (1f - (radialDist * 1.4f).coerceIn(0f, 1f)) * 0.18f
                    delays[out] = (edgeLead + jitter).coerceIn(0f, 0.40f)

                    scales[out] = 1.45f + (((h ushr 4) and 0xFF) / 255f) * 1.85f
                    out++
                    nextPick += stride
                }
                seen++
            }
        }

        // Select up to ~140 bright highlights evenly distributed across the portrait for idle shimmer.
        val brightCandidates = ArrayList<Int>(out / 2)
        for (i in 0 until out) {
            val c = colors[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r * 77 + g * 150 + b * 29) ushr 8
            if (lum >= 105) {
                brightCandidates.add(i)
            }
        }
        val shimmerCount = min(BANNER_SHIMMER_COUNT, brightCandidates.size)
        val shimmerIndices = IntArray(shimmerCount)
        val shimmerPhases = FloatArray(shimmerCount)
        if (shimmerCount > 0) {
            val step = brightCandidates.size.toFloat() / shimmerCount.toFloat()
            for (k in 0 until shimmerCount) {
                val pIdx = brightCandidates[(k * step).toInt().coerceIn(0, brightCandidates.lastIndex)]
                shimmerIndices[k] = pIdx
                shimmerPhases[k] = ((k * 2.3999632f) % (PI * 2.0).toFloat())
            }
        }

        return BannerAsset(
            bitmap = bitmap,
            cols = cols,
            rows = rows,
            targetNormX = normX.copyOf(out),
            targetNormY = normY.copyOf(out),
            colors = colors.copyOf(out),
            startOffsetX = startOX.copyOf(out),
            startOffsetY = startOY.copyOf(out),
            arcCurveX = arcX.copyOf(out),
            arcCurveY = arcY.copyOf(out),
            delays = delays.copyOf(out),
            scales = scales.copyOf(out),
            shimmerIndices = shimmerIndices,
            shimmerPhases = shimmerPhases
        )
    }

    /**
     * Rapidly extracts ~1,400 floating heart particles directly from the user's newly cropped
     * photo so the processing screen animates their exact portrait assembling in real time.
     */
    suspend fun extractProcessingParticles(
        source: Bitmap,
        targetCount: Int = PROCESSING_PARTICLE_TARGET
    ): ProcessingParticles = withContext(Dispatchers.Default) {
        val safeW = source.width.coerceAtLeast(1)
        val safeH = source.height.coerceAtLeast(1)
        val aspect = safeH.toFloat() / safeW.toFloat()
        val idealCols = sqrt((targetCount * 1.15f) / aspect.coerceAtLeast(0.25f)).toInt()
        val cols = idealCols.coerceIn(28, 60)
        val rows = (cols * aspect).toInt().coerceIn(24, 72)

        val sampled = Bitmap.createScaledBitmap(source, cols, rows, true)
        val pixels = IntArray(cols * rows)
        sampled.getPixels(pixels, 0, cols, 0, 0, cols, rows)
        if (sampled != source && !sampled.isRecycled) sampled.recycle()

        val alphaMask = IntArray(pixels.size) { i -> (pixels[i] ushr 24) and 0xFF }
        EmojiMatcher.autoEnhanceArgbPixels(pixels, cols, rows)

        val visibleColors = IntArray(pixels.size)
        var visibleCount = 0
        for (i in pixels.indices) {
            val a = alphaMask[i]
            if (a < 18) continue
            val c = pixels[i]
            val r = (((c ushr 16) and 0xFF) * a) / 255
            val g = (((c ushr 8) and 0xFF) * a) / 255
            val b = ((c and 0xFF) * a) / 255
            if (r + g + b < 14) continue
            visibleColors[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            visibleCount++
        }

        val stride = if (visibleCount > targetCount) visibleCount.toDouble() / targetCount.toDouble() else 1.0
        val capacity = min(visibleCount, targetCount + 32).coerceAtLeast(0)

        val normX = FloatArray(capacity)
        val normY = FloatArray(capacity)
        val colors = IntArray(capacity)
        val startOX = FloatArray(capacity)
        val startOY = FloatArray(capacity)
        val arcX = FloatArray(capacity)
        val arcY = FloatArray(capacity)
        val delays = FloatArray(capacity)
        val scales = FloatArray(capacity)

        var seen = 0
        var nextPick = 0.0
        var out = 0
        val colsF = cols.toFloat().coerceAtLeast(1f)
        val rowsF = rows.toFloat().coerceAtLeast(1f)

        for (y in 0 until rows) {
            val rowOff = y * cols
            for (x in 0 until cols) {
                val col = visibleColors[rowOff + x]
                if (col == 0) continue
                if (seen >= nextPick && out < capacity) {
                    val tx = (x + 0.5f) / colsF
                    val ty = (y + 0.5f) / rowsF
                    normX[out] = tx
                    normY[out] = ty
                    colors[out] = col

                    var h = (x * 73856093) xor (y * 19349663) xor (out * 83492791)
                    h = h xor (h ushr 16)
                    val angle = ((h and 0xFFFF) / 65535.0) * PI * 2.0
                    val dist = 0.45f + (((h ushr 16) and 0xFF) / 255f) * 0.65f
                    startOX[out] = cos(angle).toFloat() * dist
                    startOY[out] = sin(angle).toFloat() * dist

                    val perpSign = if ((h and 1) == 0) 1f else -1f
                    val curveMag = (0.07f + (((h ushr 8) and 0xFF) / 255f) * 0.14f) * perpSign
                    arcX[out] = -sin(angle).toFloat() * curveMag
                    arcY[out] = cos(angle).toFloat() * curveMag

                    val radial = sqrt((tx - 0.5f) * (tx - 0.5f) + (ty - 0.5f) * (ty - 0.5f))
                    val jitter = (((h ushr 24) and 0xFF) / 255f) * 0.24f
                    val edgeLead = (1f - (radial * 1.4f).coerceIn(0f, 1f)) * 0.16f
                    delays[out] = (edgeLead + jitter).coerceIn(0f, 0.38f)

                    scales[out] = 1.45f + (((h ushr 4) and 0xFF) / 255f) * 1.65f
                    out++
                    nextPick += stride
                }
                seen++
            }
        }

        ProcessingParticles(
            aspectRatio = safeW.toFloat() / safeH.toFloat(),
            cols = cols,
            rows = rows,
            targetNormX = normX.copyOf(out),
            targetNormY = normY.copyOf(out),
            colors = colors.copyOf(out),
            startOffsetX = startOX.copyOf(out),
            startOffsetY = startOY.copyOf(out),
            arcCurveX = arcX.copyOf(out),
            arcCurveY = arcY.copyOf(out),
            delays = delays.copyOf(out),
            scales = scales.copyOf(out)
        )
    }

    private fun trimTransparentBounds(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (((px[row + x] ushr 24) and 0xFF) > 16) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return source
        val pad = 8
        val left = (minX - pad).coerceAtLeast(0)
        val top = (minY - pad).coerceAtLeast(0)
        val cropW = (maxX - minX + 1 + pad * 2).coerceAtMost(w - left)
        val cropH = (maxY - minY + 1).coerceAtMost(h - top)
        if (cropW == w && cropH == h) return source
        return Bitmap.createBitmap(source, left, top, cropW, cropH)
    }

    suspend fun switchMode(result: MosaicResult, newMode: MosaicMode): MosaicResult =
        withContext(Dispatchers.Default) {
            if (result.mode == newMode) return@withContext result
            val startMs = System.currentTimeMillis()
            val preview = renderBitmapForMode(
                mode = newMode,
                cols = result.columns,
                rows = result.rows,
                tileIds = result.tileIds,
                cellColors = result.cellColors,
                backgroundColor = result.backgroundColorArgb,
                maxDimension = PREVIEW_MAX_DIMENSION,
                maxPixels = PREVIEW_MAX_PIXELS,
                maxCellPx = PREVIEW_MAX_CELL_PX
            )
            result.copy(
                previewBitmap = preview,
                mode = newMode,
                renderTimeMs = System.currentTimeMillis() - startMs
            )
        }

    suspend fun renderHdExport(result: MosaicResult): Bitmap = withContext(Dispatchers.Default) {
        renderBitmapForMode(
            mode = result.mode,
            cols = result.columns,
            rows = result.rows,
            tileIds = result.tileIds,
            cellColors = result.cellColors,
            backgroundColor = result.backgroundColorArgb,
            maxDimension = HD_MAX_DIMENSION,
            maxPixels = HD_MAX_PIXELS,
            maxCellPx = MAX_EXPORT_CELL_PX
        )
    }

    private suspend fun renderBitmapForMode(
        mode: MosaicMode,
        cols: Int,
        rows: Int,
        tileIds: IntArray,
        cellColors: IntArray,
        backgroundColor: Int,
        maxDimension: Int,
        maxPixels: Long,
        maxCellPx: Int,
        onProgress: (Float) -> Unit = {}
    ): Bitmap {
        val maxEdge = max(cols, rows)
        val cellByEdge = maxDimension / maxEdge
        val cellByArea = sqrt(maxPixels.toDouble() / (cols.toLong() * rows.toLong()).toDouble()).toInt()
        val desiredCellPx = min(maxCellPx, min(cellByEdge, cellByArea)).coerceAtLeast(14)

        val (output, cellPx) = allocateSafeBitmap(cols, rows, desiredCellPx)
        val canvas = Canvas(output)
        canvas.drawColor(backgroundColor)
        val cellF = cellPx.toFloat()

        when (mode) {
            MosaicMode.EMOJIS -> {
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                val dst = RectF()
                val matrixScratch = FloatArray(20)
                var lastTid = -1
                var lastColor = 0
                var lastFilter: android.graphics.ColorMatrixColorFilter? = null
                for (y in 0 until rows) {
                    currentCoroutineContext().ensureActive()
                    val rowOffset = y * cols
                    val top = y * cellF
                    val bottom = (y + 1) * cellF
                    for (x in 0 until cols) {
                        val idx = rowOffset + x
                        val tid = tileIds[idx]
                        if (tid < 0) continue
                        val color = cellColors[idx]
                        if ((color ushr 24) == 0) continue
                        val r = (color ushr 16) and 0xFF
                        val g = (color ushr 8) and 0xFF
                        val b = color and 0xFF
                        if (r + g + b < 4) continue
                        val sprite = atlasProvider.getSprite(tid) ?: continue
                        if (tid != lastTid || color != lastColor) {
                            lastTid = tid
                            lastColor = color
                            lastFilter = atlasProvider.createTrueColorFilter(tid, color, matrixScratch)
                            paint.colorFilter = lastFilter
                        }
                        dst.set(x * cellF, top, (x + 1) * cellF, bottom)
                        canvas.drawBitmap(sprite, null, dst, paint)
                    }
                    if (y % 16 == 0) onProgress((y + 1).toFloat() / rows)
                }
            }

            MosaicMode.MULTICOLOR -> {
                val heartPaint = HeartRenderer.createHeartPaint()
                val heartPath = Path()
                for (y in 0 until rows) {
                    currentCoroutineContext().ensureActive()
                    val rowOffset = y * cols
                    val top = y * cellF
                    for (x in 0 until cols) {
                        val color = cellColors[rowOffset + x]
                        if ((color ushr 24) == 0) continue
                        val r = (color ushr 16) and 0xFF
                        val g = (color ushr 8) and 0xFF
                        val b = color and 0xFF
                        if (r + g + b < 4) continue
                        HeartRenderer.drawHeart(
                            canvas = canvas,
                            path = heartPath,
                            paint = heartPaint,
                            colorArgb = color,
                            left = x * cellF,
                            top = top,
                            cellSize = cellF
                        )
                    }
                    if (y % 20 == 0) onProgress((y + 1).toFloat() / rows)
                }
            }
        }
        return output
    }

    // shortcut: steps down from 8K in-memory Bitmap on low-RAM phones, upgrade to tiled PNG streaming only if >8K is needed
    private fun allocateSafeBitmap(cols: Int, rows: Int, desiredCellPx: Int): Pair<Bitmap, Int> {
        var cell = desiredCellPx
        var trimmedOnce = false
        while (cell >= 12) {
            try {
                return Bitmap.createBitmap(cols * cell, rows * cell, Bitmap.Config.ARGB_8888) to cell
            } catch (_: OutOfMemoryError) {
                if (!trimmedOnce) {
                    atlasProvider.trimSpriteCache()
                    trimmedOnce = true
                } else {
                    cell -= 4
                }
            }
        }
        return Bitmap.createBitmap(cols * 10, rows * 10, Bitmap.Config.ARGB_8888) to 10
    }

    companion object {
        private const val PREVIEW_MAX_DIMENSION = 3840
        private const val PREVIEW_MAX_PIXELS = 11_000_000L
        private const val PREVIEW_MAX_CELL_PX = 48
        private const val HD_MAX_DIMENSION = 7680
        private const val HD_MAX_PIXELS = 40_000_000L
        private const val MAX_EXPORT_CELL_PX = 72
        private const val BANNER_PARTICLE_TARGET = 1800
        private const val BANNER_SHIMMER_COUNT = 140
        private const val PROCESSING_PARTICLE_TARGET = 1400
    }
}
