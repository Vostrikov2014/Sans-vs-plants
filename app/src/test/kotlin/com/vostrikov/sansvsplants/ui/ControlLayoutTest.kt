package com.vostrikov.sansvsplants.ui

import com.vostrikov.sansvsplants.core.ViewLayout
import com.vostrikov.sansvsplants.render.PixelFont
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.max
import kotlin.math.min

/**
 * The board and the button column divide one fixed width, so the division is only worth making
 * once the column is still usable after the board has taken space back. These are the properties
 * that make it usable, measured on every screen the game is played on instead of judged from a
 * screenshot: a plate stays on its panel, stays big enough for a thumb, keeps a seam from its
 * neighbours, cannot have a deliberate press stolen, never reaches onto the stick, and starts
 * below the text the HUD draws over the same column.
 */
class ControlLayoutTest {

    /** 2:1 is the neutral fallback, 2.22:1 the common phone, 2.33:1 the tall one. */
    private val widths = floatArrayOf(480f, 500f, 520f, 533.3f, 560f)

    private class Board(val width: Float) {
        private val controls = TouchControls().apply { resize(width, ViewLayout.REFERENCE_HEIGHT) }
        val plates = controls.platesForTest()
        val columnLeft = width * ViewLayout.CONTROLS_LEFT
        val stickRight = width * ViewLayout.ARENA_RIGHT

        fun describe(p: TouchControls.Plate) =
            "${p.name} on ${width}: x ${p.rect.x}..${p.rect.right}, y ${p.rect.y}..${p.rect.bottom}"
    }

    private fun boards() = widths.map { Board(it) }

    @Test
    @DisplayName("the field, the plant band and the panel keep their order")
    fun geometryIsOrdered() {
        assertTrue(
            ViewLayout.ARENA_LEFT < ViewLayout.PLAYER_START_X &&
                ViewLayout.PLAYER_START_X < ViewLayout.ENEMY_BAND_LEFT &&
                ViewLayout.ENEMY_BAND_LEFT < ViewLayout.ENEMY_BAND_RIGHT &&
                ViewLayout.ENEMY_BAND_RIGHT < ViewLayout.ARENA_RIGHT &&
                ViewLayout.ARENA_RIGHT < ViewLayout.CONTROLS_LEFT,
            "the band the plants hold must sit inside the board, and the board must end before the panel",
        )
        // The board took its space from the panel and is still the wider of the two by far.
        assertTrue(
            ViewLayout.ARENA_RIGHT - ViewLayout.ARENA_LEFT > 0.68f,
            "the board must be most of the screen",
        )
    }

    @Test
    @DisplayName("every plate sits on the panel, inside its own edges")
    fun platesStayOnThePanel() {
        for (board in boards()) {
            for (p in board.plates) {
                assertTrue(p.rect.x >= board.columnLeft + 1f, "left of the panel: ${board.describe(p)}")
                assertTrue(p.rect.right <= board.width - 1f, "off the right edge: ${board.describe(p)}")
                assertTrue(p.rect.y >= 1f, "off the top: ${board.describe(p)}")
                assertTrue(p.rect.bottom <= ViewLayout.REFERENCE_HEIGHT - 1f, "off the bottom: ${board.describe(p)}")
            }
        }
    }

    @Test
    @DisplayName("no plate is smaller than a thumb, and its caption still fits inside it")
    fun platesKeepTheirSize() {
        val captions = mapOf(
            "jump" to Loc.BTN_JUMP,
            "strike" to Loc.BTN_STRIKE,
            "dodge" to Loc.BTN_DODGE,
            "throw" to Loc.BTN_THROW,
            "blaster" to Loc.BTN_BLASTER,
            "mode" to Loc.BTN_MODE,
        )
        for (board in boards()) {
            val jump = board.plates.first { it.name == "jump" }
            for (p in board.plates) {
                assertTrue(
                    p.rect.width >= MIN_PLATE,
                    "${p.name} is ${p.rect.width} across, below the $MIN_PLATE floor",
                )
                assertTrue(p.rect.width <= jump.rect.width, "${p.name} is bigger than the jump plate")
                // The caption is drawn across the middle of the plate at the button text scale, so
                // its ink must not escape the ring that frames the plate. The advance of a glyph is
                // one pixel wider than the glyph itself, so the last letter contributes only its own
                // width, and the ring is drawn two units outside the stored square.
                val text = captions.getValue(p.name)
                val ink = (text.length - 1) * (PixelFont.GLYPH_WIDTH + 1) * BUTTON_PIXEL +
                    PixelFont.GLYPH_WIDTH * BUTTON_PIXEL
                assertTrue(
                    ink <= p.rect.width + RING_PAD * 2f,
                    "${p.name} is ${p.rect.width} across but «$text» needs $ink at the button text scale",
                )
            }
        }
    }

