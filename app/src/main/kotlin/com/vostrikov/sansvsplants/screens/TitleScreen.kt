package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.BuildConfig
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.core.Enemy
import com.vostrikov.sansvsplants.core.EnemyKind
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.Backdrop
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.render.PlantMotion
import com.vostrikov.sansvsplants.render.PlantRigs
import com.vostrikov.sansvsplants.ui.Loc
import com.vostrikov.sansvsplants.ui.UiRect
import kotlin.math.cos
import kotlin.math.sin

/**
 * The first thing the player sees: the cast, the title, the four menu actions and
 * the saved records.
 *
 * Held sideways, the screen reads as a poster: the title and the menu on the left,
 * the cast standing on the right, the records tucked under them.
 */
class TitleScreen(game: SansGame) : BaseScreen(game) {

    private val backdrop = Backdrop(atlas)

    /**
     * The trap of the poster, run through the same clock as the plants that fight, so the first
     * thing the player sees is a plant that chews. [posterTrap] is a plant on no board: it stands
     * still, never attacks and never dies, which is exactly the input the clock needs.
     */
    private val posterTrap = Enemy(0, EnemyKind.SNAPPER).apply { bobPhase = 2.4f }
    private val trapMotion = PlantMotion(EnemyKind.SNAPPER, PlantRigs.SNAPPER)
    private lateinit var fightButton: Button
    private lateinit var howToButton: Button
    private lateinit var musicButton: Button
    private lateinit var soundButton: Button

    override fun show() {
        super.show()
        audio.playTrack(AudioEngine.Track.TITLE)
    }

    override fun onResize() {
        backdrop.resize(viewWidth, viewHeight)
        val x = viewWidth * 0.055f
        val gap = 8f
        val rowWidth = viewWidth * 0.32f
        buttons.clear()

        // Three rows in the lower-left third: tall enough for a thumb, short enough
        // that the whole screen is visible without scrolling.
        val primaryY = viewHeight * 0.575f
        fightButton = Button(UiRect(x, primaryY, rowWidth, 36f), Loc.BTN_FIGHT, pixel = 2.2f) {
            // The rules are unusual: the first hit is a power-up, not a loss. The very
            // first run therefore opens the explanation instead of the battle.
            if (progress.sawTutorial) game.startBattle() else game.showHowTo()
        }
        howToButton = Button(UiRect(x, primaryY + 42f, rowWidth, 26f), Loc.BTN_HOW_TO, pixel = 1.5f) { game.showHowTo() }

        val half = (rowWidth - gap) * 0.5f
        val togglesY = primaryY + 74f
        musicButton = Button(UiRect(x, togglesY, half, 22f), musicLabel(), pixel = 1.1f) {
            progress.musicEnabled = !progress.musicEnabled
            audio.musicVolume = if (progress.musicEnabled) 1f else 0f
            musicButton.label = musicLabel()
        }
        soundButton = Button(UiRect(x + half + gap, togglesY, half, 22f), soundLabel(), pixel = 1.1f) {
            progress.sfxEnabled = !progress.sfxEnabled
            audio.sfxVolume = if (progress.sfxEnabled) 1f else 0f
            soundButton.label = soundLabel()
            audio.playSfx(AudioEngine.Sfx.BONE_HIT)
        }
        buttons.add(fightButton)
        buttons.add(howToButton)
        buttons.add(musicButton)
        buttons.add(soundButton)
    }

    /**
     * The toggles carry a state mark instead of the words "on" and "off": a dot and a
     * cross read at a glance and keep both halves of the row inside their box, which a
     * longer Russian word would not.
     */
    private fun musicLabel() = if (progress.musicEnabled) Loc.MUSIC_ON else Loc.MUSIC_OFF
    private fun soundLabel() = if (progress.sfxEnabled) Loc.SFX_ON else Loc.SFX_OFF

