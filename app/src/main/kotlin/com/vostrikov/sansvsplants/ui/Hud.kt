package com.vostrikov.sansvsplants.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.core.BattleSim
import com.vostrikov.sansvsplants.core.CombatMode
import com.vostrikov.sansvsplants.core.RunState
import com.vostrikov.sansvsplants.core.ViewLayout
import com.vostrikov.sansvsplants.core.WaveDirector
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.ArtAtlas
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import kotlin.math.sin

/**
 * Everything that is information rather than the world itself: soul, attention
 * points, score, wave label, boss bar, centre toasts, pause button.
 *
 * The HUD is drawn in the same y-down reference space as the battle, so it scales
 * with the board and never needs a second camera. In landscape the logical height
 * is fixed, so the readouts live in a strip above the board and the numbers are
 * set smaller than they were when the board was tall.
 *
 * Every word comes from [Loc]; where a caption could outgrow its slot in Russian,
 * [PixelFont.fitPixel] shrinks the glyphs instead of letting the text collide.
 */
class Hud(private val atlas: ArtAtlas, private val font: PixelFont) {

    private class Toast(var text: String, val color: Color, var age: Float, val life: Float, val big: Boolean)

    private val toasts = ArrayList<Toast>(4)
    private val pauseRect = UiRect(0f, 0f, 22f, 22f)

    private var viewWidth = ViewLayout.DEFAULT_WIDTH
    private var viewHeight = ViewLayout.REFERENCE_HEIGHT
    private var time = 0f

    /** Set by the battle screen so the label and the score stay in sync. */
    var bestScore: Long = 0L

    private val tint = Color(1f, 1f, 1f, 1f)

    fun resize(width: Float, height: Float) {
        viewWidth = width
        viewHeight = height
        // Top-right corner: above the button column, which only starts lower down.
        pauseRect.set(width - 30f, 6f, 22f, 22f)
    }

    fun pauseButton(): UiRect = pauseRect

    fun toast(text: String, color: Color, duration: Float = 1.5f, big: Boolean = false) {
        // A newer message replaces an older one instead of stacking into noise.
        if (toasts.isNotEmpty() && toasts.last().age < duration * 0.55f) {
            toasts[toasts.size - 1] = Toast(text, Color(color), 0f, duration, big)
        } else {
            if (toasts.size >= 3) toasts.removeAt(0)
            toasts.add(Toast(text, Color(color), 0f, duration, big))
        }
    }

    fun update(dt: Float) {
        time += dt
        val iterator = toasts.iterator()
        while (iterator.hasNext()) {
            val toast = iterator.next()
            toast.age += dt
            if (toast.age >= toast.life) iterator.remove()
        }
    }

    fun draw(batch: SpriteBatch, sim: BattleSim) {
        drawSoul(batch, sim)
        drawAttention(batch, sim)
        drawScore(batch, sim)
        drawWaveLabel(batch, sim)
        drawBossBar(batch, sim)
        drawPauseButton(batch)
        drawToasts(batch)
        drawBreakHint(batch, sim)
        batch.color = Color.WHITE
    }

    // --- soul / lives --------------------------------------------------------

    /**
     * One pip per heart the run starts with. The last one is drawn as the last breath rather
     * than as a loss: standing on it is the power-up, and it is also what a dropped heart can
     * take back. The bank itself has no ceiling and the row has no room for a fourth pip (the
     * gauge owns that space), so whatever was collected beyond the start is a number on the
     * caption line - which is also the honest reading: three lit pips mean three hearts, not
     * three and four more.
     */
    private fun drawSoul(batch: SpriteBatch, sim: BattleSim) {
        val player = sim.player
        val slots = sim.cfg.startingHearts
        val remaining = player.hearts.coerceIn(0, slots)
        var x = SOUL_LEFT
        val y = 6f
        for (index in 0 until slots) {
            val region = atlas.region(if (index < remaining) Art.HEART else Art.HEART_EMPTY)
            tint.set(if (index < remaining) Palette.RED else COLOR_HEART_SPENT)
            if (index == remaining && player.lastBreath) {
                // The emptied pip still glows: that is the power-up, not a loss.
                tint.set(COLOR_LAST_BREATH)
                tint.a = 0.55f + 0.45f * sin(time * 6f)
            }
            val pulse = if (index == remaining - 1 && remaining == 1) 1f + sin(time * 9f) * 0.08f else 1f
            val width = region.regionWidth * 1.15f * pulse
            val height = region.regionHeight * 1.15f * pulse
            batch.color = tint
            batch.draw(region, x, y + (region.regionHeight * 1.15f - height) * 0.5f, width, height)
            x += width + 3f
        }
        val banked = player.hearts > slots
        val caption = when {
            banked -> Loc.heartsTotal(player.hearts)
            player.lastBreath -> Loc.HUD_SOUL_LAST_BREATH
            else -> Loc.HUD_SOUL
        }
        // Only the banked form has to earn its width: the total is longer than either word
        // alone, and it stops where the attention gauge begins.
        val pixel = if (banked) font.fitPixel(caption, SOUL_CAPTION_WIDTH, 1.0f) else 1.0f
        tint.set(if (banked) COLOR_HEART_BANKED else COLOR_TEXT_DIM)
        batch.color = tint
        font.draw(batch, caption, SOUL_LEFT, y + 16f, pixel, tint)
    }

