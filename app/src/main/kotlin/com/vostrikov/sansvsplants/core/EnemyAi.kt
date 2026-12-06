package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Attack patterns of the plants. Kept out of [BattleSim] so the fight rules and
 * the enemy choreography can be tuned independently.
 */
object EnemyAi {

    // Snapper timings: a wind-up, a bounded dash, and a brake into the way home.
    private const val SNAPPER_TELEGRAPH = 0.55f
    private const val SNAPPER_COOLDOWN = 2.4f
    private const val SNAPPER_DASH_SPEED = 205f
    private const val SNAPPER_DASH_TIME = 0.62f
    private const val SNAPPER_DASH_ACCEL = 2600f
    private const val SNAPPER_BRAKE = 340f

    /** Idle bobbing: how hard a plant chases its anchor and how fast it may do it. */
    private const val HOVER_STIFFNESS = 9f
    private const val HOVER_MAX_SPEED = 92f
    private const val HOVER_ACCEL = 330f

    fun update(sim: BattleSim, e: Enemy, dt: Float) {
        when (e.kind) {
            EnemyKind.SPROUT -> updateSprout(sim, e, dt)
            EnemyKind.SNAPPER -> updateSnapper(sim, e, dt)
            EnemyKind.THISTER -> updateThister(sim, e, dt)
            EnemyKind.BUD -> updateBud(sim, e, dt)
            EnemyKind.FLOWER_KING -> updateFlowerKing(sim, e, dt)
        }
    }

    // --- Sprout: bobs, drifts, spits a three-seed fan -----------------------
    private fun updateSprout(sim: BattleSim, e: Enemy, dt: Float) {
        hover(sim, e, dt, amplitude = 9f, speed = 1f)
        if (e.hp <= 0f) return
        e.attackTimer -= dt
        if (e.attackTimer > 0f) return
        if (e.telegraph > 0f) {
            e.telegraph -= dt
            if (e.telegraph <= 0f) {
                val player = sim.player
                val base = angleTo(e, player.x, player.y)
                for (offset in floatArrayOf(-0.22f, 0f, 0.22f)) {
                    shoot(sim, e, base + offset, speed = 92f, radius = 4.2f, kind = BulletKind.SEED)
                }
                sim.resetAttackTimer(e, 2.1f + sim.randomRange(0f, 0.9f))
            }
            return
        }
        e.telegraph = sim.config().telegraphTime
        sim.emitTelegraph(e)
    }

    // --- Snapper: telegraphed body lunge, then a flight back to the band ----
    /**
     * The dash used to run until the plant left the board, and the plant was then put
     * back into the band by hand: it disappeared on one edge and appeared on the other,
     * which read as a jump instead of an attack. The dash is now timed, it stays on the
     * board, and the way home is the same velocity-limited follow every plant uses.
     */
    private fun updateSnapper(sim: BattleSim, e: Enemy, dt: Float) {
        when {
            e.telegraph > 0f -> {
                // Wind up standing still, so the dash starts where the ring was drawn.
                e.telegraph -= dt
                e.vx = approach(e.vx, 0f, SNAPPER_BRAKE * dt)
                e.vy = approach(e.vy, 0f, SNAPPER_BRAKE * dt)
                stepOnBoard(e, dt, sim)
                if (e.telegraph <= 0f) {
                    val a = angleTo(e, sim.player.x, sim.player.y)
                    e.lungeDirX = cos(a)
                    e.lungeDirY = sin(a)
                    e.lungeTimer = SNAPPER_DASH_TIME
                }
            }
            e.lungeTimer > 0f -> {
                e.lungeTimer -= dt
                // Ramped up and braked, never snapped on: the player reads the speed
                // building instead of a plant that is suddenly somewhere else.
                val cruise = if (e.lungeTimer > 0f) SNAPPER_DASH_SPEED else 0f
                val rate = if (cruise > 0f) SNAPPER_DASH_ACCEL else SNAPPER_BRAKE
                e.vx = approach(e.vx, e.lungeDirX * cruise, rate * dt)
                e.vy = approach(e.vy, e.lungeDirY * cruise, rate * dt)
                stepOnBoard(e, dt, sim)
            }
            else -> {
                hover(sim, e, dt, amplitude = 6f, speed = 1.5f)
                e.attackTimer -= dt
                if (e.attackTimer <= 0f) {
                    e.telegraph = SNAPPER_TELEGRAPH
                    e.attackTimer = SNAPPER_COOLDOWN
                    sim.emitTelegraph(e)
                }
            }
        }
    }

