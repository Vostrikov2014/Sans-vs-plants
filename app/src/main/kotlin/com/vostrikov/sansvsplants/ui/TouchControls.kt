package com.vostrikov.sansvsplants.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.vostrikov.sansvsplants.core.BattleInput
import com.vostrikov.sansvsplants.core.BattleSim
import com.vostrikov.sansvsplants.core.CombatMode
import com.vostrikov.sansvsplants.core.ViewLayout
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.ArtAtlas
import com.vostrikov.sansvsplants.render.PixelFont
import kotlin.math.hypot

/**
 * Thumb controls for a phone held sideways: a relative stick on the board itself,
 * a dedicated button column pinned to the right edge so no button ever covers
 * a plant.
 *
 * "Relative" is deliberate: the stick appears under the finger wherever the
 * player lands, so the thumb never has to hunt for a fixed pad and the arena
 * stays readable. Movement is 1:1 with the finger because dodging a telegraphed
 * attack is a precision task.
 *
 * STRIKE is the melee swing and may be held: holding it keeps the 3-hit chain
 * going. THROW is a cooldown ability, so it only fires on the press.
 *
 * JUMP owns the biggest plate in the column and may be held: the simulation cuts a short
 * hop as soon as the finger lifts, so hold length is the jump height. Pushing the stick up
 * does the same thing, which is what makes running and jumping possible with one thumb.
 * DODGE is a cooldown burst and fires on the press only.
 *
 * The MODE button is not gated on having been hit: it lights up as soon as the
 * attention gauge can pay for the form, so the second form is the player's choice.
 */
class TouchControls {

    private enum class Slot { STICK, STRIKE, THROW, MODE, BLASTER, JUMP, DODGE }

    private val pointerSlots = HashMap<Int, Slot>(5)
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
    var tapSwing = false; private set
    var tapThrow = false; private set
    var tapBlaster = false; private set
    var tapMode = false; private set
    var tapJump = false; private set
    var tapDodge = false; private set

    /** Held state: swinging, firing and rising may be held down for a steady rhythm. */
    var holdingSwing = false; private set
    var holdingBlaster = false; private set
    var holdingJump = false; private set

    private val strikeRect = UiRect(0f, 0f, 0f, 0f)
    private val throwRect = UiRect(0f, 0f, 0f, 0f)
    private val modeRect = UiRect(0f, 0f, 0f, 0f)
    private val blasterRect = UiRect(0f, 0f, 0f, 0f)
    private val jumpRect = UiRect(0f, 0f, 0f, 0f)
    private val dodgeRect = UiRect(0f, 0f, 0f, 0f)

    private var stickRight = 0f

    private val tint = Color(1f, 1f, 1f, 1f)

    fun resize(width: Float, height: Float) {
        // The board ends where the control column begins; the stick may use all of
        // it, the buttons are stacked in the column. Its width is a fraction of the
        // screen, so the column is laid out horizontally in fractions too, while the
        // logical height is fixed and can be measured in plain units.
        stickRight = width * ViewLayout.ARENA_RIGHT
        val columnLeft = width * ViewLayout.CONTROLS_LEFT
        val column = width - columnLeft

        // Six plates have to live in a column that is 240 units tall, so they are paired:
        // the two actions used constantly (jump, strike) sit at the bottom and are the
        // biggest, the abilities sit above them in a staggered zig-zag.
        jumpRect.set(columnLeft + column * 0.25f - 31f, height - 52f - 31f, 62f, 62f)
        strikeRect.set(columnLeft + column * 0.78f - 27f, height - 44f - 27f, 54f, 54f)
        dodgeRect.set(columnLeft + column * 0.72f - 24f, height - 114f - 24f, 48f, 48f)
        throwRect.set(columnLeft + column * 0.22f - 22f, height - 128f - 22f, 44f, 44f)
        blasterRect.set(columnLeft + column * 0.60f - 21f, height - 172f - 21f, 42f, 42f)
        // The Russian captions are one letter longer than the English ones, so the
        // mode plate grew by the two units its label needs.
        modeRect.set(columnLeft + column * 0.18f - 22f, height - 186f - 22f, 44f, 44f)
    }

