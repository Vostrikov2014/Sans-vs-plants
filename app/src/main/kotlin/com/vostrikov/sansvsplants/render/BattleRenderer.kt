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
import com.vostrikov.sansvsplants.core.Player
import com.vostrikov.sansvsplants.core.Pickup
import com.vostrikov.sansvsplants.core.SwingPhase
import com.vostrikov.sansvsplants.core.ViewLayout
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Draws one battle frame.
 *
 * Coordinate space: y-down, reference pixels, identical to [BattleSim], so no
 * transform is needed between simulation and presentation. The renderer owns the
 * [SpriteBatch], the camera, the screen shake / flash and the background.
 *
 * Draw order is layered deliberately: background, board, shadows, bodies, straight-alpha
 * effects, then every glow in a single additive pass. The one exception is the sun's corona,
 * which is added inside the background - see [drawSunCorona].
 */
class BattleRenderer(private val atlas: ArtAtlas, private val font: PixelFont) {

    val batch = SpriteBatch()
    private val camera = OrthographicCamera()

    private var viewWidth = ViewLayout.DEFAULT_WIDTH
    private var viewHeight = ViewLayout.REFERENCE_HEIGHT

    /** Decaying presentation-only state; never read by the simulation. */
    private var shake = 0f
    private var flash = 0f
    private val flashColor = Color(1f, 1f, 1f, 1f)
    private var backgroundPhase = 0f
    private var time = 0f

    /** Falling motes so the arena does not feel like a dead static image. */
    private class Mote(var x: Float, var y: Float, var speed: Float, var size: Float, var drift: Float)

    private val motes = ArrayList<Mote>(70)

    /**
     * One placed piece of scenery. [nx] is a fraction of the view width, so the whole
     * scene is re-laid-out on a resize instead of being cropped or stretched; [phase] is
     * what desynchronises the wind sway between neighbouring props.
     */
    private class Prop(val nx: Float, val scale: Float, val phase: Float)

    /**
     * A plant's own motion clock. It has to outlive the frame: a lean that is driven by a spring and
     * a chomp that holds for a fifth of a second are both things that happen over several frames, and
     * rebuilding the clock every frame would leave every plant frozen in whatever its first frame
     * looked like. [stamp] is the frame it was last drawn on, which is how a plant that left the
     * board stops taking up a record.
     */
    private class PlantRecord(val motion: PlantMotion) {
        var stamp = 0
    }

    private val plants = HashMap<Int, PlantRecord>()
    private var plantStamp = 0

    private val clouds = ArrayList<Prop>(5)
    private val farTrees = ArrayList<Prop>(14)
    private val midTrees = ArrayList<Prop>(6)
    private val nearTrees = ArrayList<Prop>(3)
    private val bushes = ArrayList<Prop>(7)
    private val tufts = ArrayList<Prop>(30)
    private val blooms = ArrayList<Prop>(11)
    private val stones = ArrayList<Prop>(5)

    /**
     * Where the sun ended up this frame: the corona hangs on it, and it is the direction the
     * shadow of every cloud falls away from.
     */
    private var sunX = 0f
    private var sunY = 0f
    private var sunSize = 0f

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
        // Scatter the scenery once, from a fixed seed: the same meadow on every run, because
        // a background that rearranges itself between waves reads as a bug.
        val scatter = kotlin.random.Random(0xC0FFEE)
        fun fill(target: ArrayList<Prop>, count: Int, from: Float, to: Float, min: Float, max: Float) {
            val step = (to - from) / count
            repeat(count) { index ->
                val nx = from + step * index + scatter.nextFloat() * step * 0.7f
                val scale = min + scatter.nextFloat() * (max - min)
                target.add(Prop(nx, scale, scatter.nextFloat() * 6.28f))
            }
        }
        fill(clouds, 5, -0.05f, 1.05f, 0.85f, 1.5f)
        fill(farTrees, 14, -0.03f, 1.03f, 0.75f, 1.15f)
        fill(midTrees, 6, 0.02f, 0.99f, 0.95f, 1.25f)
        // Three full-size trees frame the view; none of them stands in the lane the plants
        // come down, so a canopy never hides an incoming seed.
        nearTrees.add(Prop(0.03f, 1.75f, 0.4f))
        nearTrees.add(Prop(0.30f, 1.5f, 2.6f))
        nearTrees.add(Prop(1.02f, 1.9f, 4.9f))
        fill(bushes, 7, 0.04f, 0.70f, 1.05f, 1.5f)
        fill(tufts, 30, -0.01f, 1.01f, 0.7f, 1.6f)
        fill(blooms, 11, 0f, 0.70f, 0.8f, 1.3f)
        fill(stones, 5, 0f, 0.70f, 0.8f, 1.4f)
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
        plantStamp++
        for (e in sim.enemies()) drawEnemy(e, player)
        plants.values.removeAll { it.stamp < plantStamp }
        drawPickups(sim.pickups())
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
        val ground = sim.arena.bottom
        val k = viewHeight / ViewLayout.REFERENCE_HEIGHT
        val horizon = ground - 74f * k