    // --- Thister: patrols the band and plants spikes around the player -------
    private fun updateThister(sim: BattleSim, e: Enemy, dt: Float) {
        patrol(sim, e, dt, speed = 26f)
        e.attackTimer -= dt
        if (e.attackTimer <= 0f) {
            e.attackTimer = 3.4f
            sim.emitTelegraph(e)
            val arena = sim.arenaOf()
            val player = sim.player
            // The garden grows out of the soil in front of Sans: four stacked rows, the low
            // ones walked past and jumped over, the tallest a stalk that has to be dodged.
            val rows = floatArrayOf(5f, 15f, 27f, 41f)
            for (height in rows) {
                val y = (arena.bottom - height + sim.randomRange(-3f, 3f))
                    .coerceIn(arena.top + 10f, arena.bottom - 4f)
                val x = (player.x + sim.randomRange(12f, 54f)).coerceIn(arena.left + 8f, arena.right - 8f)
                sim.spawnBullet(
                    kind = BulletKind.SPIKE, x = x, y = y,
                    vx = 0f, vy = 0f, radius = 5.2f,
                    telegraph = 0.62f, maxLife = 3.1f, stationary = true,
                )
            }
        }
    }

    // --- Bud: slow homing mine that bursts into seeds ------------------------
    private fun updateBud(sim: BattleSim, e: Enemy, dt: Float) {
        val player = sim.player
        val a = angleTo(e, player.x, player.y)
        val speed = 46f
        e.vx = approach(e.vx, cos(a) * speed, 90f * dt)
        e.vy = approach(e.vy, sin(a) * speed, 90f * dt)
        integrate(e, dt, sim)
        e.spin += dt * 3f

        val distance = hypot(player.x - e.x, player.y - e.y)
        e.attackTimer -= dt
        if (distance < 22f || e.attackTimer <= 0f) {
            // Pop: a small ring of seeds so it cannot be approached for free.
            for (i in 0 until 6) {
                val angle = i * 1.0472f + e.spin
                shoot(sim, e, angle, speed = 74f, radius = 3.6f, kind = BulletKind.SEED)
            }
            e.hp = 0f
            e.alive = false
            e.dying = true
            e.deathTimer = 0.3f
        }
    }

    // --- The flower boss ----------------------------------------------------
    private fun updateFlowerKing(sim: BattleSim, e: Enemy, dt: Float) {
        val hpFraction = e.hpFraction()
        if (hpFraction <= 0.5f) sim.enterBossPhaseTwo(e)
        val enraged = e.phase >= 1
        val speed = if (enraged) 1.75f else 1f
        patrol(sim, e, dt, speed = 34f * speed)
        e.spin += dt * 1.2f

        if (e.castStep > 0) {
            runCast(sim, e, dt, enraged)
            return
        }

        e.attackTimer -= dt
        if (e.attackTimer > 0f) return

        val pattern = pickPattern(sim, enraged, e.attackIndex)
        e.attackIndex++
        e.castStep = 1
        e.castTimer = if (enraged) 0.28f else 0.45f
        e.phase = if (enraged) 1 else 0
        e.castPattern = pattern
        sim.emitTelegraph(e)
    }

    private fun pickPattern(sim: BattleSim, enraged: Boolean, index: Int): Int {
        val pool = if (enraged) intArrayOf(0, 1, 2, 3, 4, 1, 2) else intArrayOf(0, 1, 2, 0, 3)
        val chosen = pool[index % pool.size]
        // Avoid repeating the same pattern twice in a row.
        return if (index > 0 && chosen == pool[(index - 1) % pool.size]) (chosen + 1) % 5 else chosen
    }

