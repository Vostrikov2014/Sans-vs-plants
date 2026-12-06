package com.vostrikov.sansvsplants.ui

import com.vostrikov.sansvsplants.render.PixelFont
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The interface is Russian and the font is hand-made, which makes one class of bug
 * possible and silent: a letter that was never drawn simply does not appear on screen.
 * These tests tie the two together, so a new word or a new glyph has to be honest.
 */
class LocalizationTest {

    @Test
    @DisplayName("every character of every interface string can be drawn")
    fun uiTextHasGlyphs() {
        for (text in Loc.ALL) {
            for (char in text) {
                assertTrue(
                    PixelFont.isSupported(char),
                    "the pixel font has no glyph for '$char' (U+${char.code.toString(16).uppercase()} " +
                        "in \"$text\")",
                )
            }
        }
    }

    @Test
    @DisplayName("the whole uppercase Cyrillic alphabet is present")
    fun cyrillicAlphabetIsComplete() {
        for (char in 'А'..'Я') {
            assertTrue(PixelFont.isSupported(char), "missing letter '$char'")
        }
        assertTrue(PixelFont.isSupported('Ё'), "the dotted ё is part of the alphabet")
        // Lowercase has no glyphs of its own and must fold onto the capital.
        assertTrue(PixelFont.isSupported('щ'), "lowercase resolves through uppercase")
    }

    @Test
    @DisplayName("no interface string is left in Latin letters")
    fun uiTextIsRussian() {
        for (text in Loc.ALL) {
            val latin = text.firstOrNull { it in 'A'..'Z' || it in 'a'..'z' }
            assertFalse(latin != null, "\"$text\" still contains '$latin'")
        }
    }

    @Test
    @DisplayName("the symbols the readouts compose at runtime are drawn too")
    fun numbersAndMarksAreCovered() {
        // Digits and damage pops, the thousands separator of the score, the multiplier
        // sign, the gauge fraction, the toggle marks and the hyphen used in the rules.
        val composed = "0123456789'.,:-+*/()×●★♥ "
        for (char in composed) {
            assertTrue(PixelFont.isSupported(char), "missing symbol '$char'")
        }
    }
}
