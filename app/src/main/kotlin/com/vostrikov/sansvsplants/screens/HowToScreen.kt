package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.graphics.Color
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.Backdrop
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.ui.UiRect

/**
 * Rules and controls, drawn with the real sprites instead of screenshots so the
 * page stays asset-free and always matches what is in the game.
 */
class HowToScreen(game: SansGame) : BaseScreen(game) {

    private val backdrop = Backdrop(atlas)

    private class Row(val art: String, val tint: Color, val text: String)

    private val rows = listOf(
        Row(Art.SANS_IDLE, COLOR_TEXT, "DRAG THE LEFT SIDE OF THE SCREEN TO MOVE. DODGING IS THE WHOLE GAME."),
        Row(Art.BONE, COLOR_TEXT, "BONE: THROW IT AND IT COMES BACK TO YOUR HAND, HITTING ON THE WAY OUT AND BACK."),
        Row(Art.EYE_FLAME, Palette.CYAN, "MODE: SPEND A FULL ATTENTION GAUGE AND THE EYE BURNS BLUE."),
        Row(Art.BONE, Palette.CYAN, "A BLUE BONE ON A PLANT THAT IS HOLDING STILL DOES HUGE DAMAGE AND STUNS IT."),
        Row(Art.SKULL_FIRE, Palette.CYAN, "SKULL: IN BLUE MODE SUMMON A BLASTER. IT CHARGES, THEN FIRES A BEAM."),
        Row(Art.GLOW_BLUE, Palette.CYAN, "THE BEAM CLEARS SEEDS AND PETALS IN ITS PATH. IT COSTS ATTENTION."),
        Row(Art.HEART, Palette.RED, "YOU HAVE ONE SOUL. THE FIRST HIT DOES NOT KILL: IT MAKES YOU FASTER AND HARDER."),
        Row(Art.HEART_EMPTY, COLOR_TEXT, "WHILE THE SONG OF THE LAST BREATH PLAYS, ONE MORE HIT ENDS THE RUN."),
        Row(Art.FLOWER_ANGRY, Palette.PETAL, "THREE WAVES STAND BETWEEN YOU AND THE FLOWER KING. ENDLESS MODE FOLLOWS."),
    )

    override fun show() {
        super.show()
        if (!progress.sawTutorial) progress.sawTutorial = true
    }

    override fun onResize() {
        backdrop.resize(viewWidth, viewHeight)
        buttons.clear()
        // This page is also the entry point of a first run, so it can start the fight.
        val width = 152f
        val gap = 10f
        val x = (viewWidth - width * 2f - gap) * 0.5f
        val y = viewHeight - 74f
        buttons.add(Button(UiRect(x, y, width, 44f), "BACK", pixel = 2.1f) { game.showTitle() })
        buttons.add(Button(UiRect(x + width + gap, y, width, 44f), "FIGHT", pixel = 2.1f) { game.startBattle() })
    }

    override fun render(delta: Float) {
        val dt = delta.coerceAtMost(1f / 15f)
        time += dt
        backdrop.update(dt)

        game.clearScreen()
        batch.begin()
        backdrop.draw(batch)

        color.set(COLOR_TEXT)
        font.draw(batch, "HOW TO PLAY", viewWidth * 0.5f, 24f, 3.0f, color, PixelFont.Align.CENTER, shadow = 2f)

        val left = 14f
        val iconWidth = 30f
        val textLeft = left + iconWidth + 4f
        val maxWidth = viewWidth - textLeft - 14f
        var y = 78f
        for ((index, row) in rows.withIndex()) {
            val region = atlas.region(row.art)
            val height = 26f
            // Fit the icon inside the box on both axes: a bone is much wider than it is
            // tall, so scaling it by height alone threw it off the left edge of the page.
            val scale = minOf(height / region.regionHeight, iconWidth / region.regionWidth)
            val width = region.regionWidth * scale
            val drawnHeight = region.regionHeight * scale
            batch.color = row.tint
            batch.draw(
                region,
                left + (iconWidth - width) * 0.5f,
                y + (height - drawnHeight) * 0.5f,
                width,
                drawnHeight,
            )

            val lines = wrap(font, row.text, maxWidth, TEXT_PIXEL)
            val textColor = if (index % 2 == 0) COLOR_TEXT else COLOR_TEXT_SOFT
            var lineY = y + 2f
            for (line in lines) {
                font.draw(batch, line, textLeft, lineY, TEXT_PIXEL, textColor, shadow = 1f)
                lineY += 12f
            }
            batch.color = Color.WHITE
            y += maxOf(height + 8f, lineY - y + 12f)
        }

        buttons.forEach { drawButton(it) }
        batch.end()
    }

    /** Greedy word wrap against the real glyph metrics. */
    private fun wrap(font: PixelFont, text: String, maxWidth: Float, pixel: Float): List<String> {
        val lines = ArrayList<String>(3)
        val current = StringBuilder()
        for (word in text.split(' ')) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (font.width(candidate, pixel) > maxWidth && current.isNotEmpty()) {
                lines.add(current.toString())
                current.setLength(0)
                current.append(word)
            } else {
                current.setLength(0)
                current.append(candidate)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    override fun onBack() {
        audio.playSfx(AudioEngine.Sfx.UI_BACK)
        game.showTitle()
    }

    companion object {
        private const val TEXT_PIXEL = 1.45f
        private val COLOR_TEXT = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_TEXT_SOFT = Color(0.83f, 0.87f, 0.96f, 1f)
    }
}
