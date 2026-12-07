package com.vostrikov.sansvsplants.render

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The glyph table is a shape; the bake is what turns it into an anti-aliased block. These
 * tests read the numbers the bake writes, so a retuned softness, a threshold that drifts off
 * the 50% level or padding that is too small fails here instead of on the title screen -
 * where the only symptom would be text that looks smeared, or letters with each other's
 * edges bleeding in. A straight stroke edge is grid-aligned and therefore comes out crisp:
 * the smoothing is visible where the shape actually turns, in the corners and the steps.
 *
 * Texel coordinates below use the block the bake writes into: one font pixel of padding on
 * every side, four texels per font pixel, so the ink of the glyph starts at texel 4.
 */
class PixelFontBakeTest {

    private val width = PixelFont.blockWidth
    private val height = PixelFont.blockHeight

    /** The same 35-bit string the table holds, from seven readable rows. */
    private fun bits(vararg rows: String): String = rows.joinToString("") { row ->
        row.map { if (it == '1' || it == '#') '1' else '0' }.joinToString("")
    }

    private fun at(field: FloatArray, texelX: Int, texelY: Int): Float = field[texelY * width + texelX]

    private val solid = PixelFont.coverageOf(bits(*Array(7) { "11111" }))

    @Test
    @DisplayName("the core of a stroke stays fully opaque")
    fun inkCoreStaysSolid() {
        // Two font pixels away from any edge, so no feather can reach these texels.
        for (texelY in 8 until height - 8 step 3) {
            for (texelX in 8 until width - 8 step 3) {
                assertEquals(1f, at(solid, texelX, texelY), 1e-3f, "texel ($texelX, $texelY)")
            }
        }
    }

    @Test
    @DisplayName("the padding stays empty, so no glyph can bleed into its neighbour")
    fun paddingStaysEmpty() {
        for (texelX in 0 until width) {
            assertEquals(0f, at(solid, texelX, 0), "top row, texel $texelX")
            assertEquals(0f, at(solid, texelX, height - 1), "bottom row, texel $texelX")
        }
        for (texelY in 0 until height) {
            assertEquals(0f, at(solid, 0, texelY), "left column, texel $texelY")
            assertEquals(0f, at(solid, width - 1, texelY), "right column, texel $texelY")
        }
    }

    @Test
    @DisplayName("a straight edge lands on a texel boundary, so it grows no halo")
    fun straightEdgeHasNoHalo() {
        // The feather of a straight stroke is at most one texel wide: a wider ramp would read
        // as a glow around the letter instead of as an edge, and would wash out small text.
        assertEquals(0f, at(solid, width / 2, 3), "the texel above the ink must stay empty")
        assertEquals(1f, at(solid, width / 2, 4), 1e-3f, "the first texel of the ink must be fully lit")
    }

    @Test
    @DisplayName("the corner of a single pixel is rounded, its middle is untouched")
    fun cornersAreRounded() {
        val one = PixelFont.coverageOf(bits(".....", ".....", ".....", "..1..", ".....", ".....", "....."))
        // The cell sits at font pixel (2, 3): texels 12..15 across, 16..19 down.
        assertEquals(1f, at(one, 13, 17), 1e-3f, "the middle of a lone pixel must stay solid")
        val corner = at(one, 12, 16)
        assertTrue(corner < 0.95f, "the corner texel is $corner, expected it to be rounded off")
        assertTrue(corner > 0f, "a rounded corner still has to be lit, not clipped away")
        assertEquals(0f, at(one, 11, 15), "nothing may be added outside the rounding")
    }

    @Test
    @DisplayName("a staircase is ironed out: the notch between two pixels gains coverage")
    fun stepsAreFilled() {
        val stair = PixelFont.coverageOf(bits("..1..", "...1.", ".....", ".....", ".....", ".....", "....."))
        // The texel diagonally inside the step is empty in the mask; the blur fills it.
        assertTrue(at(stair, 15, 8) > 0f, "the concave corner is still a hard notch")
    }

    @Test
    @DisplayName("the threshold sits on the half-covered level, so the glyph keeps its size")
    fun sizeIsPreserved() {
        // A bar one font pixel tall: the ink box must stay 5x1 font pixels wide, which means
        // the last covered texel column of the padding is the one right on the boundary.
        val bar = PixelFont.coverageOf(bits(".....", "11111", ".....", ".....", ".....", ".....", "....."))
        val middleRow = (1 + 1) * 4 + 2 // ink row 1, its vertical centre
        assertEquals(1f, at(bar, 4, middleRow), 1e-3f, "the first ink texel of a stroke must be lit")
        assertEquals(0f, at(bar, 3, middleRow), "the stroke must not have grown into the padding")
        assertEquals(1f, at(bar, 23, middleRow), 1e-3f, "the last ink texel of a stroke must be lit")
        assertEquals(0f, at(bar, 24, middleRow), "the stroke must not have grown to the right either")
    }

    @Test
    @DisplayName("every glyph of the table bakes with a solid core and empty padding")
    fun wholeTableBakes() {
        for (char in PixelFont.supportedChars) {
            val bits = PixelFont.bitsOf(char) ?: continue
            val field = PixelFont.coverageOf(bits)
            for (texelX in 0 until width) {
                assertEquals(0f, at(field, texelX, 0), "top row of '$char'")
                assertEquals(0f, at(field, texelX, height - 1), "bottom row of '$char'")
            }
            for (texelY in 0 until height) {
                assertEquals(0f, at(field, 0, texelY), "left column of '$char'")
                assertEquals(0f, at(field, width - 1, texelY), "right column of '$char'")
            }
            for (row in 0 until 7) {
                for (column in 0 until 5) {
                    if (bits[row * 5 + column] != '1') continue
                    // The centre of an ink pixel is two texels from every edge of its own
                    // cell, which is far enough that no rounding may reach it.
                    val centre = at(field, (1 + column) * 4 + 2, (1 + row) * 4 + 2)
                    assertTrue(centre > 0.9f, "'$char' pixel ($column, $row) is only $centre")
                }
            }
        }
    }

    @Test
    @DisplayName("supersampling and metrics: the bake did not move the 5x7 grid")
    fun metricsAreUntouched() {
        val font = PixelFont()
        // The advance and the em box are what every layout in the game measures against.
        assertEquals(6f * 4, font.width("САНС", 1f), 1e-4f)
        assertEquals(7f, font.height(1f), 1e-4f)
        assertEquals(1f, font.fitPixel("АБВ", 18f, 1f), 1e-4f)
        assertEquals(0.5f, font.fitPixel("АБВ", 9f, 1f), 1e-4f)
        font.dispose()
    }
}
