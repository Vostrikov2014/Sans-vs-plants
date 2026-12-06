package com.vostrikov.sansvsplants.render

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.math.MathUtils
import com.vostrikov.sansvsplants.core.Bone
import com.vostrikov.sansvsplants.core.BoneState
import com.vostrikov.sansvsplants.core.Bullet
import com.vostrikov.sansvsplants.core.BulletKind
import com.vostrikov.sansvsplants.core.Blaster
import com.vostrikov.sansvsplants.core.BlasterPhase
import com.vostrikov.sansvsplants.core.CombatMode
import com.vostrikov.sansvsplants.core.Enemy
import com.vostrikov.sansvsplants.core.EnemyKind
import com.vostrikov.sansvsplants.core.BattleSim
import com.vostrikov.sansvsplants.core.GameConfig
import com.vostrikov.sansvsplants.core.ViewLayout
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws one battle frame.
 *
 * Coordinate space: y-down, reference pixels, identical to [BattleSim], so no
 * transform is needed between simulation and presentation. The renderer owns the
 * [SpriteBatch], the camera, the screen shake / flash and the background.
 *
 * Draw order is layered deliberately: background, board, shadows, bodies,
 * straight-alpha effects, then every glow in a single additive pass.
 */
class BattleRenderer(private val atlas: ArtAtlas, private val font: PixelFont) {

    val batch = SpriteBatch()
    private val camera = OrthographicCamera()

    private var viewWidth = ViewLayout.REFERENCE_WIDTH
    private var viewHeight = 640f

    /** Decaying presentation-only state; never read by the simulation. */
    private var shake = 0f
    private var flash = 0f
    private val flashColor = Color(1f, 1f, 1f, 1f)
    private var backgroundPhase = 0f
    private var time = 0f

    /** Falling motes so the arena does not feel like a dead static image. */
    private class Mote(var x: Float, var y: Float, var speed: Float, var size: Float, var drift: Float)

    private val motes = ArrayList<Mote>(70)

    private val tmp = Color(1f, 1f, 1f, 1f)

    init {
        repeat(70) {
            motes.add(
                Mote(
                    x = MathUtils.random(viewWidth),
                    y = MathUtils.random(viewHeight),
                    speed = MathUtils.random(6f, 26f),
                    size = MathUtils.random(1.6f, 3.6f),
                    drift = MathUtils.random(-7f, 7f),
                )
            )
        }
    }

    fun resize(width: Float, height: Float) {
        viewWidth = width
        viewHeight = height
        camera.setToOrtho(true, width, height)
    }

    fun addShake(amount: Float) {
        shake = (shake + amount).coerceAtMost(11f)
    }

    fun addFlash(color: Color, amount: Float) {
        flashColor.set(color)
        flash = maxOf(flash, amount)
    }

    fun update(dt: Float) {
        time += dt
        backgroundPhase += dt
        shake *= 1f - (6.5f * dt).coerceAtMost(0.9f)
        if (shake < 0.05f) shake = 0f
        flash *= 1f - (4.2f * dt).coerceAtMost(0.9f)
        if (flash < 0.01f) flash = 0f
        for (m in motes) {
            m.y += m.speed * dt
            m.x += m.drift * dt
            if (m.y > viewHeight + 4f) {
                m.y = -4f
                m.x = MathUtils.random(viewWidth)
            }
            if (m.x < -4f) m.x = viewWidth + 4f
            if (m.x > viewWidth + 4f) m.x = -4f
        }
    }

    // ---------------------------------------------------------------------
    // Frame
    // ---------------------------------------------------------------------

    private fun beginFrame() {
        val ox = if (shake > 0f) MathUtils.random(-shake, shake) else 0f
        val oy = if (shake > 0f) MathUtils.random(-shake, shake) else 0f
        camera.position.set((viewWidth * 0.5f) + ox, (viewHeight * 0.5f) + oy, 0f)
        camera.update()
        batch.projectionMatrix = camera.combined
    }