    @Test
    @DisplayName("plates keep a seam between themselves")
    fun platesDoNotOverlap() {
        forEachPair { board, a, b ->
            // Two squares are apart as soon as one axis has a gap; the other axis may overlap.
            val gapX = max(a.rect.x, b.rect.x) - min(a.rect.right, b.rect.right)
            val gapY = max(a.rect.y, b.rect.y) - min(a.rect.bottom, b.rect.bottom)
            assertTrue(
                max(gapX, gapY) >= SEAM,
                "${a.name} and ${b.name} touch on ${board.width}: " +
                    board.describe(a) + " vs " + board.describe(b),
            )
        }
    }

    @Test
    @DisplayName("a press in the middle of a plate is never stolen by its neighbour")
    fun hitZonesDoNotEatEachOther() {
        forEachPair { board, a, b ->
            // The hit zone is the plate plus the finger margin. Neighbours may overlap out at
            // their edges - that is what the margin is for - but neither centre may fall inside
            // the other's zone, or the button the player aims at would not be the one he gets.
            assertTrue(
                !a.hit.contains(b.centerX, b.centerY),
                "${b.name} centre is inside the ${a.name} hit zone on ${board.width}",
            )
            assertTrue(
                !b.hit.contains(a.centerX, a.centerY),
                "${a.name} centre is inside the ${b.name} hit zone on ${board.width}",
            )
        }
    }

    @Test
    @DisplayName("the stick owns the whole board, the buttons never reach onto it")
    fun buttonsStayOffTheStick() {
        for (board in boards()) {
            for (p in board.plates) {
                // A touch left of the panel edge is the stick, so a hit zone that crossed
                // ARENA_RIGHT would answer a swipe near the right of the meadow with a button
                // press instead of a step.
                assertTrue(
                    p.hit.x >= board.stickRight + STICK_CLEAR,
                    "${p.name} hit zone reaches onto the board on ${board.width}: zone starts at " +
                        "${p.hit.x}, the board ends at ${board.stickRight}",
                )
            }
        }
    }

    @Test
    @DisplayName("the ladder starts below the score block the HUD draws over the same column")
    fun platesStayBelowTheHud() {
        for (board in boards()) {
            for (p in board.plates) {
                // The score, record, combo and damage lines are right-aligned over the top of the
                // panel, so the plates have to begin under them - otherwise the last-breath number
                // lands on a ring.
                assertTrue(
                    p.rect.y - RING_PAD >= HUD_BLOCK_BOTTOM,
                    "${p.name} is drawn under the HUD score block on ${board.width}: plate starts at " +
                        "${p.rect.y}, the block ends at $HUD_BLOCK_BOTTOM",
                )
            }
        }
    }

    private fun forEachPair(body: (Board, TouchControls.Plate, TouchControls.Plate) -> Unit) {
        for (board in boards()) {
            for (i in board.plates.indices) {
                for (j in i + 1 until board.plates.size) {
                    body(board, board.plates[i], board.plates[j])
                }
            }
        }
    }

    private companion object {
        /** 40 logical units: 180 physical pixels on a 2400x1080 phone, about 11 mm. */
        const val MIN_PLATE = 40f

        /** The clear space demanded between two plates. */
        const val SEAM = 2f

        /** How much of the board must stay free of any hit zone. */
        const val STICK_CLEAR = 4f

        /** The text scale the button captions are drawn at. */
        const val BUTTON_PIXEL = 1.4f

        /** How far the ring of a plate is drawn outside the square the plate is stored in. */
        const val RING_PAD = 2f

        /**
         * The bottom of the text block `Hud` right-aligns over the top of the column: its lowest
         * line is drawn at y 44, is seven font units tall, and adds a one unit drop shadow.
         */
        const val HUD_BLOCK_BOTTOM = 52f
    }
}
