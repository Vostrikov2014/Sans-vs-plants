package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Input
import com.badlogic.gdx.InputProcessor
import com.badlogic.gdx.Screen
import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.core.Progress
import com.vostrikov.sansvsplants.core.ViewLayout
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.ArtAtlas
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.ui.UiRect
import kotlin.math.roundToInt

/**
 * Shared plumbing for every screen: the reference-space viewport, the batch and
 * fonts owned by the game, and a tiny button model so menus do not repeat
 * hit-testing code, and the input processor registration.
 *
 * libGDX screens are not input processors on their own, so each screen installs
 * itself in [show]; every callback below runs on the GL thread, right before the
 * [render] of the same frame.
 *
 * The viewport keeps the logical height at [ViewLayout.REFERENCE_HEIGHT] and derives
 * the width from the real aspect ratio: the game is landscape, so a 20:9 phone gets a
 * wider battlefield than a 16:9 one while the HUD and the buttons stay where they are.
 */
abstract class BaseScreen(protected val game: SansGame) : Screen, InputProcessor {

    protected val atlas: ArtAtlas get() = game.atlas
    protected val font: PixelFont get() = game.font
    protected val audio: AudioEngine get() = game.audio
    protected val progress: Progress get() = game.progress
    protected val batch: SpriteBatch get() = game.batch

    var viewWidth: Float = ViewLayout.DEFAULT_WIDTH
        private set
    var viewHeight: Float = ViewLayout.REFERENCE_HEIGHT
        private set

    protected var time = 0f

    /** Menu buttons; subclasses fill this and repaint them from state. */
    protected class Button(
        val rect: UiRect,
        var label: String,
        var enabled: Boolean = true,
        val align: PixelFont.Align = PixelFont.Align.CENTER,
        val pixel: Float = 2.1f,
        val action: () -> Unit,
    )

    protected val buttons = ArrayList<Button>(6)
    private var pressedButton: Button? = null

    protected open fun onResize() = Unit

    final override fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        viewHeight = ViewLayout.REFERENCE_HEIGHT
        viewWidth = (ViewLayout.REFERENCE_HEIGHT * width.toFloat() / height.toFloat()).roundToInt().toFloat()
        onResize()
    }

    /** Converts a raw screen coordinate into reference pixels. */
    protected fun toLogicalX(screenX: Int): Float = screenX / Gdx.graphics.width.toFloat() * viewWidth
    protected fun toLogicalY(screenY: Int): Float = screenY / Gdx.graphics.height.toFloat() * viewHeight

    /** Draws a menu button: soft plate, border, label, press feedback. */
    protected fun drawButton(button: Button, tint: Color = COLOR_BUTTON) {
        val b = batch
        val pressed = pressedButton === button && button.enabled
        color.set(if (button.enabled) tint else COLOR_DISABLED)
        color.a = if (pressed) 0.55f else 0.28f
        b.color = color
        b.draw(atlas.region(Art.PIXEL), button.rect.x, button.rect.y, button.rect.width, button.rect.height)

        color.set(if (button.enabled) COLOR_TEXT else COLOR_DISABLED)
        color.a = if (pressed) 0.55f else 0.85f
        b.color = color
        drawBorder(button.rect, color)

        color.set(if (button.enabled) COLOR_TEXT else COLOR_DISABLED)
        if (pressed) color.mul(1.25f)
        b.color = color
        font.draw(
            b,
            button.label,
            if (button.align == PixelFont.Align.CENTER) button.rect.centerX else if (button.align == PixelFont.Align.RIGHT) button.rect.right - 8f else button.rect.x + 8f,
            button.rect.centerY - font.height(button.pixel) * 0.5f,
            button.pixel,
            color,
            button.align,
            shadow = 1f,
        )
        b.color = Color.WHITE
    }

    protected fun drawBorder(rect: UiRect, color: Color) {
        val b = batch
        b.color = color
        b.draw(atlas.region(Art.PIXEL), rect.x, rect.y, rect.width, 1.5f)
        b.draw(atlas.region(Art.PIXEL), rect.x, rect.bottom - 1.5f, rect.width, 1.5f)
        b.draw(atlas.region(Art.PIXEL), rect.x, rect.y, 1.5f, rect.height)
        b.draw(atlas.region(Art.PIXEL), rect.right - 1.5f, rect.y, 1.5f, rect.height)
        b.color = Color.WHITE
    }

    protected val color = Color(1f, 1f, 1f, 1f)

    override fun show() {
        Gdx.input.inputProcessor = this
        resize(Gdx.graphics.width, Gdx.graphics.height)
    }

    override fun hide() {
        // Release whatever the finger was holding so it is not still pressed when
        // the player comes back to this screen.
        buttonsReleased()
    }

    /** Hook for subclasses that track press state (the battle stick and buttons). */
    protected open fun buttonsReleased() {
        pressedButton = null
    }

    override fun pause() = Unit
    override fun resume() = Unit

    override fun keyDown(keycode: Int): Boolean {
        if (keycode == Input.Keys.BACK || keycode == Input.Keys.ESCAPE) {
            onBack()
            return true
        }
        if (keycode == Input.Keys.ENTER || keycode == Input.Keys.SPACE) {
            val primary = buttons.firstOrNull { it.enabled }
            if (primary != null) {
                audio.playSfx(AudioEngine.Sfx.UI_SELECT)
                primary.action()
                return true
            }
        }
        return false
    }

    /** Default: BACK leaves a menu screen. Battle overrides it to pause. */
    protected open fun onBack() {
        audio.playSfx(AudioEngine.Sfx.UI_BACK)
    }

    override fun keyUp(keycode: Int) = false
    override fun keyTyped(character: Char) = false

    override fun touchDown(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        val x = toLogicalX(screenX)
        val y = toLogicalY(screenY)
        pressedButton = buttons.firstOrNull { it.enabled && it.rect.contains(x, y) }
        if (pressedButton != null) audio.playSfx(AudioEngine.Sfx.UI_MOVE)
        return true
    }

    override fun touchUp(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        val pressed = pressedButton
        pressedButton = null
        if (pressed == null) return false
        val x = toLogicalX(screenX)
        val y = toLogicalY(screenY)
        if (pressed.rect.contains(x, y)) {
            audio.playSfx(AudioEngine.Sfx.UI_SELECT)
            pressed.action()
        }
        return true
    }

    override fun touchDragged(screenX: Int, screenY: Int, pointer: Int) = false

    override fun touchCancelled(screenX: Int, screenY: Int, pointer: Int, button: Int): Boolean {
        pressedButton = null
        return false
    }

    override fun mouseMoved(screenX: Int, screenY: Int) = false
    override fun scrolled(amountX: Float, amountY: Float) = false

    override fun dispose() = Unit

    companion object {
        val COLOR_TEXT = Color(0.95f, 0.97f, 1f, 1f)
        val COLOR_DIM = Color(0.6f, 0.66f, 0.8f, 1f)
        val COLOR_BUTTON = Color(0.16f, 0.34f, 0.66f, 1f)
        val COLOR_DISABLED = Color(0.3f, 0.33f, 0.42f, 1f)
        val COLOR_GOLD = Palette.PETAL
        val COLOR_BLUE = Palette.CYAN
    }
}