        // --- sky -------------------------------------------------------------
        // One baked column, stretched: a gradient costs a single quad and, supersampled
        // the way it is baked, it has no visible steps.
        b.color = WHITE
        b.draw(atlas.region(Art.SKY), 0f, 0f, viewWidth, ground)

        // --- sun -------------------------------------------------------------
        // The quad is measured against the sky it hangs in: at 104 units the sun took 43% of
        // the frame height and out-lit everything on the board. The corona below is tied to
        // this number, so shrinking the disc shrinks the halo with it.
        sunSize = 72f * k
        sunX = viewWidth * 0.45f
        sunY = 70f * k
        b.color = WHITE
        b.draw(atlas.region(Art.SUN), sunX - sunSize * 0.5f, sunY - sunSize * 0.5f, sunSize, sunSize)
        drawSunCorona()
        drawClouds(b, k)

        // --- the far ridge ---------------------------------------------------
        val bush = atlas.region(Art.BUSH)
        tmp.set(Palette.HILL_FAR)
        b.color = tmp
        var ridge = 0
        while (ridge < 13) {
            val cx = (ridge / 12f) * viewWidth + sin(ridge * 1.7f) * 12f * k
            val r = (46f + sin(ridge * 2.31f) * 16f) * k
            b.draw(bush, cx - r, horizon - r * 0.55f + 12f * k, r * 2f, r * 0.95f)
            ridge++
        }
        // Haze over the ridge: the cheapest depth cue in the scene.
        tmp.set(Palette.SKY_HAZE)
        tmp.a = 0.42f
        drawSolid(b, -2f, horizon - 30f * k, viewWidth + 4f, 58f * k, tmp)

        // --- the tree lines ----------------------------------------------------
        drawTrees(b, farTrees, atlas.region(Art.TREE_FAR), horizon + 8f * k, k, Palette.HILL, 0.9f, 1.15f)
        drawTrees(b, midTrees, atlas.region(Art.TREE_NEAR), horizon + 22f * k, k, Palette.CANOPY_DARK, 0.96f, 1.05f)

        // --- the meadow -------------------------------------------------------
        tmp.set(Palette.GRASS_DARK)
        b.color = tmp
        b.draw(atlas.region(Art.PIXEL), 0f, horizon + 16f * k, viewWidth, ground - horizon + 2f)
        tmp.set(Palette.GRASS)
        tmp.a = 0.5f
        b.color = tmp
        b.draw(atlas.region(Art.PIXEL), 0f, horizon + (ground - horizon) * 0.55f, viewWidth, (ground - horizon) * 0.45f + 2f)
        tmp.set(Palette.GRASS_LIGHT)
        tmp.a = 0.2f
        b.color = tmp
        b.draw(atlas.region(Art.PIXEL), 0f, ground - 26f * k, viewWidth, 26f * k)

        // The shade the clouds cast comes before what grows in the meadow, so the grass, the
        // bushes and the flowers stay lit on top of it instead of being darkened by a blob that
        // floats in front of them.
        drawCloudShadows(b, k, horizon, ground)

        // --- what grows in it --------------------------------------------------
        drawScatter(b, stones, atlas.region(Art.ROCK), horizon, ground, k, Palette.STONE, 1.15f, 0f)
        drawScatter(b, bushes, atlas.region(Art.BUSH), horizon, ground, k, Palette.CANOPY, 1.25f, 0.9f)
        drawScatter(b, blooms, atlas.region(Art.FLOWER_SMALL), horizon, ground, k, Palette.PETAL, 1.05f, 2.8f)
        drawScatter(b, tufts, atlas.region(Art.GRASS), horizon, ground, k, Palette.GRASS, 1.25f, 3.6f)
        // The full-size trees come last so their canopies overlap the ridge and the bushes
        // they stand in front of.
        drawTrees(b, nearTrees, atlas.region(Art.TREE_NEAR), ground + 3f * k, k, Palette.CANOPY, 1f, 1.55f)

        // --- the lip the feet rest on ------------------------------------------
        b.color = WHITE
        b.draw(atlas.region(Art.SOIL), 0f, ground, viewWidth, viewHeight - ground + 1f)
        tmp.set(Palette.GRASS)
        b.color = tmp
        b.draw(atlas.region(Art.PIXEL), 0f, ground - 4f * k, viewWidth, 6f * k)
        tmp.set(Palette.GRASS_LIGHT)
        tmp.a = 0.95f
        b.color = tmp
        b.draw(atlas.region(Art.PIXEL), 0f, ground - 4.6f * k, viewWidth, 1.8f * k)

