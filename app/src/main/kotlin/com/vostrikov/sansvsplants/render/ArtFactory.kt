package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.utils.Disposable
import kotlin.math.cos
import kotlin.math.sin

/** Names of every baked sprite; string constants avoid typos at call sites. */
object Art {
    /** 1x1 white pixel: every flat rectangle (board, bars, flashes) uses it. */
    const val PIXEL = "pixel"
    const val SANS_IDLE = "sans_idle"
    const val SANS_RUN = "sans_run"
    const val SANS_THROW = "sans_throw"
    const val SANS_HURT = "sans_hurt"
    const val EYE_FLAME = "eye_flame"
    const val FLOWER = "flower"
    const val FLOWER_ANGRY = "flower_angry"
    const val SPROUT = "sprout"
    const val SNAPPER = "snapper"
    const val THISTER = "thister"
    const val BUD = "bud"
    const val BONE = "bone"
    const val BONE_SHORT = "bone_short"
    const val SKULL = "skull"
    const val SKULL_FIRE = "skull_fire"
    const val SEED = "seed"
    const val PETAL = "petal"
    const val SPIKE = "spike"
    const val VINE = "vine"
    const val HEART = "heart"
    const val HEART_EMPTY = "heart_empty"
    const val SOUL = "soul"
    const val GLOW_WHITE = "glow_white"
    const val GLOW_BLUE = "glow_blue"
    const val SHADOW = "shadow"
    const val DUST = "dust"
    const val SPARK = "spark"
    const val RING = "ring"
    const val PUFF = "puff"
}

/**
 * Bakes the complete art set into a single texture (one bind, one batch) during
 * game startup. Sizes are chosen so the sheet stays well under 1024 px wide.
 */
class ArtAtlas : Disposable {

    private val regions = HashMap<String, TextureRegion>()
    lateinit var texture: Texture
        private set

    fun region(name: String): TextureRegion = regions.getValue(name)

    fun has(name: String): Boolean = regions.containsKey(name)

    fun build() {
        val sprites = LinkedHashMap<String, SpriteBrush>()

        sprites[Art.PIXEL] = pixel()
        sprites[Art.SANS_IDLE] = sans(pose = 0)
        sprites[Art.SANS_RUN] = sans(pose = 1)
        sprites[Art.SANS_THROW] = sans(pose = 2)
        sprites[Art.SANS_HURT] = sans(pose = 3)
        sprites[Art.EYE_FLAME] = eyeFlame()
        sprites[Art.FLOWER] = flower(angry = false)
        sprites[Art.FLOWER_ANGRY] = flower(angry = true)
        sprites[Art.SPROUT] = sprout()
        sprites[Art.SNAPPER] = snapper()
        sprites[Art.THISTER] = thister()
        sprites[Art.BUD] = bud()
        sprites[Art.BONE] = bone(length = 26, thickness = 6)
        sprites[Art.BONE_SHORT] = bone(length = 14, thickness = 5)
        sprites[Art.SKULL] = skull(open = false)
        sprites[Art.SKULL_FIRE] = skull(open = true)
        sprites[Art.SEED] = seed()
        sprites[Art.PETAL] = petal()
        sprites[Art.SPIKE] = spike()
        sprites[Art.VINE] = vine()
        sprites[Art.HEART] = heart(filled = true)
        sprites[Art.HEART_EMPTY] = heart(filled = false)
        sprites[Art.SOUL] = soul()
        sprites[Art.GLOW_WHITE] = glow(33, Palette.WHITE)
        sprites[Art.GLOW_BLUE] = glow(33, Palette.CYAN)
        sprites[Art.SHADOW] = shadow()
        sprites[Art.DUST] = glow(7, Palette.WHITE)
        sprites[Art.SPARK] = spark()
        sprites[Art.RING] = ringSprite()
        sprites[Art.PUFF] = puff()

        // Shelf packing: sort by height, wrap into rows. Good enough for 30
        // small sprites and trivially debuggable.
        val padding = 1
        val sheetWidth = 256
        var cursorX = padding
        var cursorY = padding
        var rowHeight = 0
        val placed = HashMap<String, IntArray>()

        for ((name, brush) in sprites) {
            if (cursorX + brush.width + padding > sheetWidth) {
                cursorX = padding
                cursorY += rowHeight + padding
                rowHeight = 0
            }
            placed[name] = intArrayOf(cursorX, cursorY, brush.width, brush.height)
            cursorX += brush.width + padding
            rowHeight = maxOf(rowHeight, brush.height)
        }

        val sheetHeight = cursorY + rowHeight + padding
        val sheet = Pixmap(sheetWidth, sheetHeight, Pixmap.Format.RGBA8888)
        sheet.setBlending(Pixmap.Blending.None)
        sheet.setColor(0f, 0f, 0f, 0f)
        sheet.fill()
        for ((name, brush) in sprites) {
            val box = placed.getValue(name)
            sheet.drawPixmap(brush.pixmap, box[0], box[1])
        }
        sprites.values.forEach { it.pixmap.dispose() }

        val built = Texture(sheet)
        built.setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest)
        // The painter writes straight (non-premultiplied) alpha, which is exactly
        // what SpriteBatch blends with by default (SRC_ALPHA / ONE_MINUS_SRC_ALPHA).
        sheet.dispose()
        texture = built