    // --- attention points ---------------------------------------------------

    private fun drawAttention(batch: SpriteBatch, sim: BattleSim) {
        val player = sim.player
        val blue = player.mode == CombatMode.BLUE
        // Beside the soul pips rather than under them: the strip above the board is
        // the only HUD space a landscape screen has. Three hearts need more room than two
        // did, so the gauge starts where the third pip ends.
        val barWidth = 72f
        val x = 58f
        val y = 7f
        val fraction = (player.attention / sim.cfg.maxAttention).coerceIn(0f, 1f)

        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), x, y, barWidth, 7f)
        tint.set(if (blue) COLOR_AP_BLUE else COLOR_AP_WHITE)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), x + 1f, y + 1f, (barWidth - 2f) * fraction, 5f)

        // The threshold where the blue form becomes available.
        val threshold = sim.cfg.modeEnterCost / sim.cfg.maxAttention
        batch.color = COLOR_AP_MARK
        batch.draw(atlas.region(Art.PIXEL), x + barWidth * threshold, y - 1f, 1f, 9f)

        val ready = player.canEnterBlueMode || blue
        val label = when {
            blue -> Loc.HUD_BLUE
            ready -> Loc.HUD_MODE_READY
            else -> Loc.HUD_ATTENTION
        }
        tint.set(if (ready) COLOR_AP_LABEL else COLOR_TEXT_DIM)
        if (ready && !blue) tint.a = 0.6f + 0.4f * sin(time * 8f)
        batch.color = tint
        // The caption runs from the gauge to the score column on the right: it shrinks
        // on a narrow screen rather than sliding under the numbers.
        val labelPixel = font.fitPixel(label, viewWidth - 38f - x - 6f, 1.0f)
        font.draw(batch, label, x, y + 10f, labelPixel, tint)
    }

    // --- score / combo ------------------------------------------------------

    private fun drawScore(batch: SpriteBatch, sim: BattleSim) {
        val right = viewWidth - 38f
        batch.color = COLOR_TEXT
        font.draw(batch, formatScore(sim.score), right, 6f, 1.5f, COLOR_TEXT, PixelFont.Align.RIGHT, shadow = 1f)
        batch.color = COLOR_TEXT_DIM
        font.draw(batch, Loc.HUD_BEST + formatScore(maxOf(bestScore, sim.score)), right, 20f, 1.0f, COLOR_TEXT_DIM, PixelFont.Align.RIGHT)

        if (sim.combo > 1) {
            val flash = (sin(time * 12f) + 1f) * 0.5f
            tint.set(COLOR_COMBO)
            tint.a = 0.65f + 0.35f * flash
            batch.color = tint
            font.draw(
                batch,
                Loc.HUD_COMBO + sim.combo,
                right,
                32f,
                1.1f + flash * 0.15f,
                tint,
                PixelFont.Align.RIGHT,
                shadow = 1f,
            )
        }
        if (sim.player.lastBreath && sim.player.alive) {
            tint.set(COLOR_LAST_BREATH)
            tint.a = 0.5f + 0.5f * sin(time * 5f)
            batch.color = tint
            font.draw(batch, Loc.HUD_DAMAGE + formatMultiplier(sim.player.damageMultiplier()), right, 44f, 1.0f, tint, PixelFont.Align.RIGHT)
        }
    }

    private fun formatMultiplier(value: Float): String {
        val hundredths = MathUtils.round(value * 100f).toInt()
        return (hundredths / 100).toString() + "." + (hundredths % 100).toString().padStart(2, '0')
    }

    private fun formatScore(value: Long): String {
        val text = value.toString()
        if (text.length <= 3) return text
        val builder = StringBuilder()
        val remainder = text.length % 3
        for (index in text.indices) {
            if (index > 0 && (index - remainder) % 3 == 0) builder.append('\'')
            builder.append(text[index])
        }
        return builder.toString()
    }

    // --- wave ---------------------------------------------------------------

    private fun drawWaveLabel(batch: SpriteBatch, sim: BattleSim) {
        val king = sim.enemies().firstOrNull { it.isBoss && it.alive }
        val label = when {
            king != null -> Loc.kingName(king.kind)
            sim.endless -> Loc.HUD_ENDLESS + sim.wave
            sim.wave >= WaveDirector.FINAL_WAVE -> Loc.HUD_FINAL_WAVE
            else -> Loc.HUD_WAVE + sim.wave + "/" + WaveDirector.FINAL_WAVE
        }
        tint.set(if (king != null) COLOR_BOSS_TEXT else COLOR_TEXT)
        if (king != null) tint.a = 0.7f + 0.3f * sin(time * 7f)
        batch.color = tint
        val pixel = if (king != null) 1.5f else 1.2f
        font.draw(batch, label, boardCenterX(), 6f, pixel, tint, PixelFont.Align.CENTER, shadow = 1f)
    }

    /** Middle of the playable board, away from the button column on the right. */
    private fun boardCenterX(): Float =
        viewWidth * (ViewLayout.ARENA_LEFT + ViewLayout.ARENA_RIGHT) * 0.5f

    private fun drawBossBar(batch: SpriteBatch, sim: BattleSim) {
        val boss = sim.enemies().firstOrNull { it.isBoss && it.alive && !it.dying } ?: return
        val arena = sim.arena
        val width = arena.width * 0.62f
        val x = arena.left
        // Sits in the gap between the HUD strip and the board, never over a plant.
        val y = viewHeight * ViewLayout.ARENA_TOP - 11f
        val enraged = boss.phase >= 1
        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), x - 2f, y - 2f, width + 4f, 9f)
        val fraction = boss.hpFraction()
        tint.set(if (enraged) COLOR_BOSS_BAR_ENRAGED else COLOR_BOSS_BAR)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), x, y, width * fraction, 5f)
        batch.color = if (enraged) COLOR_BOSS_TEXT else COLOR_TEXT_DIM
        font.draw(
            batch,
            if (enraged) Loc.HUD_ENRAGED else Loc.kingName(boss.kind),
            x + width + 12f,
            y - 1f,
            1.0f,
            batch.color,
        )
    }

    // --- pause --------------------------------------------------------------

    private fun drawPauseButton(batch: SpriteBatch) {
        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), pauseRect.x, pauseRect.y, pauseRect.width, pauseRect.height)
        batch.color = COLOR_TEXT
        val barHeight = pauseRect.height - 8f
        batch.draw(
            atlas.region(Art.PIXEL),
            pauseRect.x + 6f, pauseRect.y + 4f, 3f, barHeight,
        )
        batch.draw(
            atlas.region(Art.PIXEL),
            pauseRect.x + 13f, pauseRect.y + 4f, 3f, barHeight,
        )
    }

    // --- toasts -------------------------------------------------------------

    private fun drawToasts(batch: SpriteBatch) {
        if (toasts.isEmpty()) return
        val centerX = boardCenterX()
        var y = viewHeight * 0.32f
        for (toast in toasts) {
            val progress = toast.age / toast.life
            val alpha = when {
                progress < 0.12f -> progress / 0.12f
                progress > 0.75f -> (1f - progress) / 0.25f
                else -> 1f
            }
            val rise = (1f - (toast.age * 5f).coerceAtMost(1f)) * 8f
            tint.set(toast.color)
            tint.a = alpha.coerceIn(0f, 1f)
            batch.color = tint
            val pixel = (if (toast.big) 1.9f else 1.4f) + (1f - alpha) * 0.2f
            font.draw(batch, toast.text, centerX, y + rise, pixel, tint, PixelFont.Align.CENTER, shadow = 1f, alpha = alpha)
            y += font.height(pixel) + 6f
        }
    }

    private fun drawBreakHint(batch: SpriteBatch, sim: BattleSim) {
        if (sim.state != RunState.BREAK) return
        tint.set(COLOR_TEXT)
        tint.a = 0.6f + 0.4f * sin(time * 6f)
        batch.color = tint
        font.draw(
            batch,
            Loc.HUD_NEXT_WAVE,
            sim.arena.centerX,
            sim.arena.centerY - 6f,
            1.5f,
            tint,
            PixelFont.Align.CENTER,
            shadow = 1f,
        )
    }

    fun reset() {
        toasts.clear()
        time = 0f
    }

    companion object {
        private val COLOR_TEXT = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_TEXT_DIM = Color(0.62f, 0.68f, 0.82f, 1f)
        private val COLOR_HEART_SPENT = Color(0.28f, 0.1f, 0.14f, 1f)
        /** The hearts the row cannot show are written in the color of the hearts themselves. */
        private val COLOR_HEART_BANKED = Color(1f, 0.62f, 0.66f, 1f)
        private val COLOR_LAST_BREATH = Color(0.55f, 0.9f, 1f, 1f)
        private val COLOR_BAR_BACK = Color(0.05f, 0.05f, 0.1f, 0.9f)
        private val COLOR_AP_WHITE = Color(0.9f, 0.93f, 1f, 1f)
        private val COLOR_AP_BLUE = Color(0.4f, 0.8f, 1f, 1f)
        private val COLOR_AP_MARK = Color(1f, 0.85f, 0.35f, 0.9f)
        private val COLOR_AP_LABEL = Color(0.55f, 0.9f, 1f, 1f)
        private val COLOR_COMBO = Color(1f, 0.85f, 0.35f, 1f)
        private val COLOR_BOSS_TEXT = Color(1f, 0.55f, 0.6f, 1f)
        private val COLOR_BOSS_BAR = Color(1f, 0.82f, 0.35f, 1f)
        private val COLOR_BOSS_BAR_ENRAGED = Color(1f, 0.35f, 0.45f, 1f)

        /** Where the pip row and its caption start; the caption never reaches the gauge at 58. */
        private const val SOUL_LEFT = 8f
        private const val SOUL_CAPTION_WIDTH = 46f
    }
}