    private fun runCast(sim: BattleSim, e: Enemy, dt: Float, enraged: Boolean) {
        val pattern = e.castPattern
        e.castTimer -= dt
        if (e.castTimer > 0f) return
        val arena = sim.arenaOf()
        val player = sim.player
        when (pattern) {
            0 -> { // Machine-gun of seeds aimed where Sans is standing.
                val a = angleTo(e, player.x, player.y) + sim.randomRange(-0.12f, 0.12f)
                shoot(sim, e, a, speed = if (enraged) 122f else 100f, radius = 4f, kind = BulletKind.SEED)
                advance(sim, e, steps = if (enraged) 11 else 8, interval = if (enraged) 0.11f else 0.15f, next = 0)
            }
            1 -> { // Full petal ring, curving outward.
                val count = if (enraged) 18 else 13
                for (i in 0 until count) {
                    val angle = (i.toFloat() / count) * 6.2832f + e.spin
                    shoot(sim, e, angle, speed = 58f, radius = 5f, kind = BulletKind.PETAL, curve = 0.55f)
                }
                finishCast(sim, e, cooldown = if (enraged) 1.5f else 2.1f)
            }
            2 -> { // Vine sweep: telegraphed rows crossing the board at stacked heights.
                val step = e.castStep
                if (step <= 3) {
                    // Measured from the grass, not from the top of the band: one row skims
                    // the ground (jump it), the next sits at the height a hop lands you at
                    // (wait for it or dash), the third only a full jump passes under.
                    val heights = floatArrayOf(10f, 42f, 74f)
                    val y = arena.bottom - heights[(step - 1).coerceIn(0, 2)] + sim.randomRange(-6f, 6f)
                    spawnVine(sim, e, y.coerceIn(arena.top + 8f, arena.bottom - 8f))
                    advance(sim, e, steps = 99, interval = 0.42f, next = step + 1)
                } else {
                    finishCast(sim, e, cooldown = if (enraged) 1.1f else 1.6f)
                }
            }
            3 -> { // Summons two buds that home in.
                repeat(2) {
                    sim.spawnReinforcement(
                        EnemyKind.BUD,
                        xFraction = 0.55f + 0.45f * sim.randomFraction(),
                        yFraction = sim.randomFraction(),
                        delay = it * 0.25f,
                    )
                }
                finishCast(sim, e, cooldown = if (enraged) 2.0f else 2.6f)
            }
            else -> { // Spike garden around the player, biased to his right side.
                repeat(if (enraged) 6 else 4) {
                    val x = (player.x + sim.randomRange(-18f, 46f)).coerceIn(arena.left + 8f, arena.right - 8f)
                    // Stalks of different heights so there is always a gap a jump or a
                    // dodge fits through, instead of a wall that follows him up.
                    val y = (arena.bottom - sim.randomRange(4f, 76f)).coerceIn(arena.top + 8f, arena.bottom - 4f)
                    sim.spawnBullet(
                        kind = BulletKind.SPIKE, x = x, y = y, vx = 0f, vy = 0f,
                        radius = 5f, telegraph = 0.58f, maxLife = 2.8f, stationary = true,
                    )
                }
                finishCast(sim, e, cooldown = if (enraged) 1.7f else 2.3f)
            }
        }
    }

    private fun advance(sim: BattleSim, e: Enemy, steps: Int, interval: Float, next: Int) {
        e.castStep = if (e.castStep >= steps) {
            finishCast(sim, e, cooldown = if (sim.player.lastBreath) 1.4f else 1.9f)
            0
        } else {
            next
        }
        e.castTimer = interval
    }

    private fun finishCast(sim: BattleSim, e: Enemy, cooldown: Float) {
        e.castStep = 0
        e.castTimer = 0f
        sim.resetAttackTimer(e, cooldown)
    }

    private fun spawnVine(sim: BattleSim, e: Enemy, y: Float) {
        // A vine is a chain of fast segments so it reads as one long hazard. It
        // enters from beyond the right edge, which is where the boss' attacks come from.
        val startX = sim.viewWidthForAi() + 14f
        repeat(5) { index ->
            sim.spawnBullet(
                kind = BulletKind.VINE,
                x = startX + index * 20f, y = y,
                vx = -210f, vy = 0f,
                radius = 6f, telegraph = if (index == 0) 0.3f else 0f,
                maxLife = 5f, curve = 0f,
            )
        }
    }

    // ---------------------------------------------------------------------
    // Shared movement helpers
    // ---------------------------------------------------------------------

    /**
     * Sine bobbing around the anchor point, the default idle for a plant. The band
     * it holds is on the right, so a plant never drifts into Sans' side of the board.
     */
    private fun hover(sim: BattleSim, e: Enemy, dt: Float, amplitude: Float, speed: Float) {
        e.bobPhase += dt * 2.1f * speed
        val arena = sim.arenaOf()
        val targetX = (e.anchorX + sin(e.bobPhase * 0.53f) * amplitude * 0.7f).coerceAtLeast(sim.bandLeft())
        val targetY = (e.anchorY + sin(e.bobPhase) * amplitude).coerceIn(arena.top, arena.bottom)
        follow(e, dt, targetX, targetY, HOVER_MAX_SPEED)
    }

