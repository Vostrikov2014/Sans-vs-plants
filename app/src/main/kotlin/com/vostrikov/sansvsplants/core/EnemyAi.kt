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
            EnemyKind.MAW_KING -> updateMawKing(sim, e, dt)
            EnemyKind.THORN_KING -> updateThornKing(sim, e, dt)
        }
    }

    // --- Sprout: bobs, drifts, spits one aimed seed --------------------------
    private fun updateSprout(sim: BattleSim, e: Enemy, dt: Float) {
        hover(sim, e, dt, amplitude = 9f, speed = 1f)
        if (e.hp <= 0f) return
        e.attackTimer -= dt
        if (e.attackTimer > 0f) return
        if (e.telegraph > 0f) {
            e.telegraph -= dt
            if (e.telegraph <= 0f) {
                val player = sim.player
                // One seed, straight at Sans. The fan of three used to put a wall of balls on
                // the board every time a sprout opened its mouth: with several of them in a
                // wave the middle one was impossible to pick out, so the attack stopped being
                // a thing that can be stepped around and became noise.
                shoot(sim, e, angleTo(e, player.x, player.y), speed = 92f, radius = 4.2f, kind = BulletKind.SEED)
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
        if (runLunge(sim, e, dt, SNAPPER_DASH_SPEED, SNAPPER_DASH_TIME, SNAPPER_DASH_ACCEL, SNAPPER_BRAKE)) return
        hover(sim, e, dt, amplitude = 6f, speed = 1.5f)
        e.attackTimer -= dt
        if (e.attackTimer <= 0f) {
            e.telegraph = SNAPPER_TELEGRAPH
            e.attackTimer = SNAPPER_COOLDOWN
            sim.emitTelegraph(e)
        }
    }

    /**
     * One telegraphed body dash, wind-up to brake, shared by everything that fights with its own
     * body: the snapper and the king of maws.
     *
     * The plant holds still while the ring is up, so the charge starts where the warning was
     * drawn, and the direction is only locked in when the wind-up ends - moving in the meantime
     * changes what he comes for. The cruise is ramped up and braked rather than snapped on, and
     * [stepOnBoard] keeps him on the board for the whole of it.
     *
     * @return true for as long as the dash owns the plant. False means it is idle again, and the
     *         caller decides what the next attack is.
     */
    private fun runLunge(
        sim: BattleSim,
        e: Enemy,
        dt: Float,
        dashSpeed: Float,
        dashTime: Float,
        dashAccel: Float,
        brake: Float,
    ): Boolean {
        when {
            e.telegraph > 0f -> {
                // Wind up standing still, so the dash starts where the ring was drawn.
                e.telegraph -= dt
                e.vx = approach(e.vx, 0f, brake * dt)
                e.vy = approach(e.vy, 0f, brake * dt)
                stepOnBoard(e, dt, sim)
                if (e.telegraph <= 0f) {
                    val a = angleTo(e, sim.player.x, sim.player.y)
                    e.lungeDirX = cos(a)
                    e.lungeDirY = sin(a)
                    e.lungeTimer = dashTime
                }
            }
            e.lungeTimer > 0f -> {
                e.lungeTimer -= dt
                // Ramped up and braked, never snapped on: the player reads the speed
                // building instead of a plant that is suddenly somewhere else.
                val cruise = if (e.lungeTimer > 0f) dashSpeed else 0f
                val rate = if (cruise > 0f) dashAccel else brake
                e.vx = approach(e.vx, e.lungeDirX * cruise, rate * dt)
                e.vy = approach(e.vy, e.lungeDirY * cruise, rate * dt)
                stepOnBoard(e, dt, sim)
            }
            else -> return false
        }
        return true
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
    /**
     * Four patterns, and every one of them is something a flower actually throws: seeds, petals,
     * rows of petals, rain. He fights alone, so nothing on the board belongs to another plant.
     * He used to call in buds - a second body to read while his own shot was already crossing the
     * board - and he used to raise brambles and drive thorns up out of the grass, which are the
     * thorn king's weapons, not his: a crown of petals that also shoots spikes reads as any plant,
     * and the whole point of the third wave is that it is a flower.
     */
    private const val PATTERN_MACHINE_GUN = 0
    private const val PATTERN_RING = 1
    private const val PATTERN_PETAL_WAVE = 2
    private const val PATTERN_PETAL_RAIN = 3
    private const val PATTERN_COUNT = 4

    /**
     * Heights of the wave rows above the grass. The low one sits on the soul itself and has to be
     * jumped; the higher ones only reach a Sans who is already in the air, so they ask him to keep
     * his feet down. The angry half adds the tallest row, which turns waiting into a jump timed
     * between the columns.
     */
    private val WAVE_ROWS = floatArrayOf(10f, 42f)
    private val WAVE_ROWS_ENRAGED = floatArrayOf(10f, 42f, 74f)

    /** Petals per row and the gap between them - long enough to read as one sweeping stalk. */
    private const val WAVE_PETALS = 4
    private const val WAVE_SEGMENT_GAP = 24f

    /**
     * The rain: columns across the board, one of them left dry. Two sheets a beat apart, the
     * second turned by half a column, so standing in the first gap is only half of the answer.
     */
    private const val RAIN_COLUMNS = 9
    private const val RAIN_FALL_SPEED = 88f

    private fun updateFlowerKing(sim: BattleSim, e: Enemy, dt: Float) {
        val hpFraction = e.hpFraction()
        if (hpFraction <= 0.5f) sim.enterBossPhaseTwo(e)
        val enraged = e.phase >= 1
        val speed = if (enraged) 1.75f else 1f
        patrol(sim, e, dt, speed = 34f * speed)
        e.spin += dt * 1.2f

        if (e.castStep > 0) {
            runFlowerCast(sim, e, dt, enraged)
            return
        }

        e.attackTimer -= dt
        if (e.attackTimer > 0f) return

        val pattern = pickPattern(enraged, e.attackIndex)
        e.attackIndex++
        e.castStep = 1
        e.castTimer = if (enraged) 0.28f else 0.45f
        e.phase = if (enraged) 1 else 0
        e.castPattern = pattern
        sim.emitTelegraph(e)
    }

    private fun pickPattern(enraged: Boolean, index: Int): Int {
        val pool = if (enraged) {
            intArrayOf(PATTERN_MACHINE_GUN, PATTERN_RING, PATTERN_PETAL_WAVE, PATTERN_PETAL_RAIN, PATTERN_RING, PATTERN_PETAL_WAVE)
        } else {
            intArrayOf(PATTERN_MACHINE_GUN, PATTERN_RING, PATTERN_PETAL_WAVE, PATTERN_MACHINE_GUN, PATTERN_PETAL_RAIN)
        }
        val chosen = pool[index % pool.size]
        // Avoid repeating the same pattern twice in a row; the rotation stays inside the four
        // patterns there are.
        return if (index > 0 && chosen == pool[(index - 1) % pool.size]) {
            (chosen + 1) % PATTERN_COUNT
        } else {
            chosen
        }
    }

    private fun runFlowerCast(sim: BattleSim, e: Enemy, dt: Float, enraged: Boolean) {
        val pattern = e.castPattern
        e.castTimer -= dt
        if (e.castTimer > 0f) return
        val arena = sim.arenaOf()
        val player = sim.player
        when (pattern) {
            PATTERN_MACHINE_GUN -> { // Machine-gun of seeds aimed where Sans is standing.
                val a = angleTo(e, player.x, player.y) + sim.randomRange(-0.12f, 0.12f)
                shoot(sim, e, a, speed = if (enraged) 122f else 100f, radius = 4f, kind = BulletKind.SEED)
                advance(sim, e, steps = if (enraged) 11 else 8, interval = if (enraged) 0.11f else 0.15f, next = 0)
            }
            PATTERN_RING -> { // Full petal ring, curving outward.
                val count = if (enraged) 18 else 13
                for (i in 0 until count) {
                    val angle = (i.toFloat() / count) * 6.2832f + e.spin
                    shoot(sim, e, angle, speed = 58f, radius = 5f, kind = BulletKind.PETAL, curve = 0.55f)
                }
                finishCast(sim, e, cooldown = if (enraged) 1.5f else 2.1f)
            }
            PATTERN_PETAL_WAVE -> { // Rows of petals swept in from the right at stacked heights.
                val step = e.castStep
                // Measured from the grass, not from the top of the band. Two stacked rows are the
                // whole attack in its calm half: one skims the ground and is jumped, the other
                // hangs exactly where a hop leaves the body, so the answer to the pair is a jump
                // and then feet back on the ground. The third row is kept for the angry half - the
                // sweep is the densest shot there is, and it only earns that on the last phase.
                val heights = if (enraged) WAVE_ROWS_ENRAGED else WAVE_ROWS
                if (step <= heights.size) {
                    val y = arena.bottom - heights[(step - 1).coerceIn(0, heights.size - 1)] +
                        sim.randomRange(-6f, 6f)
                    spawnPetalRow(sim, e, y.coerceIn(arena.top + 8f, arena.bottom - 8f), enraged)
                    advance(sim, e, steps = 99, interval = if (enraged) 0.36f else 0.5f, next = step + 1)
                } else {
                    finishCast(sim, e, cooldown = if (enraged) 1.1f else 1.6f)
                }
            }
            else -> { // Petal rain off the sky, one column left dry.
                val step = e.castStep
                if (step <= 2) {
                    // The dry column moves from cast to cast and stays put inside one, so the gap
                    // is a place the player can walk to rather than a coin flip. attackIndex only
                    // changes between casts, which is what makes it stable here.
                    val dry = (e.attackIndex * 3 + step) % RAIN_COLUMNS
                    for (column in 0 until RAIN_COLUMNS) {
                        if (column == dry) continue
                        // The second sheet is turned by half a column, so the two waves cannot be
                        // answered by standing still in the first one.
                        val offset = if (step == 2) 0.5f else 0f
                        val x = arena.left + arena.width * (column + offset + 0.25f) / RAIN_COLUMNS
                        sim.spawnBullet(
                            kind = BulletKind.PETAL,
                            x = x.coerceIn(arena.left + 6f, arena.right - 6f),
                            // Staggered by hand instead of by a telegraph: the drops are already
                            // falling when they come into view, and the sky above the board is
                            // where a rain cloud is expected to be.
                            y = arena.top - 14f - column * 5f,
                            vx = 0f, vy = RAIN_FALL_SPEED * (if (enraged) 1.18f else 1f),
                            radius = 4.6f, telegraph = 0f, maxLife = 4f,
                        )
                    }
                    advance(sim, e, steps = 2, interval = if (enraged) 0.7f else 0.95f, next = step + 1)
                } else {
                    finishCast(sim, e, cooldown = if (enraged) 1.5f else 2.2f)
                }
            }
        }
    }

    /**
     * A row of petals crossing the board: the same four-body stalk the bramble used to be, but
     * loose petals, which is what this king has to throw. It enters from beyond the right edge,
     * which is where the boss' attacks come from.
     */
    private fun spawnPetalRow(sim: BattleSim, e: Enemy, y: Float, enraged: Boolean) {
        val startX = sim.viewWidthForAi() + 14f
        repeat(WAVE_PETALS) { index ->
            sim.spawnBullet(
                kind = BulletKind.PETAL,
                x = startX + index * WAVE_SEGMENT_GAP, y = y,
                vx = if (enraged) -168f else -140f, vy = 0f,
                radius = 5f, telegraph = if (index == 0) 0.3f else 0f,
                maxLife = 5f, curve = 0f,
            )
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

    // --- The king of maws --------------------------------------------------
    /**
     * The second king fights with the one thing the other two hold in reserve: his own body. He
     * is a crown of snap-traps, and he closes the distance the way a snapper does, only further,
     * slower to wind up and with a hit point pool behind him - so the answer is never to stand and
     * trade, it is to be somewhere else when the wind-up ends.
     *
     * Between the charges he shoots, and what he shoots is not the flower king's shot: the seeds
     * lead Sans along his own velocity, which punishes running in a straight line and leaves
     * standing still safe. That is the opposite of everything else in the game, and it is why he
     * is the fight the player meets second rather than first.
     */
    private const val MAW_TELEGRAPH = 0.62f
    private const val MAW_COOLDOWN = 2.2f
    private const val MAW_COOLDOWN_ENRAGED = 1.5f
    private const val MAW_DASH_SPEED = 186f
    private const val MAW_DASH_SPEED_ENRAGED = 232f
    private const val MAW_DASH_TIME = 0.7f
    private const val MAW_DASH_ACCEL = 1500f
    private const val MAW_BRAKE = 300f

    private const val MAW_PATTERN_FAN = 0
    private const val MAW_PATTERN_RING = 1
    private const val MAW_PATTERN_LEAD = 2
    private const val MAW_PATTERN_LUNGE = 3

    /**
     * Shot, body, shot, shot - and in the angry half the body comes twice. Nothing is added to his
     * set when he goes angry: the one thing the player has learned, that a shot is followed by a
     * breath of safety, is what stops being true, which is a harder fight for exactly the reason
     * a returning boss should be.
     */
    private val MAW_CYCLE = intArrayOf(MAW_PATTERN_FAN, MAW_PATTERN_LUNGE, MAW_PATTERN_RING, MAW_PATTERN_LEAD)
    private val MAW_CYCLE_ENRAGED = intArrayOf(
        MAW_PATTERN_FAN, MAW_PATTERN_LUNGE, MAW_PATTERN_LEAD, MAW_PATTERN_LUNGE, MAW_PATTERN_RING, MAW_PATTERN_LEAD,
    )

    private fun updateMawKing(sim: BattleSim, e: Enemy, dt: Float) {
        if (e.hpFraction() <= 0.5f) sim.enterBossPhaseTwo(e)
        val enraged = e.phase >= 1

        if (runLunge(sim, e, dt, if (enraged) MAW_DASH_SPEED_ENRAGED else MAW_DASH_SPEED, MAW_DASH_TIME, MAW_DASH_ACCEL, MAW_BRAKE)) return

        if (e.castStep > 0) {
            runMawCast(sim, e, dt, enraged)
            return
        }

        // Shorter legs than the flower king's: the dash is what makes him, and a boss that both
        // paced fast and charged would need no shot at all.
        patrol(sim, e, dt, speed = 26f * (if (enraged) 1.5f else 1f))
        e.spin += dt * 0.8f
        e.attackTimer -= dt
        if (e.attackTimer > 0f) return

        val cycle = if (enraged) MAW_CYCLE_ENRAGED else MAW_CYCLE
        val next = cycle[e.attackIndex % cycle.size]
        e.attackIndex++
        if (next == MAW_PATTERN_LUNGE) {
            e.telegraph = MAW_TELEGRAPH
            // The cooldown also covers the dash itself, which is what keeps the shot that follows
            // from arriving the instant he gets home.
            e.attackTimer = if (enraged) MAW_COOLDOWN_ENRAGED else MAW_COOLDOWN
            sim.emitTelegraph(e)
            return
        }
        e.castStep = 1
        e.castTimer = if (enraged) 0.3f else 0.46f
        e.castPattern = next
        sim.emitTelegraph(e)
    }

    private fun runMawCast(sim: BattleSim, e: Enemy, dt: Float, enraged: Boolean) {
        e.castTimer -= dt
        if (e.castTimer > 0f) return
        val player = sim.player
        when (e.castPattern) {
            MAW_PATTERN_FAN -> { // Five seeds out of an open maw, the middle one dead on him.
                val a = angleTo(e, player.x, player.y)
                for (index in -2..2) {
                    shoot(sim, e, a + index * 0.22f, speed = 104f, radius = 4.2f, kind = BulletKind.SEED)
                }
                finishCast(sim, e, cooldown = if (enraged) 1.1f else 1.7f)
            }
            MAW_PATTERN_LEAD -> { // Three bursts where he is *going*, not where he stands.
                val step = e.castStep
                for (index in 0 until 3) {
                    val lead = 0.26f + index * 0.1f
                    shoot(
                        sim, e,
                        angleTo(e, player.x + player.vx * lead, player.y + player.vy * lead),
                        speed = 116f, radius = 4f, kind = BulletKind.SEED,
                    )
                }
                advance(sim, e, steps = if (enraged) 3 else 2, interval = 0.36f, next = step + 1)
            }
            else -> { // A ring of petals, curving the other way from the flower king's.
                val step = e.castStep
                val count = if (enraged) 14 else 11
                for (index in 0 until count) {
                    val angle = (index.toFloat() / count) * 6.2832f + step * 0.3f
                    shoot(sim, e, angle, speed = 64f, radius = 4.8f, kind = BulletKind.PETAL, curve = -0.75f)
                }
                advance(sim, e, steps = if (enraged) 2 else 1, interval = 0.52f, next = step + 1)
            }
        }
    }

    // --- The king of thorns ------------------------------------------------
    /**
     * The third king is a bramble that has outgrown its pot: the most hit points in the game, the
     * slowest feet, and no interest in closing the distance, because he does not have to. His shot
     * takes space away instead of trying to hit a moving body - a cage of thorns that comes up
     * around Sans with one row left open, a spiral that carves the board, a volley of thorns fired
     * in a wide, slow arc, a bramble swept in from beyond the right edge at stacked heights.
     *
     * None of the four can be answered the same way, and none of them is what the first two kings
     * do: the flower king fills rows with petals, the maw king fills the distance with his body,
     * this one fills the space around the player with wood - and now also owns the bramble sweep,
     * which was the flower king's until it became clear that a flower does not throw thorns.
     */
    private const val THORN_PATTERN_CAGE = 0
    private const val THORN_PATTERN_SPIRAL = 1
    private const val THORN_PATTERN_VOLLEY = 2
    private const val THORN_PATTERN_BRAMBLE = 3

    /**
     * Heights of the bramble rows above the grass. The low one sits on the soul itself and has to
     * be jumped; the higher ones only reach a Sans who is already in the air. The angry half adds
     * the tallest row.
     */
    private val VINE_ROWS = floatArrayOf(10f, 42f)
    private val VINE_ROWS_ENRAGED = floatArrayOf(10f, 42f, 74f)

    /** Segments per stalk and the gap between them - long enough to read as one bramble. */
    private const val VINE_SEGMENTS = 4
    private const val VINE_SEGMENT_GAP = 22f

    /**
     * Radius of the cage: wider than a dodge carries and narrower than a run, so getting out of it
     * is a decision about which of the two to spend.
     */
    private const val THORN_CAGE_RADIUS = 34f

    /** Long enough to see all eight thorns arrive, short enough that it is still a threat. */
    private const val THORN_CAGE_TELEGRAPH = 0.85f

    /** The gap between the two arms of his spiral, a bit past half a turn. */
    private const val THORN_SPIRAL_ARM = 2.4f

    /** A wall, a hedge, a volley, a bramble, in that order, forever: the angry half only runs it tighter. */
    private val THORN_CYCLE = intArrayOf(
        THORN_PATTERN_CAGE, THORN_PATTERN_SPIRAL, THORN_PATTERN_VOLLEY, THORN_PATTERN_BRAMBLE,
    )

    private fun updateThornKing(sim: BattleSim, e: Enemy, dt: Float) {
        if (e.hpFraction() <= 0.5f) sim.enterBossPhaseTwo(e)
        val enraged = e.phase >= 1

        if (e.castStep > 0) {
            runThornCast(sim, e, dt, enraged)
            return
        }

        patrol(sim, e, dt, speed = 18f * (if (enraged) 1.6f else 1f))
        // He turns at a steady pace and the spiral is built on that angle, so the arms visibly
        // grow out of him instead of appearing at random bearings.
        e.spin += dt * (if (enraged) 1.5f else 0.9f)
        e.attackTimer -= dt
        if (e.attackTimer > 0f) return

        e.castStep = 1
        e.castTimer = if (enraged) 0.32f else 0.5f
        e.castPattern = THORN_CYCLE[e.attackIndex % THORN_CYCLE.size]
        e.attackIndex++
        sim.emitTelegraph(e)
    }

    private fun runThornCast(sim: BattleSim, e: Enemy, dt: Float, enraged: Boolean) {
        e.castTimer -= dt
        if (e.castTimer > 0f) return
        val arena = sim.arenaOf()
        val player = sim.player
        when (e.castPattern) {
            THORN_PATTERN_CAGE -> { // Thorns come up around him, the row facing left left open.
                val count = if (enraged) 8 else 6
                val door = count / 2
                for (index in 0 until count) {
                    // A cage without a door is a coin flip and not an attack. The opening is
                    // always the side away from the plants, so the answer is to run for it and the
                    // thorns on the far half are what keeps the run short.
                    if (index == door) continue
                    val angle = index * (6.2832f / count)
                    val x = (player.x + cos(angle) * THORN_CAGE_RADIUS)
                        .coerceIn(arena.left + 8f, arena.right - 8f)
                    // Squashed vertically: the board is only so tall, and a true circle would put
                    // half of the cage above the reach of a jump anyway.
                    val y = (player.y + sin(angle) * THORN_CAGE_RADIUS * 0.72f)
                        .coerceIn(arena.top + 8f, arena.bottom - 4f)
                    sim.spawnBullet(
                        kind = BulletKind.SPIKE, x = x, y = y, vx = 0f, vy = 0f,
                        radius = 5.4f, telegraph = THORN_CAGE_TELEGRAPH, maxLife = 3.2f, stationary = true,
                    )
                }
                finishCast(sim, e, cooldown = if (enraged) 1.9f else 2.6f)
            }
            THORN_PATTERN_SPIRAL -> { // Two arms turning out of him, one shot at a time.
                val step = e.castStep
                val base = e.spin * 2.4f + step * 0.55f
                for (arm in 0..1) {
                    shoot(
                        sim, e, base + arm * THORN_SPIRAL_ARM,
                        speed = 78f, radius = 4.6f, kind = BulletKind.PETAL, curve = 0.22f,
                    )
                }
                advance(sim, e, steps = if (enraged) 11 else 8, interval = if (enraged) 0.15f else 0.19f, next = step + 1)
            }
            THORN_PATTERN_VOLLEY -> { // A volley of thorns driven at him in a wide arc, slow enough to walk round.
                val a = angleTo(e, player.x, player.y)
                val arms = if (enraged) 7 else 5
                for (index in 0 until arms) {
                    shoot(
                        sim, e, a + (index - (arms - 1) / 2f) * 0.19f,
                        speed = 78f, radius = 5f, kind = BulletKind.SPIKE,
                    )
                }
                finishCast(sim, e, cooldown = if (enraged) 1.4f else 2.0f)
            }
            else -> { // The bramble: two rows of hooked stalks crossing the board, the tall one added angry.
                val step = e.castStep
                val heights = if (enraged) VINE_ROWS_ENRAGED else VINE_ROWS
                if (step <= heights.size) {
                    val y = arena.bottom - heights[(step - 1).coerceIn(0, heights.size - 1)] +
                        sim.randomRange(-6f, 6f)
                    spawnVine(sim, e, y.coerceIn(arena.top + 8f, arena.bottom - 8f))
                    advance(sim, e, steps = 99, interval = 0.42f, next = step + 1)
                } else {
                    finishCast(sim, e, cooldown = if (enraged) 1.5f else 2.1f)
                }
            }
        }
    }

    /**
     * A vine is a chain of fast segments so it reads as one long hazard, four of them: the gap is
     * wide enough that the stalk stays legible on the move. It enters from beyond the right edge,
     * which is where the boss' attacks come from.
     */
    private fun spawnVine(sim: BattleSim, e: Enemy, y: Float) {
        val startX = sim.viewWidthForAi() + 14f
        repeat(VINE_SEGMENTS) { index ->
            sim.spawnBullet(
                kind = BulletKind.VINE,
                x = startX + index * VINE_SEGMENT_GAP, y = y,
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
