package com.vostrikov.sansvsplants.screens

import com.badlogic.gdx.graphics.Color
import com.vostrikov.sansvsplants.SansGame
import com.vostrikov.sansvsplants.audio.AudioEngine
import com.vostrikov.sansvsplants.render.Art
import com.vostrikov.sansvsplants.render.Backdrop
import com.vostrikov.sansvsplants.render.Palette
import com.vostrikov.sansvsplants.render.PixelFont
import com.vostrikov.sansvsplants.render.PlantPose
import com.vostrikov.sansvsplants.render.PlantRigs
import com.vostrikov.sansvsplants.ui.Loc
import com.vostrikov.sansvsplants.ui.UiRect

/**
 * Rules and controls, drawn with the real sprites instead of screenshots so the
 * page stays asset-free and always matches what is in the game.
 *
 * Twelve short rules do not fit in one column on a screen that is only 240 units
 * tall, so the page is set in two columns and reads left to right. Russian needs
 * more room than the English this page was first set in, so the text size is
 * measured against the space that is left rather than fixed: see [fitTextPixel].
 */
class HowToScreen(game: SansGame) : BaseScreen(game) {

    private val backdrop = Backdrop(atlas)

    private class Row(val art: String, val tint: Color, val text: String)

    /** The still a legend icon is drawn in: nothing moved, nothing squashed, no jaw turned. */
    private val restPose = PlantPose()

    private val rows = listOf(
        Row(Art.SANS_IDLE, COLOR_TEXT, Loc.RULE_MOVE),
        Row(Art.SANS_JUMP, COLOR_TEXT, Loc.RULE_JUMP),
        Row(Art.SANS_DASH, COLOR_TEXT, Loc.RULE_DODGE),
        Row(Art.SANS_SLASH, COLOR_TEXT, Loc.RULE_STRIKE),
        Row(Art.BONE, COLOR_TEXT, Loc.RULE_THROW),
        Row(Art.BONE_SHORT, COLOR_TEXT, Loc.RULE_DISARM),
        Row(Art.EYE_FLAME, Palette.CYAN, Loc.RULE_MODE),
        Row(Art.SKULL, Palette.CYAN, Loc.RULE_STATIONARY),
        Row(Art.SKULL_FIRE, Palette.CYAN, Loc.RULE_SKULL),
        Row(Art.GLOW_BLUE, Palette.CYAN, Loc.RULE_BEAM),
        Row(Art.HEART, Palette.RED, Loc.RULE_HEARTS),
        Row(Art.HEART_EMPTY, COLOR_TEXT, Loc.RULE_LAST_BREATH),
        Row(Art.SNAPPER, Palette.LEAF_LIGHT, Loc.RULE_SPAWN),
        Row(Art.FLOWER_ANGRY, Palette.PETAL, Loc.RULE_WAVES),
    )

    override fun show() {
        super.show()
        if (!progress.sawTutorial) progress.sawTutorial = true
    }

    override fun onResize() {
        backdrop.resize(viewWidth, viewHeight)
        buttons.clear()
        // This page is also the entry point of a first run, so it can start the fight.
        val width = minOf(120f, viewWidth * 0.24f)
        val gap = 10f
        val x = (viewWidth - width * 2f - gap) * 0.5f
        val y = viewHeight - 34f
        buttons.add(Button(UiRect(x, y, width, 26f), Loc.BTN_BACK, pixel = 1.6f) { game.showTitle() })
        buttons.add(Button(UiRect(x + width + gap, y, width, 26f), Loc.BTN_FIGHT, pixel = 1.6f) { game.startBattle() })
    }