        // --- pollen ------------------------------------------------------------
        val dust = atlas.region(Art.DUST)
        tmp.set(COLOR_POLLEN)
        for (m in motes) {
            tmp.a = if (m.y < horizon) 0.42f else 0.24f
            b.color = tmp
            b.draw(dust, m.x, m.y, m.size, m.size)
        }

        // The thumb column: a darker plate so the buttons never read as game objects.
        val columnX = viewWidth * ViewLayout.CONTROLS_LEFT
        tmp.set(COLOR_CONTROL_PANEL)
        drawSolid(b, columnX, 0f, viewWidth - columnX, viewHeight, tmp)
        drawSolid(b, columnX - 1f, 0f, 1f, viewHeight, COLOR_CONTROL_EDGE)
        b.color = WHITE
    }

    /**
     * The sun's corona, burned additively into the sky - but here, in the middle of the
     * backdrop, instead of in the glow pass at the end of the frame.
     *
     * Light has to be added, not alpha-blended, or it stops reading as light: a near-white blob
     * painted over the blue sky only ever greys it, and the sun's own rays lost their contrast
     * against it. Additive blending is also exactly what made a cloud drifting past the sun look
     * like it was behind the sun: the halo burned through the cloud that was already covering the
     * disc. So the glow keeps its blending and loses its place - it is added over the disc, whose
     * rays it is meant to brighten, while the clouds, painted straight afterwards, cover it.
     *
     * That costs two batch flushes per frame, which is the price of changing the blend function
     * in the middle of a run; the projection matrix set up by [beginFrame] survives them.
     */
    private fun drawSunCorona() {
        batch.end()
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        batch.begin()
        drawCentered(
            atlas.region(Art.GLOW_WHITE), sunX, sunY, sunSize * 2.2f, sunSize * 2.2f,
            tmp.set(COLOR_SUN_HALO, 0.3f + 0.05f * sin(time * 0.8f)),
        )
        batch.end()
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA)
        batch.begin()
    }

    private fun drawClouds(b: SpriteBatch, k: Float) {
        val region = atlas.region(Art.CLOUD)
        val aspect = region.regionHeight.toFloat() / region.regionWidth.toFloat()
        for (c in clouds) {
            val w = cloudWidth(c, k)
            // Five copies of one silhouette is a stamped pattern. A real sky has towers and flat
            // wisps in it at the same time, so each cloud carries its own squash and its own
            // density, both taken from the phase that already sets its altitude - fixed per
            // cloud, so nothing re-shuffles between frames.
            val h = w * aspect * (0.82f + 0.3f * abs(sin(c.phase * 1.7f)))
            tmp.set(Palette.WHITE)
            tmp.a = 0.88f + 0.07f * abs(sin(c.phase * 2.3f))
            b.color = tmp
            b.draw(region, cloudX(c, w), (14f + c.phase * 6.5f) * k, w, h)
        }
        b.color = WHITE
    }

    /**
     * How wide a cloud is drawn: the sprite supersampled to its own scale. Measured against the
     * sky, 112 units put the biggest cloud across a third of the frame, which made the weather
     * the subject of the picture; the plants it was supposed to sit behind stopped reading.
     */
    private fun cloudWidth(c: Prop, k: Float) = 92f * c.scale * k

    /**
     * Where a cloud sits this frame. Wrapped so a cloud that leaves the right edge comes back
     * on the left. Shared with the shadow, which has to follow its own cloud across the screen.
     */
    private fun cloudX(c: Prop, w: Float): Float {
        val drift = time * CLOUD_DRIFT
        return ((c.nx + drift) % 1.2f) * (viewWidth + w * 2f) - w
    }

    /**
     * The patch of shade a cloud drops on the meadow. Purely decorative, and deliberately small:
     * it is squashed into a low ellipse, softened with the same baked glow the lights use, and
     * thrown a little onto the far side of the cloud, because light coming from the sun drags a
     * shadow away from it. What it is really for is the agreement between the two layers - the sky
     * stops being a painted flat and starts casting something onto the ground.
     */
    private fun drawCloudShadows(b: SpriteBatch, k: Float, horizon: Float, ground: Float) {
        val glow = atlas.region(Art.GLOW_WHITE)
        val span = (ground - horizon).coerceAtLeast(1f)
        for (c in clouds) {
            val w = cloudWidth(c, k)
            val left = cloudX(c, w)
            // No cloud in the sky, no shade on the ground: a wrapped cloud is off screen, and its
            // shadow would be the only trace of something the player cannot see.
            if (left > viewWidth || left + w < 0f) continue
            val center = left + w * 0.5f
            // A small shove away from the sun, kept inside the field so a cloud at the very edge
            // does not throw its shade across the whole meadow.
            val x = (center + (center - sunX) * 0.2f).coerceIn(0f, viewWidth * ViewLayout.ARENA_RIGHT)
            // Which part of the meadow it lands in follows the cloud itself, so five clouds make
            // five shadows at five different depths rather than one stripe across the grass.
            val y = horizon + span * (0.3f + 0.55f * (c.phase / 6.28f))
            // The baked glow fades as (1 - d/r)², so only the inner half of the quad really shows:
            // a quad the width of its own cloud leaves a patch about as wide as the cloud looks.
            val sw = w
            val sh = sw * 0.3f
            tmp.set(COLOR_CLOUD_SHADOW)
            tmp.a = 0.26f + (c.scale - 0.85f) * 0.2f
            b.color = tmp
            b.draw(glow, x - sw * 0.5f, y - sh * 0.5f, sw, sh)
        }
        b.color = WHITE
    }

    /**
     * A row of trees standing with its base on [baseY]. Each sways about its own trunk,
     * out of step with its neighbours: a dead-still background reads as a photograph pasted
     * behind the fight rather than as a place.
     */
    private fun drawTrees(
        b: SpriteBatch,
        row: ArrayList<Prop>,
        region: TextureRegion,
        baseY: Float,
        k: Float,
        shade: Color,
        alpha: Float,
        size: Float,
    ) {
        for (p in row) {
            val w = region.regionWidth * size * k * p.scale
            val h = region.regionHeight * size * k * p.scale
            val x = p.nx * viewWidth
            val sway = sin(time * 0.85f + p.phase) * 1.3f
            tmp.set(shade)
            tmp.a = alpha
            b.color = tmp
            b.draw(region, x - w * 0.5f, baseY - h, w * 0.5f, h * 0.92f, w, h, 1f, 1f, sway)
        }
        b.color = WHITE
    }

    /**
     * Small props scattered over the meadow. Depth comes from their position: the higher on
     * screen (the nearer the horizon) a tuft sits, the smaller and the softer it is drawn,
     * which is what turns a flat green band into ground that recedes.
     */
    private fun drawScatter(
        b: SpriteBatch,
        row: ArrayList<Prop>,
        region: TextureRegion,
        horizon: Float,
        ground: Float,
        k: Float,
        base: Color,
        unit: Float,
        swayDegrees: Float,
    ) {
        val span = (ground - horizon).coerceAtLeast(1f)
        for (p in row) {
            val y = ground - (p.phase / 6.28f) * span * 0.95f
            val depth = ((ground - y) / span).coerceIn(0f, 1f)
            val size = unit * k * p.scale * (1.35f - 0.75f * depth)
            val w = region.regionWidth * size
            val h = region.regionHeight * size
            val x = p.nx * viewWidth
            val sway = if (swayDegrees > 0f) sin(time * 1.6f + p.nx * 11f) * swayDegrees else 0f
            tmp.set(base)
            tmp.a = 0.5f + 0.5f * (1f - depth)
            b.color = tmp
            b.draw(region, x - w * 0.5f, y - h * 0.6f, w * 0.5f, h * 0.8f, w, h, 1f, 1f, sway)
        }
        b.color = WHITE
    }

    /**
     * What is left of the old fighting board: no panel, no border - the world is the arena
     * now - only the danger wash down the lane the plants come from and the boss pulse.
     */
    private fun drawBoard(sim: BattleSim) {
        val a = sim.arena
        val b = batch

        // The band the plants hold: a cold wash down the right side of the field, so the
        // player can read "over there is danger" without counting sprites. It used to be one
        // flat rectangle with a bright edge line, which over an open meadow looked like a
        // box painted onto the world, so it now deepens towards the grass and stops short of
        // the sky.
        val bandLeft = sim.bandLeft()
        val strips = 5
        val stripHeight = a.height / strips
        for (i in 0 until strips) {
            val depth = (i + 1f) / strips
            drawSolid(
                b, bandLeft, a.top + stripHeight * i, a.right - bandLeft, stripHeight + 1f,
                tmp.set(COLOR_BAND_WASH, 0.09f * depth * depth),
            )
        }

        // Boss wave: a red pulse along the top of the play field.
        if (sim.isBossAlive()) {
            val pulse = 0.18f + 0.12f * sin(backgroundPhase * 4f)
            tmp.set(COLOR_BOSS_LINE)
            tmp.a = pulse
            drawSolid(b, 0f, a.top - 3f, viewWidth * ViewLayout.CONTROLS_LEFT, 3f, tmp)
        }
    }

    // ---------------------------------------------------------------------
    // Player
    // ---------------------------------------------------------------------

    private fun drawPlayer(sim: BattleSim) {
        val p = sim.player
        val b = batch
        val standY = sim.arena.standY(GameConfig.Default.playerStandHeight)
        val lift = (standY - p.y).coerceAtLeast(0f)
        // The walk frames already carry the bounce, so the body is only floated while
        // standing; in the air the pose and the stretch do the work.
        val bob = when {
            p.moving || !p.grounded || p.swingPhase != SwingPhase.NONE -> 0f
            else -> sin(p.animTime * 3.1f) * 1.6f
        }
        val sprite = when {
            p.hurtAnim > 0f -> Art.SANS_HURT
            p.isDashing() -> Art.SANS_DASH
            p.swingPhase != SwingPhase.NONE -> Art.SANS_SLASH
            !p.boneInHand -> Art.SANS_THROW
            !p.grounded -> if (p.vy < 0f) Art.SANS_JUMP else Art.SANS_FALL
            p.moving -> walkSprite(p)
            else -> idleSprite(p)
        }
        val scale = 1.25f
        // Rising stretches him, falling settles him back: the squash is what gives a jump
        // weight without a single extra sprite.
        val stretch = if (p.grounded) 1f else (1f + (abs(p.vy) / 2600f).coerceAtMost(0.1f))
        val region = atlas.region(sprite)
        val width = region.regionWidth * scale / stretch
        val height = region.regionHeight * scale * stretch
        val cx = p.x
        val cy = p.y + bob

        // The shadow stays glued to the grass and shrinks as he leaves it.
        val shrink = 1f - (lift / 150f).coerceAtMost(0.5f)
        drawCentered(
            atlas.region(Art.SHADOW), cx, sim.arena.bottom - 3f,
            20f * shrink, 7f * shrink,
            tmp.set(COLOR_SHADOW, (0.45f - lift / 260f).coerceAtLeast(0.14f)),
        )

        // Mercy invulnerability reads as a blink.
        var alpha = 1f
        if (p.invulnTimer > 0f) alpha = if (((p.invulnTimer * 14f).toInt()) % 2 == 0) 0.35f else 0.95f

        // A dodge is over in a tenth of a second, so it leaves ghosts behind it: without
        // them the burst reads as a teleport rather than as speed.
        if (p.isDashing()) {
            val ghost = if (p.mode == CombatMode.BLUE) COLOR_EYE else COLOR_DASH_GHOST
            for (i in 2 downTo 1) {
                tmp.set(ghost)
                tmp.a = 0.09f * i
                b.color = tmp
                val gx = cx - p.dashDir * i * 10f
                b.draw(
                    region,
                    gx - width * 0.5f, cy - height * 0.5f,
                    width * 0.5f, height * 0.5f,
                    width, height,
                    p.facing, 1f, 0f,
                )
            }
        }

        tmp.set(if (p.lastBreath) COLOR_PLAYER_LAST_BREATH else COLOR_PLAYER)
        tmp.a = alpha
        b.color = tmp
        b.draw(
            region,
            cx - width * 0.5f, cy - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            p.facing, 1f,
            when {
                p.hurtAnim > 0f -> sin(p.hurtAnim * 40f) * 4f
                p.swingPhase == SwingPhase.ACTIVE -> p.swingAngle * MathUtils.radiansToDegrees * 0.06f
                else -> 0f
            },
        )
        b.color = WHITE

        // The soul is visible through the jacket; it turns red after the hit.
        val soulRegion = atlas.region(Art.SOUL)
        tmp.set(if (p.lastBreath) Palette.RED else COLOR_SOUL)
        tmp.a = 0.75f + 0.25f * sin(p.animTime * 5f)
        b.color = tmp
        b.draw(soulRegion, cx - 4f, cy - 1f, 8f, 10f)
        b.color = WHITE

        // The bone itself, riding the arc of the swing.
        if (p.swingPhase != SwingPhase.NONE) drawSwungBone(p, alpha)
    }

    /** Four baked frames, played straight through the walk cycle of the sim. */
    private fun walkSprite(p: Player): String = when ((p.walkPhase * 4f).toInt() % 4) {
        0 -> Art.SANS_WALK_0
        1 -> Art.SANS_WALK_1
        2 -> Art.SANS_WALK_2
        else -> Art.SANS_WALK_3
    }

    /** Idle is a two-frame loop: shoulders up, shoulders down. */
    private fun idleSprite(p: Player): String =
        if ((p.animTime % 1.7f) < 1.0f) Art.SANS_IDLE else Art.SANS_IDLE_2

    /** Half-angle of the arc the current swing covers, finisher included. */
    private fun swingHalfArc(p: Player): Float {
        val cfg = GameConfig.Default
        val finisher = p.swingIndex >= 2
        return (if (finisher) cfg.swingFinisherArc else cfg.swingArc) * 0.5f
    }

    /**
     * Where the bone in the hand sits right now: it cocks back through the windup,
     * crosses the arc during the active window and settles past the target.
     */
    private fun swingBoneAngle(p: Player): Float {
        val cfg = GameConfig.Default
        val total = (cfg.swingWindup + cfg.swingActive + cfg.swingRecovery).coerceAtLeast(0.001f)
        val windupFrac = cfg.swingWindup / total
        val activeFrac = cfg.swingActive / total
        val half = swingHalfArc(p)
        val t = p.swingProgress.coerceIn(0f, 1f)
        return when {
            t <= windupFrac -> p.swingAngle - half * (0.85f + 0.3f * (t / windupFrac))
            t <= windupFrac + activeFrac -> {
                val k = ((t - windupFrac) / activeFrac).coerceIn(0f, 1f)
                val eased = 1f - (1f - k) * (1f - k)
                p.swingAngle - half * 1.15f + half * 2.3f * eased
            }
            else -> {
                val k = ((t - windupFrac - activeFrac) / (1f - windupFrac - activeFrac)).coerceIn(0f, 1f)
                p.swingAngle + half * (1.15f - 0.75f * k)
            }
        }
    }

    private fun drawSwungBone(p: Player, alpha: Float) {
        val b = batch
        val angle = swingBoneAngle(p)
        val radius = GameConfig.Default.swingRange * 0.62f
        val boneX = p.x + cos(angle) * radius
        val boneY = p.y + sin(angle) * radius * 0.85f
        val region = atlas.region(Art.BONE)
        val width = region.regionWidth * 1.05f
        val height = region.regionHeight * 1.05f
        tmp.set(if (p.mode == CombatMode.BLUE) COLOR_BLUE_BONE else COLOR_BONE_TINT)
        tmp.a = alpha
        b.color = tmp
        b.draw(
            region,
            boneX - width * 0.5f, boneY - height * 0.5f,
            width * 0.5f, height * 0.5f,
            width, height,
            1f, 1f,
            MathUtils.radiansToDegrees * (angle + MathUtils.PI / 2f),
        )
        b.color = WHITE
        // A swing that is landing reads as a white edge on the blade.
        if (p.swingPhase == SwingPhase.ACTIVE) {
            tmp.set(COLOR_SWING_EDGE)
            tmp.a = 0.85f * (1f - p.swingProgress)
            drawSolid(b, boneX - 1f, boneY - 1f, 2.5f, 2.5f, tmp)
            b.color = WHITE
        }
    }

    /** The swept trail of the bone, drawn additively after the bodies. */
    private fun drawSwingStreak(sim: BattleSim) {
        val p = sim.player
        if (p.swingPhase == SwingPhase.NONE) return
        val b = batch
        val cfg = GameConfig.Default
        val radius = cfg.swingRange * 0.62f
        val half = swingHalfArc(p)
        val now = swingBoneAngle(p)
        val active = p.swingPhase == SwingPhase.ACTIVE
        val strength = if (active) 1f else 0.45f
        var step = 0
        while (step < 7) {
            // Ghosts of the blade trailing the current angle, fading backwards.
            val back = (step + 1) / 7f
            val angle = if (cos(p.swingAngle) >= 0f) now - half * back else now + half * back
            val x = p.x + cos(angle) * radius
            val y = p.y + sin(angle) * radius * 0.85f
            tmp.set(if (p.mode == CombatMode.BLUE) COLOR_SWING_GLOW_BLUE else COLOR_SWING_GLOW)
            tmp.a = (0.34f - back * 0.3f) * strength
            val size = 16f + (1f - back) * 10f
            b.color = tmp
            b.draw(atlas.region(Art.GLOW_WHITE), x - size * 0.5f, y - size * 0.5f, size, size)
            step++
        }
        if (active) {
            // The hit box itself, for one beat, so the reach is learnable.
            tmp.set(COLOR_SWING_ARC)
            tmp.a = 0.26f * (p.swingTimer / cfg.swingActive).coerceIn(0f, 1f)
            b.color = tmp
            b.draw(atlas.region(Art.RING), p.x - radius, p.y - radius, radius * 2f, radius * 2f)
        }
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
        // A bone in flight is the white form's ability, so it never carries the blue
        // tint: only the bone held in hand does, see [drawPlayerBody].
        tmp.set(COLOR_BONE_TINT)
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

    private fun drawEnemy(e: Enemy, player: Player) {
        val b = batch
        val bud = e.kind == EnemyKind.BUD
        val primed = bud && budIsPrimed(e, player)
        val name = regionFor(e, primed)
        val region = atlas.region(name)
        val rig = PlantRigs.forKind(e.kind)
        val record = plantRecord(e, rig)
        record.stamp = plantStamp
        // Which way the plant has to turn to throw something at him. Only the horizontal half of
        // that matters for a sprite that is never mirrored, but it is normalised so a seedling five
        // units away jabs as hard as one across the board.
        val dx = player.x - e.x
        val dy = player.y - e.y
        val towardPlayerX = dx / hypot(dx, dy).coerceAtLeast(1f)
        record.motion.update(e, time, towardPlayerX, primed)
        val pose = record.motion.pose
        // The size the body is drawn at. The bud gets a larger multiplier for the same result:
        // its sprite now carries detail on a wider canvas (17 design units where it had 14), and
        // it is the painted bulb, not the canvas, that has to keep covering the hitbox - a mine
        // drawn smaller than the circle that hurts you reads as an unfair hit.
        val target = e.radius * (if (bud) 2.85f else 2.35f)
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

        if (!e.dying && e.spawnGrace <= 0f) {
            drawCentered(atlas.region(Art.SHADOW), e.x, e.y + e.radius * 1.5f, e.radius * 1.5f, e.radius * 0.55f, COLOR_SHADOW)
        }

        tmp.set(if (e.hitFlash > 0f) COLOR_HIT_FLASH else enemyTint(e))
        tmp.a = alpha
        b.color = tmp
        // The plant is drawn in its parts, from its own pose: it leans about the point it grows out
        // of, breathes, bounces on the way it is travelling, and - for the two traps that have one -
        // shuts a jaw. See [PlantMotion] for what each of them is reacting to.
        val jawName = Art.jawOf(name)
        rig.draw(
            b, region,
            if (jawName == null) null else atlas.region(jawName),
            e.x - width * 0.5f, e.y - height * 0.5f,
            width, height, pose,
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

    /**
     * The motion clock of one plant, kept for as long as the plant is on the board. Simulation ids
     * are handed out from a counter that never restarts, so a record is never mistaken for the one a
     * plant that has already died left behind.
     */
    private fun plantRecord(e: Enemy, rig: PlantRig): PlantRecord =
        plants.getOrPut(e.id) { PlantRecord(PlantMotion(e.kind, rig)) }

    private fun enemyTint(e: Enemy): Color = when {
        e.isBoss && e.phase >= 1 -> COLOR_BOSS_ENRAGED
        e.isBoss -> COLOR_BOSS
        else -> WHITE
    }

    /**
     * A bud counts as primed when its pop is already unavoidable or one breath away on the fuse.
     * The AI opens at 22 units, so the sprite shows the seeds a little before that: the burst is
     * then readable at a glance instead of having to be inferred from how long the mine has been
     * on the board. Purely presentation - nothing here feeds back into the simulation.
     */
    private fun budIsPrimed(e: Enemy, player: Player): Boolean =
        !e.dying && (hypot(player.x - e.x, player.y - e.y) < 30f || e.attackTimer < 0.5f)

    private fun regionFor(e: Enemy, budPrimed: Boolean): String = when (e.kind) {
        EnemyKind.SPROUT -> Art.SPROUT
        EnemyKind.SNAPPER -> Art.SNAPPER
        EnemyKind.THISTER -> Art.THISTER
        EnemyKind.BUD -> if (budPrimed) Art.BUD_PRIMED else Art.BUD
        EnemyKind.FLOWER_KING -> if (e.phase >= 1) Art.FLOWER_ANGRY else Art.FLOWER
        EnemyKind.MAW_KING -> if (e.phase >= 1) Art.MAW_ANGRY else Art.MAW
        EnemyKind.THORN_KING -> if (e.phase >= 1) Art.THORN_ANGRY else Art.THORN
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

    /**
     * The hearts a plant left behind. Drawn in front of the bodies, because they are the one
     * thing on the board worth turning for, and the fade at the end of their life blinks so a
     * heart that is about to go is never mistaken for a spare.
     */
    private fun drawPickups(pickups: List<Pickup>) {
        val b = batch
        val region = atlas.region(Art.HEART)
        for (heart in pickups) {
            val size = heart.radius * 2.3f
            var alpha = 1f
            if (heart.isFading()) alpha = 0.35f + 0.65f * ((sin(time * 16f) + 1f) * 0.5f)
            // The heart that appears is briefly brighter than the one that has been waiting.
            val born = (heart.life / 0.35f).coerceIn(0f, 1f)
            tmp.set(Palette.RED)
            tmp.a = alpha
            b.color = tmp
            b.draw(region, heart.x - size * 0.5f, heart.y - size * 0.5f, size * 0.5f, size * 0.5f, size, size * (0.85f + 0.15f * born), 1f, 1f, 0f)
            // A pale outline keeps the red heart off a bright patch of meadow.
            tmp.set(WHITE)
            tmp.a = 0.28f * alpha
            b.color = tmp
            b.draw(atlas.region(Art.RING), heart.x - size * 0.75f, heart.y - size * 0.75f, size * 1.5f, size * 1.5f)
        }
        b.color = WHITE
    }

    // ---------------------------------------------------------------------
    // Glows (additive pass)
    // ---------------------------------------------------------------------

    private fun drawGlow(sim: BattleSim) {
        val b = batch
        val player = sim.player

        if (player.alive) {
            // A dash is the only thing that glows on the body itself: the i-frames have to
            // be readable in the one tenth of a second they last.
            if (player.isDashing()) {
                drawCentered(
                    atlas.region(Art.GLOW_WHITE), player.x, player.y,
                    44f, 34f, tmp.set(COLOR_DASH_GHOST, 0.35f * (player.dashTimer / GameConfig.Default.dashDuration).coerceIn(0f, 1f)),
                )
            }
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
            val size = 20f + (if (bone.state == BoneState.RETURNING) 6f else 0f)
            drawCentered(atlas.region(Art.GLOW_WHITE), bone.x, bone.y, size, size, COLOR_BONE_GLOW_WHITE)
        }

        if (player.alive) drawSwingStreak(sim)

        for (blaster in sim.blasters()) drawBeam(blaster)

        for (e in sim.enemies()) {
            if (e.dying || e.spawnGrace > 0f) continue
            if (e.isBoss) {
                drawCentered(atlas.region(Art.GLOW_WHITE), e.x, e.y, e.radius * 4.4f, e.radius * 4.4f, if (e.phase >= 1) COLOR_BOSS_GLOW_ANGRY else COLOR_BOSS_GLOW)
            }
            if (e.kind == EnemyKind.BUD && budIsPrimed(e, player)) {
                // The lit core of the opened bud shines through the petals that are thrown back
                // over it; the pulse runs faster than the sprite's own sway so the two read as
                // light and not as one wobbling object.
                val pulse = (sin(time * 21f + e.bobPhase) + 1f) * 0.5f
                val size = e.radius * (4.6f + 1.1f * pulse)
                drawCentered(atlas.region(Art.GLOW_WHITE), e.x, e.y, size, size, tmp.set(COLOR_BUD_CORE, 0.22f + 0.2f * pulse))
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

        for (heart in sim.pickups()) {
            val breathe = 1f + sin(time * 4.5f + heart.bobPhase) * 0.12f
            drawCentered(
                atlas.region(Art.GLOW_WHITE), heart.x, heart.y,
                heart.radius * 4.4f * breathe, heart.radius * 4.4f * breathe, COLOR_HEART_GLOW,
            )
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
        private val COLOR_POLLEN = Color(1f, 0.98f, 0.86f, 1f)
        private val COLOR_BOSS_LINE = Color(1f, 0.33f, 0.4f, 1f)
        private val COLOR_BAND_WASH = Color(0.28f, 0.5f, 0.42f, 1f)
        private val COLOR_CONTROL_PANEL = Color(0.02f, 0.025f, 0.05f, 0.88f)
        private val COLOR_CONTROL_EDGE = Color(0.55f, 0.62f, 0.78f, 0.5f)
        // Added to the sky in its own short additive run, so it can stay a warm orange.
        private val COLOR_SUN_HALO = Color(1f, 0.82f, 0.45f, 1f)
        private val COLOR_CLOUD_SHADOW = Color(0.13f, 0.24f, 0.3f, 1f)
        /** How fast a cloud drifts, in fractions of the wrap distance per second. */
        private const val CLOUD_DRIFT = 0.0035f
        private val COLOR_SWING_EDGE = Color(1f, 1f, 1f, 1f)
        private val COLOR_DASH_GHOST = Color(0.8f, 0.92f, 1f, 1f)
        private val COLOR_SWING_GLOW = Color(0.9f, 0.94f, 1f, 1f)
        private val COLOR_SWING_GLOW_BLUE = Color(0.45f, 0.8f, 1f, 1f)
        private val COLOR_SWING_ARC = Color(1f, 0.95f, 0.7f, 1f)
        private val COLOR_SHADOW = Color(0f, 0f, 0f, 0.45f)
        private val COLOR_PLAYER = Color(1f, 1f, 1f, 1f)
        private val COLOR_PLAYER_LAST_BREATH = Color(1f, 0.86f, 0.9f, 1f)
        private val COLOR_SOUL = Color(0.6f, 0.85f, 1f, 1f)
        private val COLOR_SOUL_GLOW_WEAK = Color(0.3f, 0.55f, 0.95f, 0.35f)
        private val COLOR_BONE_TINT = Color(1f, 1f, 1f, 1f)
        private val COLOR_BLUE_BONE = Color(0.55f, 0.88f, 1f, 1f)
        private val COLOR_BONE_GLOW_WHITE = Color(0.75f, 0.8f, 0.95f, 0.30f)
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
        private val COLOR_BUD_CORE = Color(1f, 0.55f, 0.2f, 1f)
        private val COLOR_HEART_GLOW = Color(1f, 0.4f, 0.5f, 0.42f)
        private val COLOR_EYE = Color(0.55f, 0.9f, 1f, 1f)
        private val COLOR_EYE_GLOW = Color(0.2f, 0.6f, 1f, 0.5f)
        private val COLOR_MODE_RING = Color(0.5f, 0.85f, 1f, 1f)
        private val COLOR_BEAM_CORE = Color(0.62f, 0.92f, 1f, 1f)
        private val COLOR_BEAM_HALO = Color(0.16f, 0.5f, 1f, 1f)
    }
}
