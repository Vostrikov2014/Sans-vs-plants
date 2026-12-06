package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.math.MathUtils
import kotlin.math.sin

/**
 * The menu background: night sky, snowfield silhouettes, drifting motes.
 * Deliberately cheap — a handful of flat quads and one small particle shower,
 * so the menus start instantly and use no assets.
 */
class Backdrop(private val atlas: ArtAtlas) {

    private class Mote(var x: Float, var y: Float, var speed: Float, var size: Float, var drift: Float, var phase: Float)

    private val motes = ArrayList<Mote>(80)
    private var viewWidth = 360f
    private var viewHeight = 640f
    private var time = 0f
    private val tint = Color(1f, 1f, 1f, 1f)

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
        val horizon = viewHeight * 0.74f
        solid(batch, 0f, 0f, viewWidth, viewHeight, SKY_TOP)
        solid(batch, 0f, viewHeight * 0.30f, viewWidth, viewHeight * 0.44f, SKY_MID)
        solid(batch, 0f, horizon - 40f, viewWidth, viewHeight - horizon + 40f, GROUND)

        // Rolling snow hills on the horizon.
        var index = 0
        while (index < 9) {
            val cx = (index / 8f) * viewWidth + sin(index * 1.9f) * 16f
            val radius = 34f + sin(index * 2.7f) * 14f
            tint.set(HILL)
            tint.a = 1f
            batch.color = tint
            batch.draw(atlas.region(Art.PIXEL), cx - radius, horizon - radius * 0.45f, radius * 2f, radius * 0.9f)
            index++
        }
        solid(batch, 0f, horizon, viewWidth, viewHeight - horizon, GROUND)

        // Motes, brighter near the top.
        for (m in motes) {
            tint.set(SNOW)
            tint.a = if (m.y < horizon * 0.6f) 0.5f else 0.22f
            solid(batch, m.x, m.y, m.size, m.size, tint)
        }

        // Slow aurora band for a bit of colour without any texture.
        tint.set(AURORA)
        tint.a = 0.10f + 0.05f * sin(time * 0.6f)
        solid(batch, 0f, viewHeight * 0.10f, viewWidth, viewHeight * 0.14f, tint)
        tint.a = 0.07f + 0.04f * sin(time * 0.43f + 2f)
        solid(batch, 0f, viewHeight * 0.18f, viewWidth, viewHeight * 0.10f, tint)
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
        private val SKY_TOP = Color(0.035f, 0.035f, 0.075f, 1f)
        private val SKY_MID = Color(0.055f, 0.07f, 0.13f, 1f)
        private val GROUND = Color(0.075f, 0.10f, 0.14f, 1f)
        private val HILL = Color(0.10f, 0.14f, 0.19f, 1f)
        private val SNOW = Color(0.85f, 0.92f, 1f, 1f)
        private val AURORA = Color(0.25f, 0.6f, 1f, 1f)
        private val BLACK = Color(0f, 0f, 0f, 1f)
    }
}
