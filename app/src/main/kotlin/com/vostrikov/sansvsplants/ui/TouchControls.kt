package com.vostrikov.sansvsplants.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.vostrikov.sansvsplants.core.BattleInput
import com.vostrikov.sansvsplants.core.BattleSim
import com.vostrikov.sansvsplants.core.CombatMode
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.ArtAtlas
import com.vostrikov.sansvsplants.render.PixelFont
import kotlin.math.hypot

/**
 * Thumb controls for a phone held in one hand's reach: a relative stick anywhere
 * in the lower-left, three action buttons in the lower-right.
 *
 * "Relative" is deliberate: the stick appears under the finger wherever the
 * player lands, so the thumb never has to hunt for a fixed pad and the board
 * above stays unobscured. Movement is 1:1 with the finger because dodging a
 * telegraphed attack is a precision task.
 */
class TouchControls {

    private enum class Slot { STICK, THROW, MODE, BLASTER }

    private val pointerSlots = HashMap<Int, Slot>(4)
    private val pressed = HashMap<Slot, Boolean>()

    /** Stick state. */
    private var anchorX = 0f
    private var anchorY = 0f
    private var knobX = 0f
    private var knobY = 0f
    private var stickVisible = false
    var moveX: Float = 0f; private set
    var moveY: Float = 0f; private set

    /** One-shot requests, consumed by the battle screen each frame. */
    var tapThrow = false; private set
    var tapBlaster = false; private set
    var tapMode = false; private set

    /** Held state: throwing and firing may be held down for a steady rhythm. */
    var holdingThrow = false; private set
    var holdingBlaster = false; private set

    private val throwRect = UiRect(0f, 0f, 0f, 0f)
    private val modeRect = UiRect(0f, 0f, 0f, 0f)
    private val blasterRect = UiRect(0f, 0f, 0f, 0f)

    private var stickTop = 0f
    private var stickRight = 0f

    private val tint = Color(1f, 1f, 1f, 1f)

    fun resize(width: Float, height: Float) {
        stickTop = height * 0.56f
        stickRight = width * 0.56f

        val bottomMargin = 46f
        throwRect.set(width - 92f, height - bottomMargin - 34f, 68f, 68f)
        modeRect.set(width - 168f, height - bottomMargin - 74f, 52f, 52f)
        blasterRect.set(width - 92f, height - bottomMargin - 106f, 52f, 52f)
    }

    fun touchDown(pointer: Int, x: Float, y: Float): Boolean {
        val slot = when {
            blasterRect.inflatedBy(9f).contains(x, y) -> Slot.BLASTER
            modeRect.inflatedBy(9f).contains(x, y) -> Slot.MODE
            throwRect.inflatedBy(11f).contains(x, y) -> Slot.THROW
            x <= stickRight && y >= stickTop -> Slot.STICK
            else -> null
        } ?: return false

        pointerSlots[pointer] = slot
        pressed[slot] = true
        when (slot) {
            Slot.STICK -> {
                anchorX = x
                anchorY = y
                knobX = x
                knobY = y
                stickVisible = true
            }
            Slot.THROW -> {
                tapThrow = true
                holdingThrow = true
            }
            Slot.BLASTER -> {
                tapBlaster = true
                holdingBlaster = true
            }
            Slot.MODE -> tapMode = true
        }
        return true
    }

    fun touchDragged(pointer: Int, x: Float, y: Float) {
        if (pointerSlots[pointer] != Slot.STICK) return
        var dx = x - anchorX
        var dy = y - anchorY
        val distance = hypot(dx, dy)
        // Sticky re-centring: a long swipe keeps giving full deflection instead
        // of saturating, so small hands can still dodge fast.
        if (distance > STICK_RANGE * 1.9f) {
            anchorX = x - (dx / distance) * STICK_RANGE * 0.55f
            anchorY = y - (dy / distance) * STICK_RANGE * 0.55f
            dx = x - anchorX
            dy = y - anchorY
        }
        moveX = (dx / STICK_RANGE).coerceIn(-1f, 1f)
        moveY = (dy / STICK_RANGE).coerceIn(-1f, 1f)
        knobX = anchorX + moveX * STICK_RANGE
        knobY = anchorY + moveY * STICK_RANGE
    }

    fun touchUp(pointer: Int) {
        val slot = pointerSlots.remove(pointer) ?: return
        pressed[slot] = false
        when (slot) {
            Slot.STICK -> {
                moveX = 0f
                moveY = 0f
                stickVisible = false
            }
            Slot.THROW -> holdingThrow = false
            Slot.BLASTER -> holdingBlaster = false
            Slot.MODE -> Unit
        }
    }

