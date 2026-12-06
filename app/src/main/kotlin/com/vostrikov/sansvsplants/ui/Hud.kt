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
 * with the board and never needs a second camera.
 */
class Hud(private val atlas: ArtAtlas, private val font: PixelFont) {

    private class Toast(var text: String, val color: Color, var age: Float, val life: Float, val big: Boolean)

    private val toasts = ArrayList<Toast>(4)
    private val pauseRect = UiRect(0f, 0f, 24f, 24f)

    private var viewWidth = ViewLayout.REFERENCE_WIDTH
    private var viewHeight = 640f
    private var time = 0f

    /** Set by the battle screen so the label and the score stay in sync. */
    var bestScore: Long = 0L

    private val tint = Color(1f, 1f, 1f, 1f)

    fun resize(width: Float, height: Float) {
        viewWidth = width
        viewHeight = height
        pauseRect.set(width - 32f, 8f, 24f, 24f)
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
     * Two pips, because Sans dies on the *second* hit: the first pip is the body,
     * the second is the last breath that keeps him standing.
     */
    private fun drawSoul(batch: SpriteBatch, sim: BattleSim) {
        val player = sim.player
        val remaining = (sim.cfg.hitsUntilDeath - player.hitsTaken).coerceAtLeast(0)
        var x = 10f
        val y = 10f
        for (index in 0 until sim.cfg.hitsUntilDeath) {
            val region = atlas.region(if (index < remaining) Art.HEART else Art.HEART_EMPTY)
            tint.set(if (index < remaining) Palette.RED else COLOR_HEART_SPENT)
            if (index == remaining && player.lastBreath) {
                // The emptied pip still glows: that is the power-up, not a loss.
                tint.set(COLOR_LAST_BREATH)
                tint.a = 0.55f + 0.45f * sin(time * 6f)
            }
            val pulse = if (index == remaining - 1 && remaining == 1) 1f + sin(time * 9f) * 0.08f else 1f
            val width = region.regionWidth * 1.25f * pulse
            val height = region.regionHeight * 1.25f * pulse
            batch.color = tint
            batch.draw(region, x, y + (region.regionHeight * 1.25f - height) * 0.5f, width, height)
            x += width + 3f
        }
        batch.color = COLOR_TEXT_DIM
        font.draw(batch, if (player.lastBreath) "LAST BREATH" else "SOUL", 10f, y + 18f, 1.1f, batch.color)
    }

    // --- attention points ---------------------------------------------------

    private fun drawAttention(batch: SpriteBatch, sim: BattleSim) {
        val player = sim.player
        val blue = player.mode == CombatMode.BLUE
        val barWidth = 108f
        val x = 10f
        val y = viewHeight * 0.0f + 42f
        val fraction = (player.attention / sim.cfg.maxAttention).coerceIn(0f, 1f)

        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), x, y, barWidth, 8f)
        tint.set(if (blue) COLOR_AP_BLUE else COLOR_AP_WHITE)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), x + 1f, y + 1f, (barWidth - 2f) * fraction, 6f)

        // The threshold where the blue form becomes available.
        val threshold = sim.cfg.modeEnterCost / sim.cfg.maxAttention
        batch.color = COLOR_AP_MARK
        batch.draw(atlas.region(Art.PIXEL), x + barWidth * threshold, y - 1f, 1f, 10f)

        val ready = player.canEnterBlueMode || blue
        val label = when {
            blue -> "BLUE"
            ready -> "ATTENTION READY"
            else -> "ATTENTION"
        }
        tint.set(if (ready) COLOR_AP_LABEL else COLOR_TEXT_DIM)
        if (ready && !blue) tint.a = 0.6f + 0.4f * sin(time * 8f)
        batch.color = tint
        font.draw(batch, label, x, y + 11f, 1.1f, tint)
    }

    // --- score / combo ------------------------------------------------------

    private fun drawScore(batch: SpriteBatch, sim: BattleSim) {
        val right = viewWidth - 42f
        batch.color = COLOR_TEXT
        font.draw(batch, formatScore(sim.score), right, 10f, 1.9f, COLOR_TEXT, PixelFont.Align.RIGHT, shadow = 1f)
        batch.color = COLOR_TEXT_DIM
        font.draw(batch, "BEST " + formatScore(maxOf(bestScore, sim.score)), right, 26f, 1.1f, COLOR_TEXT_DIM, PixelFont.Align.RIGHT)

        if (sim.combo > 1) {
            val flash = (sin(time * 12f) + 1f) * 0.5f
            tint.set(COLOR_COMBO)
            tint.a = 0.65f + 0.35f * flash
            batch.color = tint
            font.draw(
                batch,
                "COMBO X" + sim.combo,
                right,
                40f,
                1.3f + flash * 0.15f,
                tint,
                PixelFont.Align.RIGHT,
                shadow = 1f,
            )
        }
        if (sim.player.hitsTaken > 0 && sim.player.alive) {
            tint.set(COLOR_LAST_BREATH)
            tint.a = 0.5f + 0.5f * sin(time * 5f)
            batch.color = tint
            font.draw(batch, "DMG x" + formatMultiplier(sim.player.damageMultiplier()), right, 56f, 1.1f, tint, PixelFont.Align.RIGHT)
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
        val boss = sim.enemies().any { it.isBoss && it.alive }
        val label = when {
            boss -> "FLOWER KING"
            sim.endless -> "ENDLESS " + sim.wave
            sim.wave >= WaveDirector.FINAL_WAVE -> "FINAL WAVE"
            else -> "WAVE " + sim.wave + "/" + WaveDirector.FINAL_WAVE
        }
        tint.set(if (boss) COLOR_BOSS_TEXT else COLOR_TEXT)
        if (boss) tint.a = 0.7f + 0.3f * sin(time * 7f)
        batch.color = tint
        font.draw(batch, label, viewWidth * 0.5f, 10f, if (boss) 1.8f else 1.4f, tint, PixelFont.Align.CENTER, shadow = 1f)
    }

    private fun drawBossBar(batch: SpriteBatch, sim: BattleSim) {
        val boss = sim.enemies().firstOrNull { it.isBoss && it.alive && !it.dying } ?: return
        val width = viewWidth - 80f
        val x = 40f
        val y = viewHeight * (ViewLayout.ENEMY_BAND_BOTTOM + 0.03f)
        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), x - 2f, y - 2f, width + 4f, 10f)
        val fraction = boss.hpFraction()
        val enraged = boss.phase >= 1
        tint.set(if (enraged) COLOR_BOSS_BAR_ENRAGED else COLOR_BOSS_BAR)
        batch.color = tint
        batch.draw(atlas.region(Art.PIXEL), x, y, width * fraction, 6f)
        batch.color = if (enraged) COLOR_BOSS_TEXT else COLOR_TEXT_DIM
        font.draw(batch, if (enraged) "ENRAGED" else "FLOWER KING", x, y + 10f, 1.1f, batch.color)
    }

    // --- pause --------------------------------------------------------------

    private fun drawPauseButton(batch: SpriteBatch) {
        batch.color = COLOR_BAR_BACK
        batch.draw(atlas.region(Art.PIXEL), pauseRect.x, pauseRect.y, pauseRect.width, pauseRect.height)
        batch.color = COLOR_TEXT
        val barHeight = pauseRect.height - 10f
        batch.draw(
            atlas.region(Art.PIXEL),
            pauseRect.x + 7f, pauseRect.y + 5f, 3.5f, barHeight,
        )
        batch.draw(
            atlas.region(Art.PIXEL),
            pauseRect.x + 14f, pauseRect.y + 5f, 3.5f, barHeight,
        )
    }

    // --- toasts -------------------------------------------------------------

    private fun drawToasts(batch: SpriteBatch) {
        if (toasts.isEmpty()) return
        val centerX = viewWidth * 0.5f
        var y = viewHeight * 0.30f
        for (toast in toasts) {
            val progress = toast.age / toast.life
            val alpha = when {
                progress < 0.12f -> progress / 0.12f
                progress > 0.75f -> (1f - progress) / 0.25f
                else -> 1f
            }
            val rise = (1f - (toast.age * 5f).coerceAtMost(1f)) * 10f
            tint.set(toast.color)
            tint.a = alpha.coerceIn(0f, 1f)
            batch.color = tint
            val pixel = (if (toast.big) 2.6f else 1.9f) + (1f - alpha) * 0.25f
            font.draw(batch, toast.text, centerX, y + rise, pixel, tint, PixelFont.Align.CENTER, shadow = 1.5f, alpha = alpha)
            y += font.height(pixel) + 8f
        }
    }

    private fun drawBreakHint(batch: SpriteBatch, sim: BattleSim) {
        if (sim.state != RunState.BREAK) return
        tint.set(COLOR_TEXT)
        tint.a = 0.6f + 0.4f * sin(time * 6f)
        batch.color = tint
        font.draw(
            batch,
            "NEXT WAVE INCOMING",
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
    }
}