    fun touchDown(pointer: Int, x: Float, y: Float): Boolean {
        val slot = when {
            jumpRect.inflatedBy(8f).contains(x, y) -> Slot.JUMP
            strikeRect.inflatedBy(8f).contains(x, y) -> Slot.STRIKE
            dodgeRect.inflatedBy(9f).contains(x, y) -> Slot.DODGE
            throwRect.inflatedBy(9f).contains(x, y) -> Slot.THROW
            blasterRect.inflatedBy(9f).contains(x, y) -> Slot.BLASTER
            modeRect.inflatedBy(9f).contains(x, y) -> Slot.MODE
            x <= stickRight -> Slot.STICK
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
            Slot.STRIKE -> {
                tapSwing = true
                holdingSwing = true
            }
            Slot.THROW -> tapThrow = true
            Slot.BLASTER -> {
                tapBlaster = true
                holdingBlaster = true
            }
            Slot.MODE -> tapMode = true
            Slot.JUMP -> {
                tapJump = true
                holdingJump = true
            }
            Slot.DODGE -> tapDodge = true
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
            Slot.STRIKE -> holdingSwing = false
            Slot.THROW -> Unit
            Slot.BLASTER -> holdingBlaster = false
            Slot.MODE -> Unit
            Slot.JUMP -> holdingJump = false
            Slot.DODGE -> Unit
        }
    }

    fun touchCancelled() {
        pointerSlots.clear()
        pressed.clear()
        moveX = 0f
        moveY = 0f
        stickVisible = false
        holdingSwing = false
        holdingBlaster = false
        holdingJump = false
    }

    /** Writes the current intent into the simulation input. */
    fun applyTo(input: BattleInput) {
        val stickInUse = moveX != 0f || moveY != 0f
        input.moveX = if (stickInUse) moveX else keyX
        // There is no vertical axis to hand over any more: Sans walks on grass. Pushing the
        // stick up (y is down in this space) is read as the same request as the jump plate,
        // so a hop can be steered with one thumb.
        val stickUp = stickInUse && moveY <= JUMP_FROM_STICK
        val keyUp = keyY <= JUMP_FROM_STICK
        input.wantJump = tapJump || holdingJump || stickUp || keyUp
        // Releasing early must shorten the rise, so this stays true for as long as any of
        // the three ways of asking for a jump is still held down.
        input.jumpHeld = holdingJump || stickUp || keyUp
        input.wantDodge = tapDodge
        input.wantSwing = tapSwing || holdingSwing
        input.wantThrow = tapThrow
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
        tapSwing = false
        tapThrow = false
        tapBlaster = false
        tapMode = false
        tapJump = false
        tapDodge = false
    }

