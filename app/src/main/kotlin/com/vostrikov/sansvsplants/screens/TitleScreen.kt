package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.BuildConfig
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.Backdrop
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.ui.UiRect
import kotlin.math.cos
import kotlin.math.sin

/**
 * The first thing the player sees: the cast, the title, the four menu actions and
 * the saved records.
 */
class TitleScreen(game: SansGame) : BaseScreen(game) {

    private val backdrop = Backdrop(atlas)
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
        val width = 224f
        val x = (viewWidth - width) * 0.5f
        // The menu lives below the cast, not on top of it: at 0.50 the FIGHT button
        // used to sit straight over the Flower King's face.
        var y = viewHeight * 0.60f
        buttons.clear()

        fightButton = Button(UiRect(x, y, width, 54f), "FIGHT", pixel = 2.8f) {
            // The rules are unusual: the first hit is a power-up, not a loss. The very
            // first run therefore opens the explanation instead of the battle.
            if (progress.sawTutorial) game.startBattle() else game.showHowTo()
        }
        y += 64f
        howToButton = Button(UiRect(x, y, width, 42f), "HOW TO PLAY", pixel = 1.9f) { game.showHowTo() }
        y += 52f
        val half = (width - 6f) * 0.5f
        musicButton = Button(UiRect(x, y, half, 36f), musicLabel(), pixel = 1.6f) {
            progress.musicEnabled = !progress.musicEnabled
            audio.musicVolume = if (progress.musicEnabled) 1f else 0f
            musicButton.label = musicLabel()
        }
        soundButton = Button(UiRect(x + half + 6f, y, half, 36f), soundLabel(), pixel = 1.6f) {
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

    private fun musicLabel() = "MUSIC: " + if (progress.musicEnabled) "ON" else "OFF"
    private fun soundLabel() = "SFX: " + if (progress.sfxEnabled) "ON" else "OFF"

    override fun render(delta: Float) {
        val dt = delta.coerceAtMost(1f / 15f)
        time += dt
        backdrop.update(dt)

        game.clearScreen()
        batch.begin()
        backdrop.draw(batch)
        drawCast()
        drawTitle()
        buttons.forEach { drawButton(it, if (it === fightButton) COLOR_FIGHT else COLOR_BUTTON) }
        drawRecords()
        batch.end()
    }

    // --- the cast ------------------------------------------------------------

    private fun drawCast() {
        val groundY = viewHeight * 0.55f

        // Sans, idle, breathing; his eye lights up every few seconds.
        val sansScale = 5.2f
        val sansRegion = atlas.region(if (sin(time * 1.3f) > -0.4f) Art.SANS_IDLE else Art.SANS_RUN)
        val sansX = viewWidth * 0.28f
        val bob = sin(time * 2.2f) * 2.5f
        drawCentered(atlas.region(Art.SHADOW), sansX, groundY + 4f, 60f, 16f, COLOR_SHADOW)
        batch.color = Color.WHITE
        batch.draw(
            sansRegion,
            sansX - sansRegion.regionWidth * sansScale * 0.5f,
            groundY - sansRegion.regionHeight * sansScale + bob,
            sansRegion.regionWidth * sansScale,
            sansRegion.regionHeight * sansScale,
        )

        val blink = (sin(time * 0.9f) + sin(time * 2.3f) * 0.4f)
        if (blink > 0.9f) {
            val flame = atlas.region(Art.EYE_FLAME)
            val size = flame.regionWidth * 2.4f
            color.set(Palette.CYAN)
            color.a = ((blink - 0.9f) * 4f).coerceAtMost(1f)
            drawCentered(flame, sansX + 6f, groundY - sansRegion.regionHeight * sansScale + 34f + bob, size, size * 1.3f, color)
        }

        // The flower boss, swaying, slightly bigger than Sans.
        val flower = atlas.region(Art.FLOWER)
        val flowerScale = 5.6f
        val flowerX = viewWidth * 0.74f
        val sway = sin(time * 1.1f) * 4f
        drawCentered(atlas.region(Art.SHADOW), flowerX, groundY + 6f, 70f, 18f, COLOR_SHADOW)
        batch.color = Color.WHITE
        batch.draw(
            flower,
            flowerX - flower.regionWidth * flowerScale * 0.5f,
            groundY - flower.regionHeight * flowerScale - 6f + sway * 0.4f,
            flower.regionWidth * flowerScale,
            flower.regionHeight * flowerScale,
        )

        // Two smaller plants for depth.
        val sprout = atlas.region(Art.SPROUT)
        batch.draw(sprout, viewWidth * 0.10f, groundY - sprout.regionHeight * 2.6f + sin(time * 1.7f) * 2f, sprout.regionWidth * 2.6f, sprout.regionHeight * 2.6f)
        val snapper = atlas.region(Art.SNAPPER)
        batch.draw(snapper, viewWidth * 0.90f - snapper.regionWidth * 2.2f, groundY - snapper.regionHeight * 2.2f + cos(time * 1.4f) * 2f, snapper.regionWidth * 2.2f, snapper.regionHeight * 2.2f)

        // Bones orbiting Sans: his weapon, announced before the fight starts.
        for (index in 0 until 3) {
            val angle = time * 1.1f + index * 2.09f
            val radiusX = 46f
            val radiusY = 14f
            val bx = sansX + cos(angle) * radiusX
            val by = groundY - 66f + sin(angle) * radiusY
            val bone = atlas.region(Art.BONE)
            color.set(Palette.BONE)
            color.a = 0.55f + 0.35f * sin(angle)
            batch.color = color
            batch.draw(
                bone,
                bx - bone.regionWidth * 0.9f, by - bone.regionHeight * 0.9f,
                bone.regionWidth * 0.9f, bone.regionHeight * 0.9f,
                bone.regionWidth * 1.8f, bone.regionHeight * 1.8f,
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
        val centerX = viewWidth * 0.5f
        val titleY = viewHeight * 0.085f
        color.set(COLOR_TITLE)
        font.draw(batch, "SANS", centerX, titleY, 7.4f, color, PixelFont.Align.CENTER, shadow = 2f)
        color.set(Palette.PETAL)
        font.draw(batch, "vs PLANTS", centerX, titleY + 7f * 7.4f + 10f, 3.6f, color, PixelFont.Align.CENTER, shadow = 2f)
        color.set(COLOR_DIM)
        font.draw(
            batch,
            "ONE SOUL. DODGE OR FALL.",
            centerX,
            titleY + 7f * 7.4f + 10f + 7f * 3.6f + 14f,
            1.5f,
            color,
            PixelFont.Align.CENTER,
            shadow = 1f,
        )
    }

    private fun drawRecords() {
        val centerX = viewWidth * 0.5f
        val y = viewHeight - 96f
        color.set(COLOR_GOLD)
        font.draw(batch, "BEST " + progress.bestScore, centerX, y, 1.7f, color, PixelFont.Align.CENTER, shadow = 1f)
        color.set(COLOR_DIM)
        font.draw(
            batch,
            "WAVE " + progress.bestWave + "   RUNS " + progress.totalRuns + "   KILLS " + progress.totalKills,
            centerX, y + 20f, 1.3f, color, PixelFont.Align.CENTER,
        )
        color.set(COLOR_FAINT)
        font.draw(
            batch,
            "V" + BuildConfig.GAME_VERSION_NAME + "  ART AND MUSIC MADE IN CODE",
            centerX, viewHeight - 26f, 1.1f, color, PixelFont.Align.CENTER,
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