    fun render(sim: BattleSim, field: ParticleField) {
        val player = sim.player
        beginFrame()

        // --- straight-alpha pass -------------------------------------------
        batch.begin()
        drawBackdrop(sim)
        drawBoard(sim)
        drawBullets(sim.bullets())
        for (e in sim.enemies()) drawEnemy(e)
        for (b in sim.blasters()) drawBlasterBody(b)
        for (bone in sim.bones()) drawBone(bone)
        if (player.alive) drawPlayer(sim)
        field.draw(batch)
        field.drawPops(font, batch, pixel = 1.4f)
        batch.end()

        // --- additive glow pass --------------------------------------------
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        batch.begin()
        drawGlow(sim)
        field.drawAdditive(batch)
        batch.end()
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)

        // --- full-screen tint ------------------------------------------------
        if (flash > 0f) {
            batch.begin()
            tmp.set(flashColor)
            tmp.a = flash * 0.8f
            drawSolid(batch, 0f, 0f, viewWidth, viewHeight, tmp)
            batch.end()
        }
    }

    // ---------------------------------------------------------------------
    // Background and board
    // ---------------------------------------------------------------------

    private fun drawBackdrop(sim: BattleSim) {
        val b = batch
        // Night sky: three stacked bands, cheapest possible gradient.
        drawSolid(b, 0f, 0f, viewWidth, viewHeight * 0.34f, COLOR_SKY_TOP)
        drawSolid(b, 0f, viewHeight * 0.34f, viewWidth, viewHeight * 0.30f, COLOR_SKY_MID)
        drawSolid(b, 0f, viewHeight * 0.64f, viewWidth, viewHeight * 0.36f, COLOR_SKY_BOTTOM)

        // Distant grass silhouettes: two rows of soft bumps.
        val hillsY = viewHeight * 0.66f
        var index = 0
        while (index < 12) {
            val cx = (index / 11f) * viewWidth + MathUtils.sin(index * 2.4f) * 12f
            val radius = 26f + MathUtils.sin(index * 1.7f) * 9f
            tmp.set(COLOR_HILL)
            tmp.a = 1f
            drawDisc(tmp, cx, hillsY + radius * 0.35f, radius)
            index++
        }
        drawSolid(b, 0f, hillsY + 6f, viewWidth, viewHeight - hillsY - 6f, COLOR_HILL)

        // Snow motes, brighter above the board.
        for (m in motes) {
            tmp.set(COLOR_SNOW)
            tmp.a = if (m.y < sim.arena.top) 0.55f else 0.22f
            drawSolid(b, m.x, m.y, m.size, m.size, tmp)
        }
    }

    /** The fighting board: a dark panel with a bone-white border. */
    private fun drawBoard(sim: BattleSim) {
        val a = sim.arena
        val b = batch
        drawSolid(b, a.left, a.top, a.width, a.height, COLOR_BOARD)
        val border = if (sim.player.mode == CombatMode.BLUE) COLOR_BORDER_BLUE else COLOR_BOARD_BORDER
        val t = 2f
        drawSolid(b, a.left - t, a.top - t, a.width + t * 2f, t, border)
        drawSolid(b, a.left - t, a.bottom, a.width + t * 2f, t, border)
        drawSolid(b, a.left - t, a.top, t, a.height, border)
        drawSolid(b, a.right, a.top, t, a.height, border)

        // Faint floor lines inside the board to sell the depth.
        tmp.set(COLOR_BOARD_LINE)
        var line = 1
        while (line < 4) {
            val y = a.top + a.height * (line / 4f)
            tmp.a = 0.10f + line * 0.05f
            drawSolid(b, a.left + 3f, y, a.width - 6f, 1f, tmp)
            line++
        }

        // Boss wave: a red pulse along the top of the board.
        if (sim.isBossAlive()) {
            val pulse = 0.25f + 0.2f * sin(backgroundPhase * 4f)
            tmp.set(COLOR_BOSS_LINE)
            tmp.a = pulse
            drawSolid(b, a.left - t, a.top - t - 2f, a.width + t * 2f, 2f, tmp)
        }
    }

    // ---------------------------------------------------------------------
    // Player
    // ---------------------------------------------------------------------

    private fun drawPlayer(sim: BattleSim) {
        val p = sim.player
        val b = batch
        val blue = p.mode == CombatMode.BLUE
        val bob = if (p.moving) sin(p.animTime * 13f) * 1.1f else sin(p.animTime * 3.1f) * 1.6f
        val sprite = when {
            p.hurtAnim > 0f -> Art.SANS_HURT
            p.throwAnim > 0f -> Art.SANS_THROW
            p.moving -> Art.SANS_RUN
            else -> Art.SANS_IDLE
        }
        val scale = 1.25f
        val region = atlas.region(sprite)
        val width = region.regionWidth * scale
        val height = region.regionHeight * scale
        val cx = p.x
        val cy = p.y + bob

        // Shadow stays glued to the board floor.
        drawCentered(atlas.region(Art.SHADOW), cx, sim.arena.bottom - 3f, 20f, 7f, COLOR_SHADOW)

        // Mercy invulnerability reads as a blink.
        var alpha = 1f
        if (p.invulnTimer > 0f) alpha = if (((p.invulnTimer * 14f).toInt()) % 2 == 0) 0.35f else 0.95f

        tmp.set(if (p.lastBreath) COLOR_PLAYER_LAST_BREATH else COLOR_PLAYER)
        tmp.a = alpha
        b.color = tmp
        b.draw(
            region,
            cx - width * 0.5f, cy - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            p.facing, 1f,
            if (p.hurtAnim > 0f) sin(p.hurtAnim * 40f) * 4f else 0f,
        )
        b.color = WHITE

        // The soul is visible through the jacket; it turns red after the hit.
        val soulRegion = atlas.region(Art.SOUL)
        tmp.set(if (p.lastBreath) Palette.RED else COLOR_SOUL)
        tmp.a = 0.75f + 0.25f * sin(p.animTime * 5f)
        b.color = tmp
        b.draw(soulRegion, cx - 4f, cy - 1f, 8f, 10f)
        b.color = WHITE
    }

    // ---------------------------------------------------------------------
    // Weapons
    // ---------------------------------------------------------------------

    private fun drawBone(bone: Bone) {
        val b = batch
        val region = atlas.region(if (bone.returningLong()) Art.BONE_SHORT else Art.BONE)
        val scale = 1f
        val width = region.regionWidth * scale
        val height = region.regionHeight * scale
        tmp.set(if (bone.blue) COLOR_BLUE_BONE else COLOR_BONE_TINT)
        // A bone coming back is caught in the light of the hand: slightly brighter.
        if (bone.state == BoneState.RETURNING) tmp.mul(1.15f)
        b.color = tmp
        b.draw(
            region,
            bone.x - width * 0.5f, bone.y - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            1f, 1f,
            MathUtils.radiansToDegrees * bone.angle,
        )
        b.color = WHITE
    }

    private fun Bone.returningLong(): Boolean = state == BoneState.CAUGHT || state == BoneState.LOST

    private fun drawBlasterBody(blaster: Blaster) {
        val b = batch
        val firing = blaster.phase == BlasterPhase.FIRE
        val region = atlas.region(if (firing || blaster.jawOpen > 0.6f) Art.SKULL_FIRE else Art.SKULL)
        val growth = when (blaster.phase) {
            BlasterPhase.CHARGE -> 0.72f + 0.28f * (1f - (blaster.timer / GameConfig.Default.blasterChargeTime).coerceIn(0f, 1f))
            BlasterPhase.FADE -> 1f
            else -> 1f
        }
        val width = region.regionWidth * growth
        val height = region.regionHeight * growth
        var alpha = 1f
        if (blaster.phase == BlasterPhase.FADE) alpha = (blaster.timer / GameConfig.Default.blasterFadeTime).coerceIn(0f, 1f)
        tmp.set(COLOR_SKULL_TINT)
        tmp.a = alpha
        b.color = tmp
        b.draw(
            region,
            blaster.x - width * 0.5f, blaster.y - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            1f, 1f, MathUtils.radiansToDegrees * blaster.angle * 0.25f,
        )
        b.color = WHITE
    }

    // ---------------------------------------------------------------------
    // Enemies
    // ---------------------------------------------------------------------

    private fun drawEnemy(e: Enemy) {
        val b = batch
        val region = atlas.region(regionFor(e))
        val target = e.radius * 2.35f
        var scale = (target / region.regionWidth).coerceAtLeast(0.4f)
        var alpha = 1f

        if (e.spawnGrace > 0f) {
            // Rises into the band: fade + squash.
            val t = 1f - (e.spawnGrace / 0.55f).coerceIn(0f, 1f)
            alpha = t
            scale *= 0.7f + 0.3f * t
        }
        if (e.dying) {
            val t = (e.deathTimer / 0.42f).coerceIn(0f, 1f)
            alpha = t
            scale *= 0.6f + 0.4f * t
        }
        val width = region.regionWidth * scale
        val height = region.regionHeight * scale
        val wobble = if (e.kind == EnemyKind.SNAPPER && e.telegraph > 0f) sin(time * 45f) * 2.5f else 0f
        val rotation = when {
            e.dying -> MathUtils.radiansToDegrees * e.spin
            e.kind == EnemyKind.BUD -> MathUtils.radiansToDegrees * e.spin * 0.35f
            else -> 0f
        }

        if (!e.dying && e.spawnGrace <= 0f) {
            drawCentered(atlas.region(Art.SHADOW), e.x, e.y + e.radius * 1.5f, e.radius * 1.5f, e.radius * 0.55f, COLOR_SHADOW)
        }

        tmp.set(if (e.hitFlash > 0f) COLOR_HIT_FLASH else enemyTint(e))
        tmp.a = alpha
        b.color = tmp
        b.draw(
            region,
            e.x - width * 0.5f + wobble, e.y - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            1f, 1f, rotation,
        )
        b.color = WHITE

        if (e.stunTimer > 0f) {
            // Dizzy ring of sparks above the plant.
            tmp.set(COLOR_STUN)
            tmp.a = (e.stunTimer / 0.45f).coerceIn(0f, 1f)
            for (i in 0 until 3) {
                val angle = time * 7f + i * 2.09f
                drawSolid(
                    b,
                    e.x + cos(angle) * e.radius * 0.9f - 1.5f,
                    e.y - e.radius * 1.15f + sin(angle) * 3f,
                    3f, 3f, tmp,
                )
            }
            b.color = WHITE
        }

        if (e.telegraph > 0f) drawTelegraph(e)
        if (!e.dying && e.spawnGrace <= 0f && (e.isBoss || e.hpFraction() < 0.999f)) drawEnemyHp(e, width)
    }

    private fun enemyTint(e: Enemy): Color = when {
        e.isBoss && e.phase >= 1 -> COLOR_BOSS_ENRAGED
        e.isBoss -> COLOR_BOSS
        else -> WHITE
    }

    private fun regionFor(e: Enemy): String = when (e.kind) {
        EnemyKind.SPROUT -> Art.SPROUT
        EnemyKind.SNAPPER -> Art.SNAPPER
        EnemyKind.THISTER -> Art.THISTER
        EnemyKind.BUD -> Art.BUD
        EnemyKind.FLOWER_KING -> if (e.phase >= 1) Art.FLOWER_ANGRY else Art.FLOWER
    }

    /** Flashing outline that warns the player one beat before an attack. */
    private fun drawTelegraph(e: Enemy) {
        val b = batch
        val t = ((sin(time * 26f) + 1f) * 0.5f)
        tmp.set(COLOR_TELEGRAPH)
        tmp.a = 0.3f + 0.5f * t
        b.color = tmp
        val size = e.radius * 2.6f
        b.draw(atlas.region(Art.RING), e.x - size * 0.5f, e.y - size * 0.5f, size, size)
        b.color = WHITE
        font.draw(b, "!", e.x, e.y - e.radius * 1.9f - 8f, 1.4f, COLOR_TELEGRAPH, PixelFont.Align.CENTER, alpha = tmp.a)
    }

    private fun drawEnemyHp(e: Enemy, bodyWidth: Float) {
        val fraction = e.hpFraction()
        if (fraction >= 0.999f && !e.isBoss) return
        val b = batch
        val width = if (e.isBoss) e.radius * 3.2f else bodyWidth.coerceAtMost(34f)
        val y = e.y - e.radius * 1.6f - 7f
        drawSolid(b, e.x - width * 0.5f - 1f, y - 1f, width + 2f, 5f, COLOR_BAR_BACK)
        drawSolid(b, e.x - width * 0.5f, y, width * fraction, 3f, if (e.isBoss) COLOR_BOSS_BAR else COLOR_BAR_FILL)
        b.color = WHITE
    }

    // ---------------------------------------------------------------------
    // Bullets
    // ---------------------------------------------------------------------

    private fun drawBullets(bullets: List<Bullet>) {
        val b = batch
        for (bullet in bullets) {
            val region = atlas.region(regionFor(bullet.kind))
            val size = bullet.radius * 2.4f
            var alpha = 1f
            var tint = WHITE
            if (bullet.telegraph > 0f) {
                // Warning marker only: the shot is not live yet.
                tmp.set(COLOR_TELEGRAPH)
                tmp.a = 0.25f + 0.35f * (1f - bullet.telegraph / 0.62f).coerceIn(0f, 1f)
                b.color = tmp
                b.draw(atlas.region(Art.RING), bullet.x - size * 0.6f, bullet.y - size * 0.6f, size * 1.2f, size * 1.2f)
                b.color = WHITE
                if (!bullet.stationary) alpha = 0.4f else continue
            }
            if (bullet.kind == BulletKind.SPIKE) tint = COLOR_SPIKE
            if (bullet.kind == BulletKind.VINE) tint = COLOR_VINE
            if (bullet.kind == BulletKind.PETAL) tint = COLOR_PETAL
            tmp.set(tint)
            tmp.a *= alpha
            if (bullet.life > bullet.maxLife - 0.4f) tmp.a *= ((bullet.maxLife - bullet.life) / 0.4f).coerceIn(0f, 1f)
            b.color = tmp
            val rotation = if (bullet.stationary) 0f else MathUtils.radiansToDegrees * (bullet.angle + bullet.spin * 0.4f)
            b.draw(
                region,
                bullet.x - size * 0.5f, bullet.y - size * 0.5f,
                size * 0.5f, size * 0.5f,
                size, size * if (bullet.kind == BulletKind.SPIKE) 1.25f else 1f,
                1f, 1f, rotation,
            )
        }
        b.color = WHITE
    }

    private fun regionFor(kind: BulletKind): String = when (kind) {
        BulletKind.SEED -> Art.SEED
        BulletKind.PETAL -> Art.PETAL
        BulletKind.SPIKE -> Art.SPIKE
        BulletKind.VINE -> Art.VINE
    }

    // ---------------------------------------------------------------------
    // Glows (additive pass)
    // ---------------------------------------------------------------------

    private fun drawGlow(sim: BattleSim) {
        val b = batch
        val player = sim.player

        if (player.alive) {
            // Eye flame only burns in the second form; last breath keeps a spark.
            if (player.mode == CombatMode.BLUE) {
                val flame = atlas.region(Art.EYE_FLAME)
                val flicker = 1f + sin(time * 34f) * 0.08f
                val width = flame.regionWidth * 1.1f * flicker
                val height = flame.regionHeight * 1.1f * flicker
                tmp.set(COLOR_EYE)
                tmp.a = 0.95f
                b.color = tmp
                val eyeX = player.x + player.facing * 2.2f
                val eyeY = player.y - 6.5f
                b.draw(flame, eyeX - width * 0.5f, eyeY - height * 0.5f, width * 0.5f, height * 0.5f, width, height, player.facing, 1f, 0f)
                drawCentered(atlas.region(Art.GLOW_BLUE), eyeX, eyeY, 26f * flicker, 26f * flicker, COLOR_EYE_GLOW)
            } else if (player.lastBreath) {
                drawCentered(atlas.region(Art.GLOW_BLUE), player.x, player.y, 20f, 20f, COLOR_SOUL_GLOW_WEAK)
            }
            if (player.modeFlash > 0f) {
                val t = player.modeFlash / 0.5f
                drawCentered(atlas.region(Art.RING), player.x, player.y, 30f + (1f - t) * 46f, 30f + (1f - t) * 46f, tmp.set(COLOR_MODE_RING, t))
            }
        }

        for (bone in sim.bones()) {
            val glow = if (bone.blue) Art.GLOW_BLUE else Art.GLOW_WHITE
            val size = 20f + (if (bone.state == BoneState.RETURNING) 6f else 0f)
            drawCentered(atlas.region(glow), bone.x, bone.y, size, size, if (bone.blue) COLOR_BONE_GLOW_BLUE else COLOR_BONE_GLOW_WHITE)
        }

        for (blaster in sim.blasters()) drawBeam(blaster)

        for (e in sim.enemies()) {
            if (e.dying || e.spawnGrace > 0f) continue
            if (e.isBoss) {
                drawCentered(atlas.region(Art.GLOW_WHITE), e.x, e.y, e.radius * 4.4f, e.radius * 4.4f, if (e.phase >= 1) COLOR_BOSS_GLOW_ANGRY else COLOR_BOSS_GLOW)
            }
            if (e.hitFlash > 0f) {
                drawCentered(atlas.region(Art.GLOW_WHITE), e.x, e.y, e.radius * 3f, e.radius * 3f, tmp.set(WHITE, e.hitFlash / 0.16f * 0.7f))
            }
        }

        for (bullet in sim.bullets()) {
            if (bullet.telegraph > 0f && !bullet.stationary) continue
            val glow = if (bullet.kind == BulletKind.SPIKE) Art.GLOW_BLUE else Art.GLOW_WHITE
            drawCentered(atlas.region(glow), bullet.x, bullet.y, bullet.radius * 3.4f, bullet.radius * 3.4f, COLOR_BULLET_GLOW)
        }
        b.color = WHITE
    }

    /** The blue beam of a firing skull: a hot core plus a soft halo. */
    private fun drawBeam(blaster: Blaster) {
        if (blaster.phase != BlasterPhase.FIRE) return
        val cfg = GameConfig.Default
        val b = batch
        val progress = 1f - (blaster.timer / cfg.blasterFireTime).coerceIn(0f, 1f)
        val envelope = if (progress < 0.15f) progress / 0.15f else if (progress > 0.8f) (1f - progress) / 0.2f else 1f
        val length = cfg.blasterBeamLength
        val width = cfg.blasterBeamWidth * (0.85f + 0.3f * envelope)
        val degrees = MathUtils.radiansToDegrees * blaster.angle

        tmp.set(COLOR_BEAM_HALO)
        tmp.a = 0.55f * envelope
        drawRotated(atlas.region(Art.GLOW_BLUE), blaster.x, blaster.y, length, width * 3.4f, degrees, tmp)

        tmp.set(COLOR_BEAM_CORE)
        tmp.a = envelope
        drawRotated(atlas.region(Art.PIXEL), blaster.x, blaster.y, length, width, degrees, tmp)

        tmp.set(WHITE)
        tmp.a = envelope
        drawRotated(atlas.region(Art.PIXEL), blaster.x, blaster.y, length, width * 0.34f, degrees, tmp)
        b.color = WHITE
    }

    // ---------------------------------------------------------------------
    // Low-level helpers
    // ---------------------------------------------------------------------

    private fun drawSolid(batch: SpriteBatch, x: Float, y: Float, w: Float, h: Float, color: Color) {
        batch.color = color
        batch.draw(atlas.region(Art.PIXEL), x, y, w, h)
    }

    private fun drawCentered(region: TextureRegion, cx: Float, cy: Float, w: Float, h: Float, color: Color) {
        batch.color = color
        batch.draw(region, cx - w * 0.5f, cy - h * 0.5f, w, h)
    }

    /** A soft, flattened disc used for the background hills. */
    private fun drawDisc(color: Color, cx: Float, cy: Float, radius: Float) {
        batch.color = color
        batch.draw(atlas.region(Art.PIXEL), cx - radius, cy - radius * 0.6f, radius * 2f, radius * 1.2f)
        batch.color = WHITE
    }

    private fun drawRotated(region: TextureRegion, x: Float, y: Float, length: Float, thickness: Float, degrees: Float, color: Color) {
        batch.color = color
        // Origin on the skull's mouth so the beam grows out of it.
        batch.draw(
            region,
            x, y - thickness * 0.5f,
            0f, thickness * 0.5f,
            length, thickness,
            1f, 1f, degrees,
        )
    }

    /** Keeps the colour object reusable: returns it so calls read in one line. */
    private fun Color.set(source: Color, alpha: Float): Color {
        set(source)
        a = alpha
        return this
    }

    fun dispose() {
        batch.dispose()
    }

    companion object {
        private val WHITE = Color(1f, 1f, 1f, 1f)
        private val COLOR_SKY_TOP = Color(0.043f, 0.043f, 0.086f, 1f)
        private val COLOR_SKY_MID = Color(0.063f, 0.078f, 0.137f, 1f)
        private val COLOR_SKY_BOTTOM = Color(0.055f, 0.078f, 0.11f, 1f)
        private val COLOR_HILL = Color(0.078f, 0.114f, 0.129f, 1f)
        private val COLOR_SNOW = Color(0.82f, 0.9f, 1f, 1f)
        private val COLOR_BOARD = Color(0.035f, 0.035f, 0.06f, 0.92f)
        private val COLOR_BOARD_BORDER = Color(0.93f, 0.95f, 0.98f, 1f)
        private val COLOR_BORDER_BLUE = Color(0.47f, 0.9f, 1f, 1f)
        private val COLOR_BOARD_LINE = Color(0.6f, 0.7f, 0.9f, 1f)
        private val COLOR_BOSS_LINE = Color(1f, 0.33f, 0.4f, 1f)
        private val COLOR_SHADOW = Color(0f, 0f, 0f, 0.45f)
        private val COLOR_PLAYER = Color(1f, 1f, 1f, 1f)
        private val COLOR_PLAYER_LAST_BREATH = Color(1f, 0.86f, 0.9f, 1f)
        private val COLOR_SOUL = Color(0.6f, 0.85f, 1f, 1f)
        private val COLOR_SOUL_GLOW_WEAK = Color(0.3f, 0.55f, 0.95f, 0.35f)
        private val COLOR_BONE_TINT = Color(1f, 1f, 1f, 1f)
        private val COLOR_BLUE_BONE = Color(0.55f, 0.88f, 1f, 1f)
        private val COLOR_BONE_GLOW_WHITE = Color(0.75f, 0.8f, 0.95f, 0.30f)
        private val COLOR_BONE_GLOW_BLUE = Color(0.35f, 0.75f, 1f, 0.45f)
        private val COLOR_SKULL_TINT = Color(1f, 1f, 1f, 1f)
        private val COLOR_HIT_FLASH = Color(1f, 0.75f, 0.75f, 1f)
        private val COLOR_STUN = Color(0.55f, 0.9f, 1f, 1f)
        private val COLOR_TELEGRAPH = Color(1f, 0.85f, 0.35f, 1f)
        private val COLOR_BAR_BACK = Color(0.05f, 0.05f, 0.1f, 0.85f)
        private val COLOR_BAR_FILL = Color(0.45f, 0.9f, 0.45f, 1f)
        private val COLOR_BOSS = Color(1f, 1f, 1f, 1f)
        private val COLOR_BOSS_ENRAGED = Color(1f, 0.7f, 0.75f, 1f)
        private val COLOR_BOSS_BAR = Color(1f, 0.4f, 0.5f, 1f)
        private val COLOR_BOSS_GLOW = Color(1f, 0.85f, 0.4f, 0.22f)
        private val COLOR_BOSS_GLOW_ANGRY = Color(1f, 0.35f, 0.4f, 0.3f)
        private val COLOR_SPIKE = Color(0.95f, 0.97f, 1f, 1f)
        private val COLOR_VINE = Color(0.85f, 1f, 0.85f, 1f)
        private val COLOR_PETAL = Color(1f, 0.95f, 0.8f, 1f)
        private val COLOR_BULLET_GLOW = Color(0.85f, 0.9f, 1f, 0.18f)
        private val COLOR_EYE = Color(0.55f, 0.9f, 1f, 1f)
        private val COLOR_EYE_GLOW = Color(0.2f, 0.6f, 1f, 0.5f)
        private val COLOR_MODE_RING = Color(0.5f, 0.85f, 1f, 1f)
        private val COLOR_BEAM_CORE = Color(0.62f, 0.92f, 1f, 1f)
        private val COLOR_BEAM_HALO = Color(0.16f, 0.5f, 1f, 1f)
    }
}