    fun touchCancelled() {
        pointerSlots.clear()
        pressed.clear()
        moveX = 0f
        moveY = 0f
        stickVisible = false
        holdingThrow = false
        holdingBlaster = false
    }

    /** Writes the current intent into the simulation input. */
    fun applyTo(input: BattleInput) {
        val stickInUse = moveX != 0f || moveY != 0f
        input.moveX = if (stickInUse) moveX else keyX
        input.moveY = if (stickInUse) moveY else keyY
        input.wantThrow = tapThrow || holdingThrow
        input.wantBlaster = tapBlaster || holdingBlaster
        input.wantModeToggle = tapMode
    }

    /** Keyboard/gamepad axis kept separate so a finger always wins. */
    private var keyX = 0f
    private var keyY = 0f

    fun setKeyboardAxis(x: Float, y: Float) {
        keyX = x.coerceIn(-1f, 1f)
        keyY = y.coerceIn(-1f, 1f)
    }

    /** Called by the screen after [applyTo] so taps last exactly one step. */
    fun consumeTaps() {
        tapThrow = false
        tapBlaster = false
        tapMode = false
    }

    fun draw(batch: SpriteBatch, atlas: ArtAtlas, font: PixelFont, sim: BattleSim) {
        if (stickVisible) {
            tint.set(COLOR_STICK)
            tint.a = 0.85f
            batch.color = tint
            val base = atlas.region(Art.RING)
            val size = STICK_RANGE * 2.4f
            batch.draw(base, anchorX - size * 0.5f, anchorY - size * 0.5f, size, size)
            tint.set(COLOR_KNOB)
            batch.color = tint
            val knob = atlas.region(Art.GLOW_WHITE)
            batch.draw(knob, knobX - 15f, knobY - 15f, 30f, 30f)
        }

        val blue = sim.player.mode == CombatMode.BLUE
        val canBlue = sim.player.canEnterBlueMode || blue
        val canBlaster = blue && sim.player.blasterCooldown <= 0f &&
            sim.player.attention >= sim.cfg.blasterAttentionCost

        drawButton(batch, atlas, font, throwRect, "BONE", COLOR_THROW, pressed = pressed[Slot.THROW] == true, enabled = sim.player.alive)
        drawButton(batch, atlas, font, modeRect, "MODE", if (blue) COLOR_MODE_ON else COLOR_MODE, pressed = pressed[Slot.MODE] == true, enabled = canBlue)
        drawButton(batch, atlas, font, blasterRect, "SKULL", COLOR_BLASTER, pressed = pressed[Slot.BLASTER] == true, enabled = canBlaster)
        batch.color = Color.WHITE
    }

    private fun drawButton(
        batch: SpriteBatch,
        atlas: ArtAtlas,
        font: PixelFont,
        rect: UiRect,
        label: String,
        color: Color,
        pressed: Boolean,
        enabled: Boolean,
    ) {
        val radius = rect.width * 0.5f
        val glow = atlas.region(Art.GLOW_WHITE)
        val ring = atlas.region(Art.RING)

        tint.set(color)
        tint.a = when {
            !enabled -> 0.18f
            pressed -> 0.62f
            else -> 0.34f
        }
        batch.color = tint
        val pad = if (pressed) -4f else 0f
        batch.draw(glow, rect.x + pad, rect.y + pad, rect.width - pad * 2f, rect.height - pad * 2f)

        tint.set(color)
        tint.a = if (enabled) 0.95f else 0.3f
        batch.color = tint
        batch.draw(ring, rect.x - 2f, rect.y - 2f, rect.width + 4f, rect.height + 4f)

        font.draw(
            batch,
            label,
            rect.centerX,
            rect.centerY - font.height(BUTTON_PIXEL) * 0.5f,
            BUTTON_PIXEL,
            if (enabled) Color.WHITE else COLOR_DISABLED_TEXT,
            PixelFont.Align.CENTER,
            shadow = 1f,
        )
        batch.color = Color.WHITE
    }

    companion object {
        private const val STICK_RANGE = 30f
        private const val BUTTON_PIXEL = 1.5f
        private val COLOR_STICK = Color(0.75f, 0.85f, 1f, 1f)
        private val COLOR_KNOB = Color(0.85f, 0.95f, 1f, 0.8f)
        private val COLOR_THROW = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_MODE = Color(0.45f, 0.85f, 1f, 1f)
        private val COLOR_MODE_ON = Color(0.45f, 0.85f, 1f, 1f)
        private val COLOR_BLASTER = Color(0.55f, 0.65f, 1f, 1f)
        private val COLOR_DISABLED_TEXT = Color(0.55f, 0.58f, 0.68f, 1f)
    }
}