    fun draw(batch: SpriteBatch, atlas: ArtAtlas, font: PixelFont, sim: BattleSim) {
        if (stickVisible) {
            tint.set(COLOR_STICK)
            tint.a = 0.85f
            batch.color = tint
            val base = atlas.region(Art.RING)
            val size = STICK_RANGE * 2.2f
            batch.draw(base, anchorX - size * 0.5f, anchorY - size * 0.5f, size, size)
            tint.set(COLOR_KNOB)
            batch.color = tint
            val knob = atlas.region(Art.GLOW_WHITE)
            batch.draw(knob, knobX - 11f, knobY - 11f, 22f, 22f)
        }

        val p = sim.player
        val blue = p.mode == CombatMode.BLUE
        val canBlue = p.canEnterBlueMode || blue
        val canBlaster = blue && p.blasterCooldown <= 0f && p.attention >= sim.cfg.blasterAttentionCost
        val throwReady = p.canThrow()
        val swingReady = p.canSwing()

        drawButton(
            batch, atlas, font, jumpRect, Loc.BTN_JUMP, COLOR_JUMP,
            pressed = pressed[Slot.JUMP] == true, enabled = p.alive && p.canJump(),
        )
        drawButton(
            batch, atlas, font, strikeRect, Loc.BTN_STRIKE, COLOR_STRIKE,
            pressed = pressed[Slot.STRIKE] == true, enabled = p.alive && swingReady,
        )
        drawButton(
            batch, atlas, font, dodgeRect, Loc.BTN_DODGE, COLOR_DODGE,
            pressed = pressed[Slot.DODGE] == true, enabled = p.alive && p.canDodge(),
        )
        // The dodge is a cooldown burst: the remaining seconds are printed in its plate.
        if (p.alive && !p.canDodge() && p.dashCooldown > 0f) {
            drawCooldown(batch, atlas, font, dodgeRect, p.dashCooldown, sim.cfg.dashCooldown)
        }
        drawButton(
            batch, atlas, font, throwRect, Loc.BTN_THROW, COLOR_THROW,
            pressed = pressed[Slot.THROW] == true, enabled = p.alive && throwReady,
        )
        // The throw is an ability: its cooldown is printed inside the button.
        if (p.alive && !throwReady) {
            drawCooldown(batch, atlas, font, throwRect, p.throwCooldown, sim.cfg.boneThrowCooldown)
        }
        drawButton(
            batch, atlas, font, blasterRect, Loc.BTN_BLASTER, COLOR_BLASTER,
            pressed = pressed[Slot.BLASTER] == true, enabled = canBlaster,
        )
        drawButton(
            batch, atlas, font, modeRect, if (blue) Loc.BTN_MODE_EXIT else Loc.BTN_MODE,
            if (blue) COLOR_MODE_ON else COLOR_MODE,
            pressed = pressed[Slot.MODE] == true, enabled = canBlue,
        )
        batch.color = Color.WHITE
    }

    /**
     * Cooldown meter: a filling bar under the button plus the remaining seconds in
     * its place, so the ability reads as charged without a second look.
     */
    private fun drawCooldown(
        batch: SpriteBatch,
        atlas: ArtAtlas,
        font: PixelFont,
        rect: UiRect,
        remaining: Float,
        total: Float,
    ) {
        val done = 1f - (remaining / total).coerceIn(0f, 1f)
        val barWidth = rect.width
        tint.set(COLOR_COOLDOWN_BACK)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), rect.x, rect.bottom + 3f, barWidth, 4f)
        tint.set(COLOR_COOLDOWN)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), rect.x, rect.bottom + 3f, barWidth * done, 4f)

        val label = if (remaining >= 1f) remaining.toInt().toString() else "%.1f".format(remaining)
        font.draw(
            batch,
            label,
            rect.centerX,
            rect.centerY + font.height(BUTTON_PIXEL) * 0.4f,
            BUTTON_PIXEL,
            COLOR_COOLDOWN_TEXT,
            PixelFont.Align.CENTER,
            shadow = 1f,
        )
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
        private const val STICK_RANGE = 26f
        private const val BUTTON_PIXEL = 1.4f

        /** How far the stick has to be pushed up (y is down) to count as a jump request. */
        private const val JUMP_FROM_STICK = -0.6f
        private val COLOR_STICK = Color(0.75f, 0.85f, 1f, 1f)
        private val COLOR_KNOB = Color(0.85f, 0.95f, 1f, 0.8f)
        private val COLOR_STRIKE = Color(1f, 0.86f, 0.35f, 1f)
        private val COLOR_JUMP = Color(0.42f, 0.86f, 0.55f, 1f)
        private val COLOR_DODGE = Color(0.86f, 0.72f, 1f, 1f)
        private val COLOR_THROW = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_MODE = Color(0.45f, 0.85f, 1f, 1f)
        private val COLOR_MODE_ON = Color(0.45f, 0.85f, 1f, 1f)
        private val COLOR_BLASTER = Color(0.55f, 0.65f, 1f, 1f)
        private val COLOR_COOLDOWN_BACK = Color(0.05f, 0.05f, 0.1f, 0.8f)
        private val COLOR_COOLDOWN = Color(0.95f, 0.9f, 0.55f, 1f)
        private val COLOR_COOLDOWN_TEXT = Color(0.9f, 0.92f, 1f, 1f)
        private val COLOR_DISABLED_TEXT = Color(0.55f, 0.58f, 0.68f, 1f)
    }
}