    override fun render(delta: Float) {
        val dt = delta.coerceAtMost(1f / 15f)
        time += dt
        backdrop.update(dt)

        game.clearScreen()
        batch.begin()
        backdrop.draw(batch)
        // The world is daylight now, and a pale sky eats a pale tagline: the scenery is
        // pushed back a little before the cast and the type go on top of it, so the poster
        // reads while still showing off the meadow.
        backdrop.dim(batch, 0.22f)
        drawCast()
        drawTitle()
        buttons.forEach { drawButton(it, if (it === fightButton) COLOR_FIGHT else COLOR_BUTTON) }
        drawRecords()
        batch.end()
    }

    // --- the cast ------------------------------------------------------------

    private fun drawCast() {
        val groundY = viewHeight * 0.66f

        // Sans, idle: the two-frame breathing pair, so the title screen already shows
        // that the sprite is animated. His eye lights up every few seconds.
        val sansScale = 4.4f
        val sansRegion = atlas.region(if (sin(time * 1.3f) > -0.4f) Art.SANS_IDLE else Art.SANS_IDLE_2)
        val sansX = viewWidth * 0.56f
        val bob = sin(time * 2.2f) * 2f
        val sansHeight = sansRegion.regionHeight * sansScale
        val sansTop = groundY - sansHeight + bob
        drawCentered(atlas.region(Art.SHADOW), sansX, groundY + 4f, 46f, 13f, COLOR_SHADOW)
        batch.color = Color.WHITE
        batch.draw(sansRegion, sansX - sansRegion.regionWidth * sansScale * 0.5f, sansTop, sansRegion.regionWidth * sansScale, sansHeight)

        val blink = (sin(time * 0.9f) + sin(time * 2.3f) * 0.4f)
        if (blink > 0.9f) {
            val flame = atlas.region(Art.EYE_FLAME)
            val size = flame.regionWidth * 1.9f
            color.set(Palette.CYAN)
            color.a = ((blink - 0.9f) * 4f).coerceAtMost(1f)
            // The right eye socket: 7 of the sprite's 26 rows down, shifted to the side
            // the head is leaning.
            drawCentered(flame, sansX + 5f, sansTop + sansHeight * 0.27f, size, size * 1.3f, color)
        }

        // The flower boss, swaying, slightly bigger than Sans.
        val flower = atlas.region(Art.FLOWER)
        val flowerScale = 4.6f
        val flowerX = viewWidth * 0.84f
        val sway = sin(time * 1.1f) * 3f
        drawCentered(atlas.region(Art.SHADOW), flowerX, groundY + 6f, 54f, 15f, COLOR_SHADOW)
        batch.color = Color.WHITE
        batch.draw(
            flower,
            flowerX - flower.regionWidth * flowerScale * 0.5f,
            groundY - flower.regionHeight * flowerScale - 4f + sway * 0.4f,
            flower.regionWidth * flowerScale,
            flower.regionHeight * flowerScale,
        )

        // Two smaller plants for depth.
        val sprout = atlas.region(Art.SPROUT)
        batch.draw(sprout, viewWidth * 0.44f, groundY - sprout.regionHeight * 2.2f + sin(time * 1.7f) * 2f, sprout.regionWidth * 2.2f, sprout.regionHeight * 2.2f)
        // The flytrap is baked in two parts, so the poster has to draw it in two parts too - and is
        // paid back with the one thing a flat stamp could not give it: a mouth that opens and shuts.
        val snapper = atlas.region(Art.SNAPPER)
        val snapperW = snapper.regionWidth * 1.9f
        val snapperH = snapper.regionHeight * 1.9f
        trapMotion.update(posterTrap, time, towardPlayerX = -1f)
        PlantRigs.SNAPPER.draw(
            batch, snapper, atlas.region(Art.SNAPPER_JAW),
            viewWidth * 0.96f - snapperW, groundY - snapperH + cos(time * 1.4f) * 2f,
            snapperW, snapperH, trapMotion.pose,
        )

        // Bones orbiting Sans: his weapon, announced before the fight starts.
        for (index in 0 until 3) {
            val angle = time * 1.1f + index * 2.09f
            val radiusX = 34f
            val radiusY = 11f
            val bx = sansX + cos(angle) * radiusX
            val by = groundY - 48f + sin(angle) * radiusY
            val bone = atlas.region(Art.BONE)
            color.set(Palette.BONE)
            color.a = 0.55f + 0.35f * sin(angle)
            batch.color = color
            batch.draw(
                bone,
                bx - bone.regionWidth * 0.7f, by - bone.regionHeight * 0.7f,
                bone.regionWidth * 0.7f, bone.regionHeight * 0.7f,
                bone.regionWidth * 1.4f, bone.regionHeight * 1.4f,
                1f, 1f, MathUtils.radiansToDegrees * angle,
            )
        }
        batch.color = Color.WHITE
    }

