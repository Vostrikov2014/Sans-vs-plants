package com.vostrikov.sansvsplants.ui

import com.vostrikov.sansvsplants.core.BattleInput
import com.vostrikov.sansvsplants.core.ViewLayout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The jump belongs to its plate alone. The stick used to answer a push upwards with the
 * same request, which turned any long swipe across the board into an unintended hop - so
 * these tests pin the touch layer to the button and keep the stick a walking control.
 */
class TouchControlsTest {

    private val width = ViewLayout.DEFAULT_WIDTH
    private val height = ViewLayout.REFERENCE_HEIGHT

    private fun newControls(): TouchControls = TouchControls().apply { resize(width, height) }

    @Test
    @DisplayName("a stick dragged hard upwards moves but never jumps")
    fun stickUpDoesNotJump() {
        val controls = newControls()
        // Anywhere on the board is the stick; y is down here, so a smaller y is a push up,
        // well past the deflection that used to be read as a jump.
        controls.touchDown(0, width * 0.3f, height * 0.6f)
        controls.touchDragged(0, width * 0.3f, height * 0.6f - 20f)

        val input = BattleInput()
        controls.applyTo(input)

        assertFalse(input.wantJump, "the stick must not ask for a jump")
        assertFalse(input.jumpHeld, "an upward swipe must not keep a rise alive either")
    }

    @Test
    @DisplayName("the keyboard axis only walks, it cannot jump")
    fun keyboardAxisDoesNotJump() {
        val controls = newControls()
        val input = BattleInput()
        // Only the horizontal axis is handed over any more, so no key held down alone can
        // launch him off the grass.
        controls.setKeyboardAxis(1f)
        controls.applyTo(input)

        assertEquals(1f, input.moveX, 1e-4f)
        assertFalse(input.wantJump)
        assertFalse(input.jumpHeld)
    }

    @Test
    @DisplayName("the jump plate asks for the hop and holds the rise until it is released")
    fun jumpPlateDrivesTheRise() {
        val controls = newControls()
        // The centre of the biggest plate of the column, read from the layout itself rather than
        // recomputed here, so the two cannot drift apart.
        val jump = controls.platesForTest().first { it.name == "jump" }

        controls.touchDown(1, jump.centerX, jump.centerY)
        val pressed = BattleInput()
        controls.applyTo(pressed)
        assertTrue(pressed.wantJump, "the plate is the only touch way to jump")
        assertTrue(pressed.jumpHeld, "while it is held the rise must not be cut short")

        controls.touchUp(1)
        val released = BattleInput()
        controls.applyTo(released)
        assertFalse(released.jumpHeld, "lifting the finger must clip the jump into a hop")

        controls.consumeTaps()
        val idle = BattleInput()
        controls.applyTo(idle)
        assertFalse(idle.wantJump, "a tap must not keep asking for jumps after it ended")
    }
}
