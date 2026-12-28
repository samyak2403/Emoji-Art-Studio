package com.samyak.photofromemoji.model

data class EmojiTile(
    val id: Int,
    val glyph: String,
    val quadLab: FloatArray,
    val fgR: Int,
    val fgG: Int,
    val fgB: Int,
    val coverage: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmojiTile) return false
        return id == other.id &&
            glyph == other.glyph &&
            quadLab.contentEquals(other.quadLab) &&
            fgR == other.fgR &&
            fgG == other.fgG &&
            fgB == other.fgB &&
            coverage == other.coverage
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + glyph.hashCode()
        result = 31 * result + quadLab.contentHashCode()
        result = 31 * result + fgR
        result = 31 * result + fgG
        result = 31 * result + fgB
        result = 31 * result + coverage.hashCode()
        return result
    }
}