        for ((name, box) in placed) {
            val region = TextureRegion(built, box[0], box[1], box[2], box[3])
            // The whole game renders in a y-down orthographic space (the
            // simulation uses screen coordinates), so every baked sprite is
            // flipped once here: pixmap row 0 then appears at the top.
            region.flip(false, true)
            regions[name] = region
        }
    }

    override fun dispose() {
        if (::texture.isInitialized) texture.dispose()
        regions.clear()
    }

    // ---------------------------------------------------------------------
    // Characters
    // ---------------------------------------------------------------------

    /** The universal flat rectangle source; scaled by the renderer. */
    private fun pixel(): SpriteBrush {
        val b = SpriteBrush(1, 1)
        b.rect(0, 0, 1, 1, Palette.WHITE)
        return b
    }

    /**
     * Sans: a short skeleton in a blue jacket. Four poses share the same body so
     * the silhouette never changes mid-fight.
     */
    private fun sans(pose: Int): SpriteBrush {
        val b = SpriteBrush(20, 26)
        val outline = Palette.OUTLINE

        // --- skull -----------------------------------------------------------
        b.disc(10, 7, 6, outline)
        b.disc(10, 7, 5, Palette.BONE)
        b.px(6, 4, Palette.BONE_SHADE)
        b.px(13, 3, Palette.BONE_SHADE)
        // Cranium shading: a soft band along the bottom of the skull.
        for (x in 6..14) b.px(x, 11, Palette.BONE_SHADE, 0.5f)

        // Eye sockets.
        b.rect(6, 6, 2, 3, outline)
        b.rect(12, 6, 2, 3, outline)
        when (pose) {
            3 -> {
                // Hurt: squeezed-shut eyes.
                b.line(6, 7, 7, 8, Palette.CYAN_PALE)
                b.line(13, 7, 12, 8, Palette.CYAN_PALE)
            }
            else -> {
                // Left eye keeps a small pupil, the right one is the empty socket
                // that later lights up blue.
                b.px(7, 7, Palette.WHITE)
            }
        }

        // Nose and a wide toothy grin.
        b.px(10, 8, outline)
        b.line(6, 10, 14, 10, outline)
        for (x in 7..13 step 2) b.px(x, 10, Palette.BONE)
        b.px(8, 9, Palette.BONE_SHADE)
        b.px(12, 9, Palette.BONE_SHADE)

        // --- jacket ----------------------------------------------------------
        b.roundedRect(4, 13, 12, 8, 1, Palette.JACKET)
        b.rect(5, 20, 10, 1, Palette.JACKET_DARK)
        // Open front: shirt strip and zipper line.
        b.rect(9, 13, 2, 8, Palette.SHIRT)
        b.px(10, 15, Palette.JACKET_DARK)
        b.px(10, 17, Palette.JACKET_DARK)
        // Sleeves.
        b.rect(2, 14, 3, 6, Palette.JACKET)
        b.rect(15, 14, 3, 6, Palette.JACKET)
        b.rectBorder(2, 14, 3, 6, Palette.JACKET_DARK)
        // Hands: bone-coloured stubs.
        when (pose) {
            2 -> {
                b.rect(16, 12, 3, 2, Palette.BONE)   // throwing arm up
                b.rect(1, 19, 3, 2, Palette.BONE)
            }
            else -> {
                b.rect(1, 19, 3, 2, Palette.BONE)
                b.rect(16, 19, 3, 2, Palette.BONE)
            }
        }
        // Collar.
        b.rect(6, 12, 8, 1, Palette.JACKET_DARK)

        // --- shorts, legs, slippers -----------------------------------------
        b.rect(5, 21, 10, 2, Palette.SHORTS)
        val legOffset = when (pose) {
            1 -> 1
            else -> 0
        }
        b.rect(6 - legOffset, 23, 2, 2, Palette.BONE)
        b.rect(12 + legOffset, 23, 2, 2, Palette.BONE)
        b.rect(5 - legOffset, 25, 4, 1, Palette.CYAN_PALE)
        b.rect(11 + legOffset, 25, 4, 1, Palette.CYAN_PALE)
        return b
    }

    /** Blue eye flame: drawn additively over the empty socket in mode 2. */
    private fun eyeFlame(): SpriteBrush {
        val b = SpriteBrush(13, 17)
        b.glow(6, 9, 6, Palette.BLUE_CORE)
        // Teardrop-shaped flame pointing up.
        b.tri(6, 0, 2, 9, 10, 9, Palette.CYAN)
        b.tri(6, 3, 3, 10, 9, 10, Palette.CYAN_PALE)
        b.disc(6, 11, 3, Palette.CYAN)
        b.disc(6, 11, 2, Palette.WHITE)
        b.px(6, 1, Palette.CYAN_PALE, 0.8f)
        b.px(5, 4, Palette.WHITE, 0.6f)
        return b
    }

    /** The flower boss: yellow petals, a cream face, a green stem. */
    private fun flower(angry: Boolean): SpriteBrush {
        val b = SpriteBrush(28, 30)
        val petal = if (angry) Palette.RED else Palette.PETAL
        val petalDark = if (angry) Color(0.55f, 0.10f, 0.16f, 1f) else Palette.PETAL_DARK

        // Stem and leaves behind the head.
        b.rect(13, 18, 3, 12, Palette.LEAF_DARK)
        b.rect(13, 18, 2, 12, Palette.LEAF)
        b.ellipse(8, 23, 4, 2, Palette.LEAF)
        b.ellipse(20, 25, 4, 2, Palette.LEAF)
        b.line(5, 23, 11, 23, Palette.LEAF_DARK)
        b.line(17, 25, 23, 25, Palette.LEAF_DARK)

        // Eight petals around the centre.
        val centerX = 14
        val centerY = 11
        for (index in 0 until 8) {
            val angle = index * (6.2832f / 8f)
            val px = centerX + (cos(angle) * 7f).toInt()
            val py = centerY + (sin(angle) * 6f).toInt()
            b.outlinedDisc(px, py, 4, petal, petalDark)
        }

        // Face plate.
        b.outlinedDisc(centerX, centerY, 6, Palette.SHIRT, Palette.OUTLINE)
        if (angry) {
            // Slanted brows and a jagged grin.
            b.line(10, 8, 12, 10, Palette.OUTLINE)
            b.line(18, 8, 16, 10, Palette.OUTLINE)
            b.rect(11, 9, 2, 2, Palette.RED)
            b.rect(15, 9, 2, 2, Palette.RED)
            b.line(10, 14, 18, 14, Palette.MOUTH)
            for (x in 11..17 step 2) b.px(x, 13, Palette.TOOTH)
            for (x in 12..16 step 2) b.px(x, 15, Palette.TOOTH)
        } else {
            b.rect(11, 9, 2, 3, Palette.OUTLINE)
            b.rect(15, 9, 2, 3, Palette.OUTLINE)
            b.px(11, 9, Palette.WHITE)
            b.px(15, 9, Palette.WHITE)
            b.line(10, 13, 18, 13, Palette.MOUTH)
            b.line(10, 13, 10, 14, Palette.MOUTH)
            b.line(18, 13, 18, 14, Palette.MOUTH)
            for (x in 12..16 step 2) b.px(x, 13, Palette.TOOTH)
        }
        return b
    }

    /** Basic plant: a small bulb with leaves and two dots for eyes. */
    private fun sprout(): SpriteBrush {
        val b = SpriteBrush(18, 20)
        b.rect(8, 14, 2, 5, Palette.LEAF_DARK)
        b.ellipse(5, 16, 3, 2, Palette.LEAF)
        b.ellipse(13, 16, 3, 2, Palette.LEAF)
        b.outlinedDisc(9, 9, 6, Palette.LEAF_LIGHT, Palette.LEAF_DARK)
        b.disc(7, 7, 2, Palette.WHITE)
        b.px(6, 6, Palette.WHITE)
        b.tri(9, 1, 7, 5, 11, 5, Palette.LEAF)
        b.rect(6, 9, 2, 2, Palette.OUTLINE)
        b.rect(11, 9, 2, 2, Palette.OUTLINE)
        b.line(7, 12, 11, 12, Palette.OUTLINE)
        return b
    }

    /** Lunging plant: an open maw with fangs. */
    private fun snapper(): SpriteBrush {
        val b = SpriteBrush(20, 18)
        b.outlinedDisc(10, 9, 7, Palette.LEAF, Palette.LEAF_DARK)
        // Mouth cavity.
        b.ellipse(10, 9, 5, 3, Palette.MOUTH)
        b.line(5, 9, 15, 9, Palette.OUTLINE)
        // Fangs top and bottom.
        b.tri(7, 6, 9, 6, 8, 9, Palette.TOOTH)
        b.tri(11, 6, 13, 6, 12, 9, Palette.TOOTH)
        b.tri(8, 12, 10, 12, 9, 9, Palette.TOOTH)
        b.tri(12, 12, 14, 12, 13, 9, Palette.TOOTH)
        b.rect(3, 3, 2, 2, Palette.LEAF_LIGHT)
        b.rect(15, 3, 2, 2, Palette.LEAF_LIGHT)
        b.px(6, 4, Palette.RED)
        b.px(13, 4, Palette.RED)
        return b
    }

    /** Armoured plant in a pot, drops board hazards. */
    private fun thister(): SpriteBrush {
        val b = SpriteBrush(20, 24)
        // Spiky ball.
        for (index in 0 until 10) {
            val angle = index * (6.2832f / 10f)
            val outerX = 10 + (cos(angle) * 8f).toInt()
            val outerY = 9 + (sin(angle) * 8f).toInt()
            b.tri(10, 9, outerX, outerY, 10 + (cos(angle + 0.3f) * 5f).toInt(), 9 + (sin(angle + 0.3f) * 5f).toInt(), Palette.LEAF_DARK)
        }
        b.outlinedDisc(10, 9, 5, Palette.SLIME, Palette.LEAF_DARK)
        b.rect(8, 8, 2, 2, Palette.OUTLINE)
        b.rect(11, 8, 2, 2, Palette.OUTLINE)
        // Pot.
        b.tri(4, 15, 16, 15, 14, 23, Palette.POT)
        b.tri(16, 15, 4, 15, 6, 23, Palette.POT)
        b.rect(3, 14, 14, 2, Palette.POT_DARK)
        b.line(5, 23, 15, 23, Palette.POT_DARK)
        return b
    }

    /** Boss-summoned homing mine. */
    private fun bud(): SpriteBrush {
        val b = SpriteBrush(14, 14)
        b.outlinedDisc(7, 8, 5, Palette.SLIME, Palette.LEAF_DARK)
        for (index in 0 until 5) {
            val angle = Math.PI / 5 * index - 1.2
            val px = 7 + (cos(angle) * 5f).toInt()
            val py = 5 + (sin(angle) * 3f).toInt()
            b.disc(px, py, 2, Palette.PETAL)
        }
        b.rect(5, 8, 2, 2, Palette.OUTLINE)
        b.rect(9, 8, 2, 2, Palette.OUTLINE)
        b.px(4, 6, Palette.WHITE, 0.7f)
        return b
    }

    // ---------------------------------------------------------------------
    // Weapons and hazards
    // ---------------------------------------------------------------------

    /** Magic bone: shaft plus two knobs on each end. Tinted at draw time. */
    private fun bone(length: Int, thickness: Int): SpriteBrush {
        val b = SpriteBrush(length, thickness + 4)
        val centerY = (thickness + 4) / 2
        val radius = thickness / 2
        b.rect(radius + 1, centerY - radius + 1, length - (radius + 1) * 2, thickness - 1, Palette.BONE)
        for (endX in intArrayOf(radius + 1, length - radius - 2)) {
            b.disc(endX, centerY - radius + 1, radius, Palette.BONE)
            b.disc(endX, centerY + radius - 1, radius, Palette.BONE)
        }
        // Outline + shading to make it read against a dark background.
        // Shading along the shaft so the bone is not a flat slab.
        b.rect(2, centerY - 1, length - 4, 1, Palette.BONE_SHADE)
        b.line(3, centerY + radius - 1, length - 4, centerY + radius - 1, Palette.BONE_SHADE)
        return b
    }

    /** Gaster blaster: a floating bone skull; [open] fires the beam. */
    private fun skull(open: Boolean): SpriteBrush {
        val b = SpriteBrush(24, 22)
        // Cranium.
        b.outlinedDisc(11, 9, 8, Palette.BONE, Palette.OUTLINE)
        b.rect(3, 8, 17, 6, Palette.BONE)
        b.line(3, 14, 19, 14, Palette.OUTLINE)
        // Eye sockets: glowing cyan when firing.
        val socket = if (open) Palette.CYAN else Palette.OUTLINE
        b.rect(6, 7, 4, 4, socket)
        b.rect(13, 7, 4, 4, socket)
        if (open) {
            b.px(7, 8, Palette.WHITE)
            b.px(14, 8, Palette.WHITE)
        }
        // Nose notch.
        b.tri(10, 12, 12, 12, 11, 14, Palette.OUTLINE)
        // Teeth row.
        b.rect(5, 14, 14, 3, Palette.BONE)
        for (x in 6..18 step 2) b.line(x, 14, x, 16, Palette.BONE_SHADE)
        b.line(5, 17, 18, 17, Palette.OUTLINE)
        if (open) {
            // Lower jaw dropped, mouth cavity dark.
            b.rect(6, 17, 12, 3, Palette.OUTLINE)
            b.rect(7, 18, 10, 2, Color(0.05f, 0.25f, 0.45f, 1f))
            b.rect(6, 20, 12, 1, Palette.BONE)
            for (x in 8..16 step 2) b.px(x, 18, Palette.BONE)
        }
        // Side fins for a mechanical look.
        b.rect(1, 9, 2, 3, Palette.BONE_SHADE)
        b.rect(20, 9, 3, 3, Palette.BONE_SHADE)
        return b
    }

    private fun seed(): SpriteBrush {
        val b = SpriteBrush(8, 8)
        b.outlinedDisc(4, 4, 3, Color(0.42f, 0.34f, 0.26f, 1f), Palette.OUTLINE)
        b.px(3, 2, Palette.WHITE, 0.55f)
        b.px(5, 5, Palette.BLACK, 0.4f)
        return b
    }

    private fun petal(): SpriteBrush {
        val b = SpriteBrush(12, 8)
        b.ellipse(6, 4, 5, 3, Palette.PETAL)
        b.ellipse(5, 3, 3, 2, Palette.WHITE)
        b.px(2, 4, Palette.PETAL_DARK)
        b.px(10, 4, Palette.PETAL_DARK)
        b.line(1, 5, 11, 5, Palette.PETAL_DARK)
        return b
    }

    private fun spike(): SpriteBrush {
        val b = SpriteBrush(10, 16)
        b.tri(5, 0, 1, 14, 9, 14, Palette.BONE)
        b.tri(5, 3, 3, 14, 7, 14, Palette.BONE_SHADE)
        b.rect(2, 13, 6, 3, Palette.BONE_SHADE)
        b.line(5, 0, 5, 12, Palette.WHITE)
        return b
    }

    private fun vine(): SpriteBrush {
        val b = SpriteBrush(14, 22)
        for (row in 0 until 22) {
            val wobble = (sin(row * 0.55f) * 2f).toInt()
            b.rect(6 + wobble, row, 3, 1, Palette.LEAF)
            if (row % 5 == 0) {
                b.px(4 + wobble, row, Palette.LEAF_DARK)
                b.px(10 + wobble, row, Palette.LEAF_DARK)
            }
        }
        b.rect(5, 0, 5, 2, Palette.LEAF_LIGHT)
        return b
    }

    private fun heart(filled: Boolean): SpriteBrush {
        val b = SpriteBrush(11, 10)
        val color = if (filled) Palette.RED else Color(0.35f, 0.10f, 0.14f, 1f)
        b.disc(3, 3, 3, color)
        b.disc(8, 3, 3, color)
        b.tri(0, 4, 11, 4, 5, 10, color)
        b.rect(1, 3, 9, 3, color)
        if (filled) {
            b.px(3, 2, Palette.WHITE, 0.75f)
            b.px(2, 3, Palette.WHITE, 0.45f)
        }
        return b
    }

    /** The player's soul, drawn in the arena when the run ends. */
    private fun soul(): SpriteBrush {
        val b = SpriteBrush(13, 16)
        b.glow(6, 9, 6, Palette.BLUE_CORE)
        b.tri(6, 0, 2, 9, 10, 9, Palette.CYAN)
        b.disc(6, 10, 4, Palette.CYAN)
        b.disc(6, 10, 2, Palette.WHITE)
        return b
    }

    private fun glow(size: Int, color: Color): SpriteBrush {
        val b = SpriteBrush(size, size)
        b.glow(size / 2, size / 2, size / 2, color)
        return b
    }

    private fun shadow(): SpriteBrush {
        val b = SpriteBrush(22, 8)
        for (row in 0 until 8) {
            val normalized = (row - 4).toFloat() / 4f
            val half = (10 * kotlin.math.sqrt((1f - normalized * normalized).coerceAtLeast(0f))).toInt()
            for (column in 11 - half..11 + half) {
                b.px(column, row, Palette.BLACK, 0.35f)
            }
        }
        return b
    }

    private fun spark(): SpriteBrush {
        val b = SpriteBrush(9, 9)
        b.line(4, 0, 4, 8, Palette.WHITE)
        b.line(0, 4, 8, 4, Palette.WHITE)
        b.line(2, 2, 6, 6, Palette.CYAN_PALE)
        b.line(6, 2, 2, 6, Palette.CYAN_PALE)
        b.disc(4, 4, 1, Palette.WHITE)
        return b
    }

    private fun ringSprite(): SpriteBrush {
        val b = SpriteBrush(18, 18)
        b.ring(9, 9, 8, Palette.WHITE)
        b.ring(9, 9, 7, Palette.WHITE)
        return b
    }

    private fun puff(): SpriteBrush {
        val b = SpriteBrush(16, 16)
        b.disc(6, 8, 4, Palette.BONE_SHADE)
        b.disc(11, 7, 3, Palette.BONE_SHADE)
        b.disc(9, 11, 3, Palette.BONE_SHADE)
        b.glow(8, 8, 7, Palette.BONE_SHADE)
        return b
    }
}
