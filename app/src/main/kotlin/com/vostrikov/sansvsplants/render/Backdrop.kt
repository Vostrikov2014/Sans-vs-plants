package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import kotlin.math.abs
import kotlin.math.sin

/**
 * The menu background: the same open-air meadow the fight takes place in, seen wider and
 * quieter. Deliberately cheap - one baked sky column, one sun, a handful of tree, bush and
 * tuft sprites along two depth lines - so the menus start instantly and use no assets.
 */
class Backdrop(private val atlas: ArtAtlas) {

    private class Mote(var x: Float, var y: Float, var speed: Float, var size: Float, var drift: Float, var phase: Float)

    /** One scattered prop: a horizontal position, a size and a wind offset. */
    private class Prop(val nx: Float, val ny: Float, val scale: Float, val phase: Float)

    private val motes = ArrayList<Mote>(80)
    private val clouds = ArrayList<Prop>(5)
    private val trees = ArrayList<Prop>(12)
    private val bushes = ArrayList<Prop>(8)
    private val tufts = ArrayList<Prop>(22)
    private val blooms = ArrayList<Prop>(9)
    private var viewWidth = 360f
    private var viewHeight = 640f
    private var time = 0f
    private val tint = Color(1f, 1f, 1f, 1f)

    init {
        val scatter = kotlin.random.Random(0x5EED)
        fun fill(target: ArrayList<Prop>, count: Int, from: Float, to: Float, low: Float, high: Float) {
            val step = (to - from) / count
            repeat(count) { index ->
                target.add(
                    Prop(
                        nx = from + step * index + scatter.nextFloat() * step * 0.8f,
                        ny = low + scatter.nextFloat() * (high - low),
                        scale = 0.75f + scatter.nextFloat() * 0.6f,
                        phase = scatter.nextFloat() * 6.28f,
                    )
                )
            }
        }
        fill(clouds, 5, -0.05f, 1.05f, 0f, 1f)
        fill(trees, 12, -0.03f, 1.03f, 0f, 1f)
        fill(bushes, 8, -0.02f, 1.02f, 0f, 1f)
        fill(tufts, 22, -0.02f, 1.02f, 0f, 1f)
        fill(blooms, 9, 0f, 1f, 0f, 1f)
    }

    fun resize(width: Float, height: Float) {
        val first = motes.isEmpty()
        viewWidth = width
        viewHeight = height
        if (first) {
            repeat(80) {
                motes.add(
                    Mote(
                        x = MathUtils.random(width),
                        y = MathUtils.random(height),
                        speed = MathUtils.random(5f, 30f),
                        size = MathUtils.random(1.5f, 4f),
                        drift = MathUtils.random(-9f, 9f),
                        phase = MathUtils.random(0f, 6.28f),
                    )
                )
            }
        }
    }

    fun update(dt: Float) {
        time += dt
        for (m in motes) {
            m.y += m.speed * dt
            m.x += (m.drift + sin(time * 0.7f + m.phase) * 6f) * dt
            if (m.y > viewHeight + 4f) {
                m.y = -4f
                m.x = MathUtils.random(viewWidth)
            }
            if (m.x < -6f) m.x = viewWidth + 6f
            if (m.x > viewWidth + 6f) m.x = -6f
        }
    }

