package com.samyak.photofromemoji.engine

import net.fellbaum.jemoji.Emoji
import net.fellbaum.jemoji.EmojiGroup
import net.fellbaum.jemoji.EmojiManager
import net.fellbaum.jemoji.Qualification

/**
 * Dynamically loads all expressive pictorial Unicode emojis from the **JEmoji** library
 * (`net.fellbaum:jemoji`), excluding raw modifiers, rectangular flags, and flat button/sign symbols.
 */
object EmojiPalette {

    val glyphs: List<String> by lazy { loadPictorialGlyphs() }

    private fun loadPictorialGlyphs(): List<String> {
        val all = EmojiManager.getAllEmojis()
        val result = ArrayList<String>(all.size)
        val seen = HashSet<String>(all.size)

        for (emoji in all) {
            if (!isArtisticPictorial(emoji)) continue
            val glyph = emoji.emoji
            if (glyph.isEmpty() || !seen.add(glyph)) continue
            result.add(glyph)
        }
        return result
    }

    private fun isArtisticPictorial(emoji: Emoji): Boolean {
        if (emoji.qualification != Qualification.FULLY_QUALIFIED) return false
        return when (emoji.group) {
            EmojiGroup.SMILEYS_AND_EMOTION,
            EmojiGroup.PEOPLE_AND_BODY,
            EmojiGroup.ANIMALS_AND_NATURE,
            EmojiGroup.FOOD_AND_DRINK,
            EmojiGroup.TRAVEL_AND_PLACES,
            EmojiGroup.ACTIVITIES,
            EmojiGroup.OBJECTS -> true

            EmojiGroup.COMPONENT,
            EmojiGroup.SYMBOLS,
            EmojiGroup.FLAGS -> false
        }
    }
}