    private fun drawCentered(region: TextureRegion, cx: Float, cy: Float, w: Float, h: Float, tint: Color) {
        batch.color = tint
        batch.draw(region, cx - w * 0.5f, cy - h * 0.5f, w, h)
    }

    // --- typography ----------------------------------------------------------

    private fun drawTitle() {
        val x = viewWidth * 0.055f
        val y = viewHeight * 0.08f
        // The cast owns the right side of the poster, so the text block is measured
        // against the column left to it: the glyphs shrink instead of running under
        // Sans, which matters now that the lines are Russian and longer.
        val maxWidth = viewWidth * 0.44f - x - 6f

        color.set(COLOR_TITLE)
        val heroPixel = font.fitPixel(Loc.TITLE_HERO, maxWidth, 4.6f)
        font.draw(batch, Loc.TITLE_HERO, x, y, heroPixel, color, shadow = 2f)

        color.set(Palette.PETAL)
        val vsPixel = font.fitPixel(Loc.TITLE_VS, maxWidth, 2.1f)
        val vsY = y + 7f * heroPixel + 6f
        font.draw(batch, Loc.TITLE_VS, x, vsY, vsPixel, color, shadow = 2f)

        color.set(COLOR_DIM)
        val tagPixel = font.fitPixel(Loc.TITLE_TAGLINE, maxWidth, 1.15f)
        val tagY = vsY + 7f * vsPixel + 8f
        font.draw(batch, Loc.TITLE_TAGLINE, x, tagY, tagPixel, color, shadow = 1f)

        // The theme is the whole joke of this game, so it is credited under the tagline
        // rather than hidden in the options.
        color.set(COLOR_FAINT)
        val themePixel = font.fitPixel(Loc.THEME, maxWidth, 1.0f)
        font.draw(batch, Loc.THEME, x, tagY + 7f * tagPixel + 7f, themePixel, color, shadow = 1f)
    }

    private fun drawRecords() {
        // Tucked under the cast on the right, so the menu stays the loudest thing here.
        val right = viewWidth * 0.96f
        color.set(COLOR_GOLD)
        font.draw(batch, Loc.RECORD_BEST + progress.bestScore, right, viewHeight - 48f, 1.4f, color, PixelFont.Align.RIGHT, shadow = 1f)
        color.set(COLOR_DIM)
        val stats = Loc.RECORD_WAVE + progress.bestWave + Loc.RECORD_RUNS + progress.totalRuns +
            Loc.RECORD_KILLS + progress.totalKills
        font.draw(
            batch, stats, right, viewHeight - 32f,
            font.fitPixel(stats, viewWidth * 0.5f, 1.05f), color, PixelFont.Align.RIGHT,
        )
        color.set(COLOR_FAINT)
        val credit = Loc.VERSION + BuildConfig.GAME_VERSION_NAME + Loc.CREDIT
        font.draw(
            batch, credit, right, viewHeight - 18f,
            font.fitPixel(credit, viewWidth * 0.66f, 1.0f), color, PixelFont.Align.RIGHT,
        )
        batch.color = Color.WHITE
    }

    override fun dispose() {
        buttons.clear()
    }

    companion object {
        private val COLOR_TITLE = Color(0.96f, 0.98f, 1f, 1f)
        private val COLOR_FIGHT = Color(0.20f, 0.46f, 0.86f, 1f)
        private val COLOR_SHADOW = Color(0f, 0f, 0f, 0.4f)
        private val COLOR_FAINT = Color(0.42f, 0.47f, 0.6f, 1f)
    }
}