    fun draw(batch: SpriteBatch) {
        val b = batch
        val ground = viewHeight * 0.86f
        val horizon = ground - viewHeight * 0.26f

        // Sky and sun. The disc is anchored by its own centre, so making it smaller does not
        // drag it up into the corner of the frame the way anchoring the top edge used to.
        b.color = Color.WHITE
        b.draw(atlas.region(Art.SKY), 0f, 0f, viewWidth, ground)
        val sun = viewHeight * 0.30f
        val sunX = viewWidth * 0.76f
        val sunY = viewHeight * 0.32f
        b.draw(atlas.region(Art.SUN), sunX - sun * 0.5f, sunY - sun * 0.5f, sun, sun)
        tint.set(Palette.WHITE)
        tint.a = 0.32f + 0.05f * sin(time * 0.7f)
        b.color = tint
        val halo = sun * 2.3f
        b.draw(atlas.region(Art.GLOW_WHITE), sunX - halo * 0.5f, sunY - halo * 0.5f, halo, halo)

        // Clouds, each on its own slow lap around the sky, each with its own height and density:
        // the same reason the battle gives every cloud its own squash - one silhouette stamped five
        // times is a pattern, and a sky is not.
        val cloud = atlas.region(Art.CLOUD)
        for (c in clouds) {
            val w = viewHeight * 0.33f * c.scale
            val h = w * (cloud.regionHeight.toFloat() / cloud.regionWidth.toFloat()) *
                (0.82f + 0.3f * abs(sin(c.phase * 1.7f)))
            val wrapped = ((c.nx + time * 0.004f) % 1.2f) * (viewWidth + w * 2f) - w
            tint.set(Palette.WHITE)
            tint.a = 0.86f + 0.07f * abs(sin(c.phase * 2.3f))
            b.color = tint
            b.draw(cloud, wrapped, viewHeight * (0.02f + c.phase * 0.028f), w, h)
        }

        // Tree line on the far edge, then the meadow it stands in.
        drawRow(b, atlas.region(Art.TREE_FAR), trees, horizon, viewHeight * 0.15f, Palette.HILL, 0.9f, 1f)
        b.color = Palette.GRASS_DARK
        b.draw(atlas.region(Art.PIXEL), 0f, horizon, viewWidth, ground - horizon + 1f)
        tint.set(Palette.GRASS)
        tint.a = 0.55f
        b.color = tint
        b.draw(atlas.region(Art.PIXEL), 0f, horizon + (ground - horizon) * 0.4f, viewWidth, (ground - horizon) * 0.6f + 1f)
        drawRow(b, atlas.region(Art.TREE_NEAR), bushes, ground, viewHeight * 0.11f, Palette.CANOPY, 1f, 1f)
        drawRow(b, atlas.region(Art.BUSH), blooms, ground, viewHeight * 0.05f, Palette.CANOPY_LIGHT, 0.95f, 1f)

        // The grass lip and the soil below it: the same cut edge the battle draws.
        b.color = Palette.GRASS
        b.draw(atlas.region(Art.PIXEL), 0f, ground - viewHeight * 0.018f, viewWidth, viewHeight * 0.03f)
        b.color = Color.WHITE
        b.draw(atlas.region(Art.SOIL), 0f, ground, viewWidth, viewHeight - ground + 1f)
        drawRow(b, atlas.region(Art.GRASS), tufts, ground + viewHeight * 0.012f, viewHeight * 0.035f, Palette.GRASS_LIGHT, 1f, 1f)

        // Pollen drifting across the whole frame.
        val dust = atlas.region(Art.DUST)
        tint.set(0.98f, 0.95f, 0.8f, 1f)
        for (m in motes) {
            tint.a = if (m.y < horizon) 0.42f else 0.24f
            b.color = tint
            b.draw(dust, m.x, m.y, m.size, m.size)
        }

        // Warm haze along the horizon instead of the old aurora: it is daylight now.
        tint.set(Palette.SUN_GLOW)
        tint.a = 0.10f + 0.04f * sin(time * 0.5f)
        b.color = tint
        b.draw(atlas.region(Art.PIXEL), 0f, horizon - viewHeight * 0.05f, viewWidth, viewHeight * 0.10f)
        b.color = Color.WHITE
    }

    /**
     * A row of props standing with their base around [baseY], each [unit] tall and swaying
     * out of step with its neighbours. A prop's own ny lifts it up the meadow, which is what
     * makes a single band of sprites read as a field that recedes.
     */
    private fun drawRow(
        batch: SpriteBatch,
        region: TextureRegion,
        row: ArrayList<Prop>,
        baseY: Float,
        unit: Float,
        shade: Color,
        alpha: Float,
        size: Float,
    ) {
        val aspect = region.regionWidth.toFloat() / region.regionHeight.toFloat()
        for (p in row) {
            val h = unit * size * p.scale
            val w = h * aspect
            val y = baseY - p.ny * unit * 0.35f
            tint.set(shade)
            tint.a = alpha
            batch.color = tint
            batch.draw(
                region,
                p.nx * viewWidth - w * 0.5f, y - h,
                w * 0.5f, h * 0.9f,
                w, h, 1f, 1f,
                sin(time * 1.1f + p.phase) * 1.6f,
            )
        }
        batch.color = Color.WHITE
    }

    /** Dims everything that was drawn before, used behind overlays. */
    fun dim(batch: SpriteBatch, amount: Float) {
        if (amount <= 0f) return
        tint.set(BLACK)
        tint.a = amount.coerceIn(0f, 1f)
        solid(batch, 0f, 0f, viewWidth, viewHeight, tint)
        batch.color = Color.WHITE
    }

    private fun solid(batch: SpriteBatch, x: Float, y: Float, w: Float, h: Float, color: Color) {
        batch.color = color
        batch.draw(atlas.region(Art.PIXEL), x, y, w, h)
    }

    companion object {
        private val BLACK = Color(0f, 0f, 0f, 1f)
    }
}
