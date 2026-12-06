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

    // --- Snapper: telegraphed body lunge straight through the board ----------
    private fun updateSnapper(sim: BattleSim, e: Enemy, dt: Float) {
        if (e.telegraph > 0f) {
            e.telegraph -= dt
            e.vx = approach(e.vx, 0f, 240f * dt)
            e.vy = approach(e.vy, 0f, 240f * dt)
            if (e.telegraph <= 0f) {
                val player = sim.player
                val a = angleTo(e, player.x, player.y)
                e.lungeDirX = cos(a)
                e.lungeDirY = sin(a)
                e.vx = e.lungeDirX * 235f
                e.vy = e.lungeDirY * 235f
            }
            integrate(e, dt, sim)
            return
        }

        val lunging = hypot(e.vx, e.vy) > 40f
        if (lunging) {
            e.vx = approach(e.vx, 0f, 30f * dt)
            e.vy = approach(e.vy, 0f, 30f * dt)
            integrate(e, dt, sim)
            val outOfBoard = e.x < sim.arenaOf().left - 26f || e.x > sim.arenaOf().right + 26f ||
                e.y > sim.viewHeightForAi() + 20f
            if (outOfBoard) {
                // Re-enter from the top of the plant band.
                e.x = sim.arenaOf().left + sim.randomFraction() * sim.arenaOf().width
                e.y = sim.bandTop() - 6f
                e.vx = 0f; e.vy = 40f
            }
            e.attackTimer -= dt
            if (e.attackTimer <= 0f && e.y > sim.bandBottom()) {
                e.anchorX = e.x
                e.anchorY = sim.bandTop() + sim.bandBottom() - e.y
            }
            return
        }

        hover(sim, e, dt, amplitude = 6f, speed = 1.5f)
        e.attackTimer -= dt
        if (e.attackTimer <= 0f) {
            e.telegraph = 0.55f
            e.attackTimer = 3.1f
            sim.emitTelegraph(e)
        }
    }

    // --- Thister: patrols and plants spikes under the player -----------------
    private fun updateThister(sim: BattleSim, e: Enemy, dt: Float) {
        patrol(sim, e, dt, speed = 26f)
        e.attackTimer -= dt
        if (e.attackTimer <= 0f) {
            e.attackTimer = 3.4f
            sim.emitTelegraph(e)
            val arena = sim.arenaOf()
            val player = sim.player
            val spread = floatArrayOf(-26f, -8f, 12f, 30f)
            for (offsetX in spread) {
                val x = (player.x + offsetX).coerceIn(arena.left + 8f, arena.right - 8f)
                val y = (player.y + sim.randomRange(-18f, 30f)).coerceIn(arena.top + 10f, arena.bottom - 10f)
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
            2 -> { // Vine sweep: three telegraphed columns from top to bottom.
                val step = e.castStep
                if (step <= 3) {
                    val x = arena.left + (step / 4f) * arena.width + sim.randomRange(-12f, 12f)
                    spawnVine(sim, e, x.coerceIn(arena.left + 8f, arena.right - 8f))
                    advance(sim, e, steps = 99, interval = 0.42f, next = step + 1)
                } else {
                    finishCast(sim, e, cooldown = if (enraged) 1.1f else 1.6f)
                }
            }
            3 -> { // Summons two buds that home in.
                repeat(2) {
                    sim.spawnReinforcement(
                        EnemyKind.BUD,
                        xFraction = 0.2f + 0.6f * sim.randomFraction(),
                        yFraction = sim.randomFraction(),
                        delay = it * 0.25f,
                    )
                }
                finishCast(sim, e, cooldown = if (enraged) 2.0f else 2.6f)
            }
            else -> { // Spike garden around the player.
                repeat(if (enraged) 6 else 4) {
                    val x = (player.x + sim.randomRange(-34f, 34f)).coerceIn(arena.left + 8f, arena.right - 8f)
                    val y = (player.y + sim.randomRange(-26f, 40f)).coerceIn(arena.top + 8f, arena.bottom - 8f)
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

    private fun spawnVine(sim: BattleSim, e: Enemy, x: Float) {
        // A vine is a chain of fast segments so it reads as one long hazard.
        repeat(5) { index ->
            sim.spawnBullet(
                kind = BulletKind.VINE,
                x = x, y = -14f - index * 20f,
                vx = 0f, vy = 210f,
                radius = 6f, telegraph = if (index == 0) 0.3f else 0f,
                maxLife = 4f, curve = 0f,
            )
        }
    }

    // ---------------------------------------------------------------------
    // Shared movement helpers
    // ---------------------------------------------------------------------

    /** Sine bobbing around the anchor point, the default idle for a plant. */
    private fun hover(sim: BattleSim, e: Enemy, dt: Float, amplitude: Float, speed: Float) {
        e.bobPhase += dt * 2.1f * speed
        val targetY = e.anchorY + sin(e.bobPhase) * amplitude
        val targetX = e.anchorX + sin(e.bobPhase * 0.53f) * amplitude * 0.7f
        e.vx = (targetX - e.x) / maxOf(dt, 0.0001f)
        e.vy = (targetY - e.y) / maxOf(dt, 0.0001f)
        e.x = targetX
        e.y = targetY
        // Never let a plant sit inside the player's board.
        val top = sim.bandBottom()
        if (e.y > top) e.y = top
    }

    /** Side-to-side patrol inside the plant band. */
    private fun patrol(sim: BattleSim, e: Enemy, dt: Float, speed: Float) {
        val arena = sim.arenaOf()
        if (e.vx == 0f) e.vx = speed
        e.x += e.vx * dt
        if (e.x < arena.left + e.radius) {
            e.x = arena.left + e.radius
            e.vx = abs(e.vx)
        } else if (e.x > arena.right - e.radius) {
            e.x = arena.right - e.radius
            e.vx = -abs(e.vx)
        }
        e.bobPhase += dt * 1.6f
        val targetY = e.anchorY + sin(e.bobPhase) * 7f
        e.vy = (targetY - e.y) / maxOf(dt, 0.0001f)
        e.y = targetY
    }

    private fun integrate(e: Enemy, dt: Float, sim: BattleSim) {
        e.x += e.vx * dt
        e.y += e.vy * dt
        val arena = sim.arenaOf()
        if (e.x < arena.left - 40f) e.x = arena.left - 40f
        if (e.x > arena.right + 40f) e.x = arena.right + 40f
        if (e.y < -30f) e.y = -30f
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
