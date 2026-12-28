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

    /**
     * Curated clean-shape palette exclusively for portrait rendering:
     * harmonious faces/smileys, hearts, circles, stars, and moons — excluding cluttered objects,
     * multi-figure scenes, boxy squares, and speech bubbles that create visual noise.
     */
    val cleanPortraitGlyphs: List<String> by lazy { loadCleanPortraitGlyphs() }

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

    private fun loadCleanPortraitGlyphs(): List<String> {
        val result = ArrayList<String>(180)
        val seen = HashSet<String>(256)

        fun addIfNew(glyph: String) {
            if (glyph.isNotEmpty() && seen.add(glyph)) {
                result.add(glyph)
            }
        }

        // Priority iconic clean hearts, circles, stars, moons, and rounded forms.
        for (g in CLEAN_SHAPES) addIfNew(g)

        // Add clean expressive face & emotion smileys from JEmoji (no cluttered objects/bubbles).
        val all = EmojiManager.getAllEmojis()
        for (emoji in all) {
            if (emoji.qualification != Qualification.FULLY_QUALIFIED) continue
            if (emoji.group != EmojiGroup.SMILEYS_AND_EMOTION) continue
            val g = emoji.emoji
            if (g in EXCLUDED_SMILEYS) continue
            addIfNew(g)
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

    private val CLEAN_SHAPES = listOf(
        // Hearts
        "❤️", "🩷", "🧡", "💛", "💚", "💙", "🩵", "💜", "🖤", "🤍", "🤎",
        "💗", "💖", "💕", "💞", "💓", "💘", "💝", "❣️", "❤️‍🔥", "🫶",
        // Circles & orbs
        "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "🟤", "🌕", "🌔", "🌓", "🌒", "🌑",
        "🌖", "🌗", "🌘", "🌞", "🌝", "🌛", "🌜", "🌙",
        // Clean simple rounded accents
        "⭐", "🌟", "✨", "💫", "🌸", "🌼", "💧", "🫧", "☀️"
    )

    private val EXCLUDED_SMILEYS = setOf(
        "💯", "💢", "💥", "💫", "💦", "💨", "🕳️", "💬", "👁️‍🗨️", "🗨️", "🗯️", "💭", "💤",
        "💣", "💩", "💀", "☠️", "👻", "👽", "👾", "🤖", "🤡", "👹", "👺", "🙈", "🙉", "🙊",
        "💌", "💟", "❤️‍🩹", "💔", "🫠"
    )
}