    /**
     * Chase a point the body is meant to hold.
     *
     * The old code wrote the target straight into the position. That was invisible
     * while a plant never left its anchor, but anything that moved it elsewhere - a
     * lunge, a shove, a device rotation - made the plant cross the board in one frame.
     * Chasing it with a capped, accelerated velocity keeps the same bobbing at any
     * frame time and brings a stray plant home as a flight.
     */
    private fun follow(e: Enemy, dt: Float, targetX: Float, targetY: Float, maxSpeed: Float) {
        val wantX = (targetX - e.x) * HOVER_STIFFNESS
        val wantY = (targetY - e.y) * HOVER_STIFFNESS
        val want = hypot(wantX, wantY)
        val cap = if (want > maxSpeed) maxSpeed / want else 1f
        e.vx = approach(e.vx, wantX * cap, HOVER_ACCEL * dt)
        e.vy = approach(e.vy, wantY * cap, HOVER_ACCEL * dt)
        e.x += e.vx * dt
        e.y += e.vy * dt
    }

    /**
     * Integrate a lunging plant and keep it on the board: it stops at the edge instead
     * of leaving the frame, which is what used to force the hand-placed re-entry.
     */
    private fun stepOnBoard(e: Enemy, dt: Float, sim: BattleSim) {
        val arena = sim.arenaOf()
        val left = arena.left + e.radius
        val right = arena.right - e.radius
        val top = arena.top + e.radius
        val bottom = arena.bottom - e.radius
        e.x += e.vx * dt
        e.y += e.vy * dt
        if (e.x < left) {
            e.x = left
            if (e.vx < 0f) e.vx = 0f
        } else if (e.x > right) {
            e.x = right
            if (e.vx > 0f) e.vx = 0f
        }
        if (e.y < top) {
            e.y = top
            if (e.vy < 0f) e.vy = 0f
        } else if (e.y > bottom) {
            e.y = bottom
            if (e.vy > 0f) e.vy = 0f
        }
    }

    /** Up-and-down patrol inside the plant band: the row a plant pace along. */
    private fun patrol(sim: BattleSim, e: Enemy, dt: Float, speed: Float) {
        val arena = sim.arenaOf()
        if (e.vy == 0f) e.vy = speed
        e.y += e.vy * dt
        if (e.y < arena.top + e.radius) {
            e.y = arena.top + e.radius
            e.vy = abs(e.vy)
        } else if (e.y > arena.bottom - e.radius) {
            e.y = arena.bottom - e.radius
            e.vy = -abs(e.vy)
        }
        e.bobPhase += dt * 1.6f
        val targetX = (e.anchorX + sin(e.bobPhase) * 7f).coerceIn(sim.bandLeft(), arena.right - e.radius)
        // Chased, not assigned: a plant finished a shove outside the band and was then
        // placed back on its anchor in one frame, the same jump the snapper had.
        val wantX = ((targetX - e.x) * HOVER_STIFFNESS).coerceIn(-HOVER_MAX_SPEED, HOVER_MAX_SPEED)
        e.vx = approach(e.vx, wantX, HOVER_ACCEL * dt)
        e.x += e.vx * dt
    }

    private fun integrate(e: Enemy, dt: Float, sim: BattleSim) {
        e.x += e.vx * dt
        e.y += e.vy * dt
        val arena = sim.arenaOf()
        if (e.y < arena.top - 40f) e.y = arena.top - 40f
        if (e.y > arena.bottom + 40f) e.y = arena.bottom + 40f
        if (e.x > sim.viewWidthForAi() + 40f) e.x = sim.viewWidthForAi() + 40f
    }

    private fun angleTo(e: Enemy, targetX: Float, targetY: Float): Float =
        kotlin.math.atan2(targetY - e.y, targetX - e.x)

    private fun shoot(
        sim: BattleSim,
        e: Enemy,
        angle: Float,
        speed: Float,
        radius: Float,
        kind: BulletKind,
        curve: Float = 0f,
    ) {
        sim.spawnBullet(
            kind = kind,
            x = e.x,
            y = e.y + 4f,
            vx = cos(angle) * speed,
            vy = sin(angle) * speed,
            radius = radius,
            telegraph = sim.config().telegraphTime,
            maxLife = 6f,
            curve = curve,
        )
    }
}

/** Small helper so the AI can read a jittered value from the simulation rng. */
internal fun BattleSim.jitter(base: Float, spread: Float): Float = base + randomRange(-spread, spread)
