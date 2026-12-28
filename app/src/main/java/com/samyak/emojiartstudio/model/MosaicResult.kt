package com.samyak.emojiartstudio.model

import android.graphics.Bitmap
import android.graphics.Color

data class MosaicResult(
    val previewBitmap: Bitmap,
    val mode: MosaicMode,
    val columns: Int,
    val rows: Int,
    val tileIds: IntArray,
    val cellColors: IntArray,
    val uniqueEmojiCount: Int,
    val renderTimeMs: Long,
    val backgroundColorArgb: Int = Color.BLACK
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MosaicResult) return false
        return previewBitmap == other.previewBitmap &&
            mode == other.mode &&
            columns == other.columns &&
            rows == other.rows &&
            tileIds.contentEquals(other.tileIds) &&
            cellColors.contentEquals(other.cellColors) &&
            uniqueEmojiCount == other.uniqueEmojiCount &&
            renderTimeMs == other.renderTimeMs &&
            backgroundColorArgb == other.backgroundColorArgb
    }

    override fun hashCode(): Int {
        var result = previewBitmap.hashCode()
        result = 31 * result + mode.hashCode()
        result = 31 * result + columns
        result = 31 * result + rows
        result = 31 * result + tileIds.contentHashCode()
        result = 31 * result + cellColors.contentHashCode()
        result = 31 * result + uniqueEmojiCount
        result = 31 * result + renderTimeMs.hashCode()
        result = 31 * result + backgroundColorArgb
        return result
    }
}
