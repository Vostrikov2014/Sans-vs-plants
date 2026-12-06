package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.core.BulletKind
import kotlin.math.cos
import kotlin.math.sin

/**
 * A pooled particle system: impacts, dust, bone trails, plant juice, screen
 * flashes. Fixed pool, zero allocation per frame.
 */
class ParticleField(private val capacity: Int = 320) {

    private class Particle {
        var alive = false
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var age = 0f
        var life = 1f
        var size = 2f
        var growth = 0f
        var rotation = 0f
        var spin = 0f
        var gravity = 0f
        var drag = 0f
        var additive = false
        val color = Color(1f, 1f, 1f, 1f)
        var region: TextureRegion? = null
    }

    private val pool = Array(capacity) { Particle() }
    private var cursor = 0

    /** Damage numbers and short labels floating up from a hit. */
    class Pop(val x: Float, val y: Float, val text: String, val color: Color, var age: Float, val big: Boolean)

    private val pops = ArrayList<Pop>(24)

    private fun obtain(): Particle? {
        // Round-robin overwrite: the oldest slot dies when the pool is full.
        for (attempt in 0 until capacity) {
            val candidate = pool[cursor]
            cursor = (cursor + 1) % capacity
            if (!candidate.alive) return candidate
            if (attempt > capacity / 2) return candidate
        }
        return pool[cursor]
    }

    fun spawn(
        x: Float,
        y: Float,
        region: TextureRegion,
        count: Int,
        speedMin: Float,
        speedMax: Float,
        size: Float,
        life: Float,
        color: Color,
        gravity: Float = 0f,
        drag: Float = 1.6f,
        additive: Boolean = false,
        spreadDegrees: Float = 360f,
        directionDegrees: Float = -90f,
        growth: Float = 0f,
        spin: Float = 0f,
    ) {
        repeat(count) {
            val p = obtain() ?: return
            val angle = if (spreadDegrees >= 360f) {
                MathUtils.random(0f, MathUtils.PI2)
            } else {
                (directionDegrees + MathUtils.random(-spreadDegrees, spreadDegrees)) * MathUtils.degreesToRadians
            }
            val speed = MathUtils.random(speedMin, speedMax)
            p.alive = true
            p.x = x
            p.y = y
            p.vx = cos(angle) * speed
            p.vy = sin(angle) * speed
            p.age = 0f
            p.life = life * MathUtils.random(0.75f, 1.25f)
            p.size = size * MathUtils.random(0.8f, 1.2f)
            p.growth = growth
            p.rotation = MathUtils.random(0f, 360f)
            p.spin = MathUtils.random(-spin, spin)
            p.gravity = gravity
            p.drag = drag
            p.additive = additive
            p.color.set(color)
            p.region = region
        }
    }

    fun update(dt: Float) {
        for (p in pool) {
            if (!p.alive) continue
            p.age += dt
            if (p.age >= p.life) {
                p.alive = false
                continue
            }
            p.vy += p.gravity * dt
            val damping = 1f - p.drag * dt
            p.vx *= damping
            p.vy *= damping
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.rotation += p.spin * dt
            p.size += p.growth * dt
        }
        val iterator = pops.iterator()
        while (iterator.hasNext()) {
            val pop = iterator.next()
            pop.age += dt
            if (pop.age > 0.95f) iterator.remove()
        }
    }

    fun addPop(x: Float, y: Float, text: String, color: Color, big: Boolean = false) {
        if (pops.size > 30) pops.removeAt(0)
        pops.add(Pop(x, y, text, Color(color), 0f, big))
    }

    /** Normal (straight-alpha) layer. */
    fun draw(batch: SpriteBatch) {
        for (p in pool) {
            if (!p.alive || p.additive) continue
            val region = p.region ?: continue
            val progress = p.age / p.life
            val alpha = if (progress < 0.15f) progress / 0.15f else 1f - (progress - 0.15f) / 0.85f
            tint.set(p.color)
            tint.a = alpha.coerceIn(0f, 1f)
            batch.color = tint
            val size = p.size
            batch.draw(region, p.x - size * 0.5f, p.y - size * 0.5f, size * 0.5f, size * 0.5f, size, size, 1f, 1f, p.rotation)
        }
        batch.color = WHITE
    }

    /** Additive layer for sparks and glows. */
    fun drawAdditive(batch: SpriteBatch) {
        for (p in pool) {
            if (!p.alive || !p.additive) continue
            val region = p.region ?: continue
            val progress = p.age / p.life
            val alpha = (1f - progress) * (1f - progress)
            tint.set(p.color)
            tint.a = alpha.coerceIn(0f, 1f)
            batch.color = tint
            val size = p.size
            batch.draw(region, p.x - size * 0.5f, p.y - size * 0.5f, size * 0.5f, size * 0.5f, size, size, 1f, 1f, p.rotation)
        }
        batch.color = WHITE
    }

    fun drawPops(font: PixelFont, batch: SpriteBatch, pixel: Float = 1.5f) {
        for (pop in pops) {
            val progress = pop.age / 0.95f
            val alpha = 1f - progress * progress
            val rise = pop.y - progress * 22f
            val size = if (pop.big) pixel * 1.7f else pixel
            font.draw(batch, pop.text, pop.x, rise - pop.age * 6f, size, pop.color, PixelFont.Align.CENTER, shadow = size * 0.7f, alpha = alpha)
        }
    }

    fun clear() {
        for (p in pool) p.alive = false
        pops.clear()
    }

    private val tint = Color(1f, 1f, 1f, 1f)

    companion object {
        private val WHITE = Color(1f, 1f, 1f, 1f)
    }
}

/** Named bursts so the renderer reads like a script of effects. */
object Effects {