    override fun render(delta: Float) {
        val dt = delta.coerceAtMost(1f / 15f)
        time += dt
        backdrop.update(dt)

        game.clearScreen()
        batch.begin()
        backdrop.draw(batch)
        // Fourteen rules are set over the meadow, and the meadow is bright: without a veil
        // the lines that cross a cloud or the sun simply disappear.
        backdrop.dim(batch, 0.34f)

        color.set(COLOR_TEXT)
        font.draw(batch, Loc.HOW_TO_TITLE, viewWidth * 0.5f, 8f, 2.1f, color, PixelFont.Align.CENTER, shadow = 2f)

        val rowsPerColumn = (rows.size + 1) / 2
        val margin = viewWidth * 0.03f
        val gutter = 14f
        val columnWidth = (viewWidth - margin * 2f - gutter) * 0.5f
        val iconWidth = 20f
        val iconHeight = 17f
        val maxWidth = columnWidth - iconWidth - 8f
        val textPixel = fitTextPixel(font, maxWidth, viewHeight - CONTENT_BOTTOM_MARGIN - CONTENT_TOP, rowsPerColumn, iconHeight)
        val lineStep = font.height(textPixel) + LINE_LEAD
        val columnY = floatArrayOf(CONTENT_TOP, CONTENT_TOP)

        for ((index, row) in rows.withIndex()) {
            val column = if (index < rowsPerColumn) 0 else 1
            val originX = margin + column * (columnWidth + gutter)
            val y = columnY[column]
            val region = atlas.region(row.art)
            // Fit the icon inside the box on both axes: a bone is much wider than it is
            // tall, so scaling it by height alone threw it off the left edge of the page.
            val scale = minOf(iconHeight / region.regionHeight, iconWidth / region.regionWidth)
            val width = region.regionWidth * scale
            val drawnHeight = region.regionHeight * scale
            batch.color = row.tint
            // A plant whose sprite is baked in parts has to be drawn in parts here too, or the icon
            // loses its upper lobe. The legend is a still, so it is shown in the pose the two canvases
            // were drawn in, which is the same silhouette the flat stamp always gave.
            val rig = PlantRigs.forRegion(row.art)
            val jawName = rig?.let { Art.jawOf(row.art) }
            if (rig == null || jawName == null) {
                batch.draw(
                    region,
                    originX + (iconWidth - width) * 0.5f,
                    y + (iconHeight - drawnHeight) * 0.5f,
                    width,
                    drawnHeight,
                )
            } else {
                rig.draw(
                    batch, region, atlas.region(jawName),
                    originX + (iconWidth - width) * 0.5f,
                    y + (iconHeight - drawnHeight) * 0.5f,
                    width, drawnHeight, restPose,
                )
            }

            val lines = wrap(font, row.text, maxWidth, textPixel)
            val textColor = if (column == 0) COLOR_TEXT else COLOR_TEXT_SOFT
            var lineY = y + 1f
            for (line in lines) {
                font.draw(batch, line, originX + iconWidth + 4f, lineY, textPixel, textColor, shadow = 1f)
                lineY += lineStep
            }
            batch.color = Color.WHITE
            columnY[column] = y + maxOf(iconHeight + 5f, lineY - y + 3f)
        }

        buttons.forEach { drawButton(it) }
        batch.end()
    }

    /**
     * The largest text size up to [TEXT_PIXEL] at which both columns still end above
     * the buttons. Wrapping is measured with the real glyph widths, so a page that
     * grows because of its language shrinks its type instead of overflowing.
     */
    private fun fitTextPixel(
        font: PixelFont,
        maxWidth: Float,
        available: Float,
        rowsPerColumn: Int,
        iconHeight: Float,
    ): Float {
        var pixel = TEXT_PIXEL
        while (pixel > MIN_TEXT_PIXEL) {
            val lineStep = font.height(pixel) + LINE_LEAD
            val heights = floatArrayOf(0f, 0f)
            for ((index, row) in rows.withIndex()) {
                val column = if (index < rowsPerColumn) 0 else 1
                val lines = wrap(font, row.text, maxWidth, pixel).size
                heights[column] += maxOf(iconHeight + 5f, lines * lineStep + 3f)
            }
            if (maxOf(heights[0], heights[1]) <= available) return pixel
            pixel -= 0.05f
        }
        return MIN_TEXT_PIXEL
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
        private const val TEXT_PIXEL = 1.0f
        private const val MIN_TEXT_PIXEL = 0.7f
        private const val LINE_LEAD = 1.5f

        /** Where the rule columns start, below the header. */
        private const val CONTENT_TOP = 44f

        /** Space kept free at the bottom for the two buttons. */
        private const val CONTENT_BOTTOM_MARGIN = 40f

        private val COLOR_TEXT = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_TEXT_SOFT = Color(0.83f, 0.87f, 0.96f, 1f)
    }
}