    fun boneImpact(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float, blue: Boolean, critical: Boolean) {
        val color = if (blue) Palette.CYAN else Palette.BONE
        field.spawn(
            x, y, atlas.region(Art.SPARK), count = if (critical) 12 else 7,
            speedMin = 40f, speedMax = 150f, size = 5f, life = 0.32f,
            color = color, additive = true, gravity = 30f, spin = 240f, drag = 2.4f,
        )
        field.spawn(
            x, y, atlas.region(Art.DUST), count = if (critical) 9 else 5,
            speedMin = 25f, speedMax = 90f, size = 7f, life = 0.42f,
            color = color, gravity = 10f, drag = 2f,
        )
        if (critical) {
            field.spawn(
                x, y, atlas.region(Art.RING), count = 1,
                speedMin = 0f, speedMax = 1f, size = 10f, life = 0.3f,
                color = Palette.CYAN, growth = 90f, additive = true, drag = 0f,
            )
        }
    }

    fun plantHit(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float) {
        field.spawn(
            x, y, atlas.region(Art.DUST), count = 6,
            speedMin = 30f, speedMax = 110f, size = 5f, life = 0.3f,
            color = Palette.LEAF_LIGHT, gravity = 120f, drag = 1.2f,
        )
    }

    fun plantDeath(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float, big: Boolean) {
        val count = if (big) 26 else 12
        field.spawn(
            x, y, atlas.region(Art.PUFF), count = count / 2,
            speedMin = 20f, speedMax = if (big) 130f else 80f, size = if (big) 16f else 11f,
            life = 0.6f, color = Palette.BONE_SHADE, gravity = 40f, drag = 1.4f, growth = 12f,
        )
        field.spawn(
            x, y, atlas.region(Art.SPARK), count = count / 2,
            speedMin = 60f, speedMax = 190f, size = 6f, life = 0.45f,
            color = if (big) Palette.PETAL else Palette.LEAF_LIGHT, additive = true,
            gravity = 90f, spin = 300f,
        )
        if (big) {
            field.spawn(
                x, y, atlas.region(Art.RING), count = 1, speedMin = 0f, speedMax = 1f,
                size = 20f, life = 0.5f, color = Palette.WHITE, growth = 220f, additive = true, drag = 0f,
            )
        }
    }

    fun bulletDestroyed(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float, kind: BulletKind) {
        val color = when (kind) {
            BulletKind.SEED -> Palette.PETAL_DARK
            BulletKind.PETAL -> Palette.PETAL
            BulletKind.SPIKE -> Palette.BONE
            BulletKind.VINE -> Palette.LEAF
        }
        field.spawn(
            x, y, atlas.region(Art.SPARK), count = 5,
            speedMin = 40f, speedMax = 120f, size = 4f, life = 0.25f,
            color = color, additive = true, gravity = 60f,
        )
    }

    /** The skull is fully wound up: a contracting ring reads as "beam incoming". */
    fun blasterCharge(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float) {
        field.spawn(
            x, y, atlas.region(Art.RING), count = 1,
            speedMin = 0f, speedMax = 1f, size = 42f, life = 0.3f,
            color = Palette.CYAN, growth = -110f, additive = true, drag = 0f,
        )
        field.spawn(
            x, y, atlas.region(Art.SPARK), count = 6,
            speedMin = 12f, speedMax = 40f, size = 4f, life = 0.28f,
            color = Palette.CYAN_PALE, additive = true, drag = 4f, growth = -6f,
        )
    }

    fun blasterMuzzle(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float, angle: Float) {
        field.spawn(
            x, y, atlas.region(Art.GLOW_BLUE), count = 6,
            speedMin = 90f, speedMax = 260f, size = 12f, life = 0.3f,
            color = Palette.CYAN, additive = true, drag = 1.8f,
            directionDegrees = MathUtils.radiansToDegrees * angle, spreadDegrees = 16f,
        )
    }

    fun modeShift(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float) {
        field.spawn(
            x, y, atlas.region(Art.GLOW_BLUE), count = 18,
            speedMin = 40f, speedMax = 170f, size = 14f, life = 0.55f,
            color = Palette.CYAN, additive = true, gravity = -60f, drag = 1.1f,
        )
        field.spawn(
            x, y, atlas.region(Art.RING), count = 1, speedMin = 0f, speedMax = 1f,
            size = 16f, life = 0.45f, color = Palette.CYAN_PALE, growth = 260f, additive = true, drag = 0f,
        )
    }

    fun playerHurt(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float) {
        field.spawn(
            x, y, atlas.region(Art.SPARK), count = 14,
            speedMin = 60f, speedMax = 200f, size = 6f, life = 0.4f,
            color = Palette.RED, additive = true, gravity = 120f, spin = 200f,
        )
        field.spawn(
            x, y, atlas.region(Art.PUFF), count = 6,
            speedMin = 20f, speedMax = 70f, size = 12f, life = 0.5f,
            color = Palette.RED, gravity = 30f,
        )
    }

    fun boneTrail(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float, blue: Boolean) {
        field.spawn(
            x, y, atlas.region(Art.DUST), count = 1,
            speedMin = 0f, speedMax = 12f, size = 5f, life = 0.22f,
            color = if (blue) Palette.CYAN else Palette.BONE_SHADE,
            additive = true, drag = 3f,
        )
    }

    fun snow(atlas: ArtAtlas, field: ParticleField, x: Float, y: Float) {
        field.spawn(
            x, y, atlas.region(Art.DUST), count = 1,
            speedMin = 4f, speedMax = 16f, size = MathUtils.random(2f, 4.5f), life = MathUtils.random(1.6f, 3.4f),
            color = Palette.WHITE, gravity = 6f, drag = 0.15f,
        )
    }
}
