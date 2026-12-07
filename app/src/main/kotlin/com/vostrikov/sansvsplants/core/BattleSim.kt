package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Things that happened during a step and that the presentation layer reacts to. */
enum class SimEvent {
    BONE_SWUNG, BONE_THROWN, BONE_CAUGHT, BONE_BACK_IN_HAND, SWING_CHAIN_BROKEN,
    BLASTER_SUMMONED, BLASTER_CHARGED, BLASTER_FIRED,
    ENEMY_HIT, ENEMY_KILLED, ENEMY_STUNNED, ENEMY_SPAWNED, ATTACK_TELEGRAPH,
    BULLET_SPAWNED, BULLET_DESTROYED, BULLET_VANISHED,
    HEART_DROPPED, HEART_PICKED, HEART_LANDED,
    PLAYER_HIT, PLAYER_DIED, LAST_BREATH, MODE_ENTERED, MODE_EXITED,
    PLAYER_JUMPED, PLAYER_LANDED, PLAYER_DODGED,
    WAVE_STARTED, WAVE_CLEARED, BOSS_PHASE_TWO, RUN_WON,
}

/**
 * @param type   what happened
 * @param x,y    world position of the happening (0 when irrelevant)
 * @param amount damage / score / any numeric payload
 */
data class BattleEvent(
    val type: SimEvent,
    val x: Float,
    val y: Float,
    val amount: Float,
    /**
     * A second, unrelated number for the few events that need one: [SimEvent.ENEMY_KILLED] and
     * [SimEvent.RUN_WON] report the [EnemyKind] as an ordinal here, so the score that floats off
     * the board is the one the kill actually paid out and the victory toast names the king who
     * fell - instead of both being guessed from hit points, which the three kings scale past
     * each other on from wave to wave.
     */
    val extra: Float = 0f,
)

/**
 * Player intent for one frame. The touch layer fills it, the sim consumes it.
 *
 * Only one horizontal axis: Sans walks on grass, so the stick no longer steers a
 * hovering body through the air. [wantJump] is a tap (a press, consumed each step) while
 * [jumpHeld] is the live state of the same control, which is what decides whether a jump
 * keeps rising or is cut short into a hop.
 */
class BattleInput {
    /** Normalised-ish move axis, -1..1. */
    var moveX: Float = 0f

    /** Set true for exactly one step to request a jump. */
    var wantJump: Boolean = false

    /** True while the jump control is being held down. */
    var jumpHeld: Boolean = false

    /** Set true for exactly one step to request the dodge burst. */
    var wantDodge: Boolean = false

    /** Set true to request the next swing of the melee chain. */
    var wantSwing: Boolean = false

    /** Set true for exactly one step to request the bone throw (ability). */
    var wantThrow: Boolean = false

    /** Set true for exactly one step to toggle the second (blue) form. */
    var wantModeToggle: Boolean = false

    /** Set true for exactly one step to summon a blaster skull. */
    var wantBlaster: Boolean = false

    /** When positive the aim is forced to this angle, otherwise auto-aim is used. */
    var aimOverride: Float? = null

    fun consume() {
        wantSwing = false
        wantThrow = false
        wantModeToggle = false
        wantBlaster = false
        wantJump = false
        wantDodge = false
    }
}

enum class RunState { FIGHTING, BREAK, WON, LOST }

/**
 * The whole fight, frame by frame. Pure Kotlin: it knows nothing about
 * textures, screens or audio, which is what makes it unit-testable.
 */
class BattleSim(
    val cfg: GameConfig = GameConfig.Default,
    private val rng: Random = Random(0x5EEDL),
) {
    val player = Player(cfg)
    private val bones = ArrayList<Bone>(8)
    private val blasters = ArrayList<Blaster>(4)
    private val enemies = ArrayList<Enemy>(12)
    private val bullets = ArrayList<Bullet>(64)
    private val pickups = ArrayList<Pickup>(4)
    private val events = ArrayList<BattleEvent>(16)
    private val pendingSpawns = ArrayList<WaveDirector.EnemySpec>(8)

    /**
     * Plants requested while [enemies] is being walked. Appending to a list with a live iterator
     * throws ConcurrentModificationException, and a plant asked for by an update of another plant
     * is exactly that: it is how the third wave used to kill the render thread, back when the
     * flower king called buds in from inside his own cast. The king fights alone now, so nothing
     * should reach this queue, but a reinforcement added again joins the board after the walk
     * instead of taking the game down with it - one frame later at the newest.
     */
    private val deferredEnemies = ArrayList<Enemy>(4)
    private var walkingEnemies = false

    val input = BattleInput()

    var arena: Arena = Arena.of(ViewLayout.DEFAULT_WIDTH, ViewLayout.REFERENCE_HEIGHT)
        private set

    var viewWidth: Float = ViewLayout.DEFAULT_WIDTH; private set
    var viewHeight: Float = ViewLayout.REFERENCE_HEIGHT; private set

    var time: Float = 0f; private set
    var wave: Int = 0; private set
    var state: RunState = RunState.FIGHTING; private set
    var breakTimer: Float = 0f; private set

    var score: Long = 0L; private set
    var kills: Int = 0; private set
    var combo: Int = 0; private set
    var comboTimer: Float = 0f; private set
    var hitStop: Float = 0f; private set
    var damageDealt: Float = 0f; private set

    /**
     * How many hearts this run has walked into. Nothing is ever refused, so this is also how many
     * lives the bank holds beyond the [GameConfig.startingHearts] it began with - the row the
     * results screen shows, and the number that makes "how many did I pick up" readable at all.
     */
    var heartsPicked: Int = 0; private set

    /** Incremented so pooled entity ids stay unique for hit tracking. */
    private var nextId: Int = 1
    private var bossPhaseTwo: Boolean = false

    /** Targets already cut by the swing in progress; cleared when it restarts. */
    private val swingHitIds = HashSet<Int>(8)

    /** True once the player chose to keep fighting after the boss. */
    var endless: Boolean = false
        private set

    /** Snapshot accessors for the renderer; never mutate through them. */
    fun bones(): List<Bone> = bones
    fun blasters(): List<Blaster> = blasters
    fun enemies(): List<Enemy> = enemies
    fun bullets(): List<Bullet> = bullets
    fun pickups(): List<Pickup> = pickups

    /** Drains the events produced since the last call. */
    fun drainEvents(): List<BattleEvent> {
        if (events.isEmpty()) return emptyList()
        val copy = ArrayList(events)
        events.clear()
        return copy
    }

    fun setViewport(width: Float, height: Float) {
        val first = viewHeight == ViewLayout.REFERENCE_HEIGHT && wave == 0
        viewWidth = width
        viewHeight = height
        arena = Arena.of(width, height)
        if (first) {
            placePlayerAtStart()
        } else {
            player.x = arena.clampX(player.x)
            // The grass line moves with the viewport, so feet already on it stay on it.
            player.y = if (player.grounded) standingY() else player.y.coerceIn(ceilingY(), standingY())
        }
    }

    /** y of Sans' body centre while he stands on the grass. */
    private fun standingY(): Float = arena.standY(cfg.playerStandHeight)

    /** The highest a jump may carry him. */
    private fun ceilingY(): Float = arena.ceilingY(player.cfgRadius())

    /** Sans waits on the left of the board: the plants come to him, he walks in. */
    private fun placePlayerAtStart() {
        player.x = arena.left + arena.width * 0.16f
        player.y = standingY()
        player.vy = 0f
        player.grounded = true
        player.aimAngle = 0f
        player.facing = 1f
    }

    fun start() {
        placePlayerAtStart()
        startNextWave()
    }

    // ---------------------------------------------------------------------
    // Main step
    // ---------------------------------------------------------------------

    fun update(rawDelta: Float) {
        var dt = rawDelta.coerceIn(0f, 1f / 20f)
        if (hitStop > 0f) {
            // Freeze everything but the timer for a couple of frames on impact.
            hitStop -= dt
            drainEvents()
            return
        }
        time += dt

        when (state) {
            RunState.FIGHTING -> stepFighting(dt)
            RunState.BREAK -> {
                breakTimer -= dt
                stepBreak(dt)
                if (breakTimer <= 0f) startNextWave()
            }
            RunState.WON, RunState.LOST -> updateEffectsOnly(dt)
        }

        if (comboTimer > 0f) {
            comboTimer -= dt
            if (comboTimer <= 0f) combo = 0
        }
        player.animTime += dt
        player.throwAnim = (player.throwAnim - dt).coerceAtLeast(0f)
        player.hurtAnim = (player.hurtAnim - dt).coerceAtLeast(0f)
        player.modeFlash = (player.modeFlash - dt).coerceAtLeast(0f)
        input.consume()
    }

    private fun stepFighting(dt: Float) {
        updatePlayer(dt)
        tickPendingSpawns(dt)
        updateBones(dt)
        updateBlasters(dt)
        updateEnemies(dt)
        updateBullets(dt)
        resolvePlayerDamage()
        // After the damage: a heart walked into in the same frame it got hit still has to
        // wait, because a dead Sans cannot pick anything up.
        updatePickups(dt)
        checkWaveCleared()
    }

    /**
     * The break between the waves is not a time-out. The board is already swept, so Sans keeps
     * full control of his feet - walking, jumping, the dodge and the bone - and every cooldown
     * runs down while the next wave is being planned. Nothing can hurt him here: there is
     * nothing left shooting, and [resolvePlayerDamage] is not part of this step.
     */
    private fun stepBreak(dt: Float) {
        updatePlayer(dt)
        updateBones(dt)
        updateBlasters(dt)
        updatePickups(dt)
        for (e in enemies) if (e.dying) e.deathTimer -= dt
    }

    /** Everything that must keep animating even when the fight is over. */
    private fun updateEffectsOnly(dt: Float) {
        updateBones(dt)
        updateBullets(dt)
        updateBlasters(dt)
        for (e in enemies) if (e.dying) e.deathTimer -= dt
    }

    // ---------------------------------------------------------------------
    // Player
    // ---------------------------------------------------------------------

    /**
     * Grounded movement: the stick drives him along the grass, [BattleInput.wantJump]
     * throws him into the air and gravity brings him back. The dodge is a flat burst that
     * ignores gravity for its duration, which is what lets it slide through a row of seeds.
     */
    private fun updatePlayer(dt: Float) {
        val p = player
        if (!p.alive) return

        p.invulnTimer = (p.invulnTimer - dt).coerceAtLeast(0f)
        p.throwCooldown = (p.throwCooldown - dt).coerceAtLeast(0f)
        p.blasterCooldown = (p.blasterCooldown - dt).coerceAtLeast(0f)
        p.swingCooldown = (p.swingCooldown - dt).coerceAtLeast(0f)
        p.modeCooldown = (p.modeCooldown - dt).coerceAtLeast(0f)
        p.dashCooldown = (p.dashCooldown - dt).coerceAtLeast(0f)
        p.dashIFrame = (p.dashIFrame - dt).coerceAtLeast(0f)
        p.jumpBuffer = (p.jumpBuffer - dt).coerceAtLeast(0f)
        p.coyote = (p.coyote - dt).coerceAtLeast(0f)

        if (input.wantJump) p.jumpBuffer = cfg.jumpBufferWindow
        if (input.wantDodge && p.canDodge()) startDodge(input.moveX)

        val swingFactor = p.swingSpeedFactor()
        if (p.dashTimer > 0f) {
            // Mid-dodge: a flat, unstoppable glide, no gravity and no steering.
            p.dashTimer -= dt
            p.vx = cfg.dashSpeed * p.dashDir
            p.vy = 0f
            p.moving = true
            advanceWalk(dt, 0f)
        } else {
            if (p.jumpBuffer > 0f && p.canJump()) startJump()
            val walk = p.currentSpeed() * p.damageSpeedFactor() * swingFactor * clampAxis(input.moveX)
            // Horizontal velocity is set directly: walking must feel 1:1 with the thumb.
            p.vx = walk
            p.vy += cfg.gravity * dt
            if (!p.grounded) {
                p.jumpRise += dt
                // Letting go early clips the rise, so a tap is a hop and a hold is a full jump.
                if (p.jumpCutAvailable && !input.jumpHeld && p.jumpRise >= cfg.jumpMinHold && p.vy < 0f) {
                    p.vy *= cfg.jumpCutFactor
                    p.jumpCutAvailable = false
                }
            }
            p.moving = abs(walk) > 4f || !p.grounded
            advanceWalk(dt, if (p.grounded) abs(walk) else 0f)
        }

        val floor = standingY()
        val ceiling = ceilingY()
        val wasAirborne = !p.grounded
        p.x = (p.x + p.vx * dt).coerceIn(arena.left + p.cfgRadius(), arena.right - p.cfgRadius())
        p.y += p.vy * dt
        if (p.y >= floor) {
            val impact = p.vy
            p.y = floor
            p.vy = 0f
            p.grounded = true
            p.coyote = cfg.coyoteTime
            p.jumpRise = 0f
            p.jumpCutAvailable = false
            // amount is the landing speed, so the dust can weigh the drop.
            if (wasAirborne) events.add(BattleEvent(SimEvent.PLAYER_LANDED, p.x, floor, impact))
        } else {
            p.grounded = false
            if (p.y <= ceiling) {
                p.y = ceiling
                // Bumping the top of the jump band kills the rise instead of bouncing.
                if (p.vy < 0f) p.vy = 0f
            }
        }

        p.aimAngle = input.aimOverride ?: autoAimAngle()
        if (p.swingPhase == SwingPhase.NONE && p.dashTimer <= 0f) turnTowards(input.moveX)

        handleMode(dt)

        if (input.wantSwing && p.canSwing()) startSwing()
        if (input.wantThrow && p.canThrow()) throwBone()
        if (input.wantBlaster && p.mode == CombatMode.BLUE) summonBlaster()

        updateSwing(dt)
    }

    /** Leaves the grass. The rise can be cut short by releasing the button, once per jump. */
    private fun startJump() {
        val p = player
        p.vy = -cfg.jumpSpeed
        p.grounded = false
        p.jumpBuffer = 0f
        p.coyote = 0f
        p.jumpRise = 0f
        p.jumpCutAvailable = true
        events.add(BattleEvent(SimEvent.PLAYER_JUMPED, p.x, p.y, 0f))
    }

    /**
     * Opens the dodge: the direction is the one held at the moment of the press (or the
     * way he looks at when nothing is held), and the brief invulnerability outlasts the
     * burst itself so a hit that lands on the very first frame after it still counts.
     */
    private fun startDodge(moveX: Float) {
        val p = player
        val mx = clampAxis(moveX)
        p.dashDir = when {
            mx < -0.15f -> -1f
            mx > 0.15f -> 1f
            else -> p.facing
        }
        p.dashTimer = cfg.dashDuration
        p.dashCooldown = cfg.dashCooldown
        p.dashIFrame = cfg.dashInvulnerability
        events.add(BattleEvent(SimEvent.PLAYER_DODGED, p.x, p.y, p.dashDir))
    }

    /**
     * The walk cycle is driven by the distance actually covered, so the legs never
     * run at a fixed tempo while Sans slides at half speed.
     */
    private fun advanceWalk(dt: Float, speed: Float) {
        val p = player
        p.stride = (speed / p.currentSpeed()).coerceIn(0f, 1f)
        if (speed <= 4f) return
        p.walkPhase += dt * (speed / cfg.walkStrideLength)
        if (p.walkPhase >= 1f) p.walkPhase -= floor(p.walkPhase)
    }

    /** Sans faces where he walks; standing still he faces what he aims at. */
    private fun turnTowards(mx: Float) {
        val p = player
        when {
            mx < -0.35f -> p.facing = -1f
            mx > 0.35f -> p.facing = 1f
            else -> {
                val aimCos = cos(p.aimAngle)
                if (abs(aimCos) > 0.35f) p.facing = if (aimCos < 0f) -1f else 1f
            }
        }
    }

    // ---------------------------------------------------------------------
    // Bone melee: the primary attack, a three-hit chain
    // ---------------------------------------------------------------------

    /**
     * Opens the next swing of the chain. Only a landed hit keeps the chain alive,
     * so mashing gives jab - jab - finisher and a missed swing starts over.
     */
    private fun startSwing() {
        val p = player
        val aim = p.aimAngle
        val index = if (p.chainTimer > 0f) (p.swingIndex + 1).coerceAtMost(2) else 0
        val finisher = index >= 2
        p.swingIndex = index
        p.chainTimer = 0f
        p.swingPhase = SwingPhase.WINDUP
        p.swingTimer = cfg.swingWindup
        p.swingProgress = 0f
        p.swingAngle = aim
        p.facing = if (cos(aim) < 0f) -1f else 1f
        swingHitIds.clear()
        // The step into the swing closes the last few units of distance along the grass:
        // the vertical aim is what the arc already covers, and a y-lunge would dig him
        // through the ground or launch him off it.
        val lunge = cfg.swingLunge * (if (finisher) 1.25f else 1f)
        p.x = (p.x + cos(aim) * lunge).coerceIn(arena.left + p.cfgRadius(), arena.right - p.cfgRadius())
        events.add(BattleEvent(SimEvent.BONE_SWUNG, p.x, p.y, index.toFloat()))
    }

    /** Advances the windup / active / recovery timeline of the swing in flight. */
    private fun updateSwing(dt: Float) {
        val p = player
        if (p.swingPhase == SwingPhase.NONE) {
            if (p.chainTimer > 0f) {
                p.chainTimer -= dt
                if (p.chainTimer <= 0f && p.swingIndex > 0) {
                    p.swingIndex = 0
                    events.add(BattleEvent(SimEvent.SWING_CHAIN_BROKEN, p.x, p.y, 0f))
                }
            }
            return
        }

        val total = cfg.swingWindup + cfg.swingActive + cfg.swingRecovery
        p.swingProgress = (p.swingProgress + dt / total).coerceAtMost(1f)
        p.swingTimer -= dt

        when (p.swingPhase) {
            SwingPhase.WINDUP -> if (p.swingTimer <= 0f) {
                p.swingPhase = SwingPhase.ACTIVE
                p.swingTimer = cfg.swingActive
            }
            SwingPhase.ACTIVE -> {
                resolveSwingHits()
                if (p.swingTimer <= 0f) {
                    p.swingPhase = SwingPhase.RECOVERY
                    p.swingTimer = cfg.swingRecovery
                }
            }
            SwingPhase.RECOVERY -> if (p.swingTimer <= 0f) closeSwing()
            SwingPhase.NONE -> Unit
        }
    }

    private fun closeSwing() {
        val p = player
        val finisher = p.swingIndex >= 2
        p.swingPhase = SwingPhase.NONE
        p.swingTimer = 0f
        p.swingProgress = 0f
        p.swingCooldown = cfg.swingCooldown * (if (finisher) 1.5f else 0.45f)
        if (finisher) {
            p.swingIndex = 0
            p.chainTimer = 0f
        }
    }

    /** Everything inside the swept arc in front of Sans is cut by this swing. */
    private fun resolveSwingHits() {
        val p = player
        val blue = p.mode == CombatMode.BLUE
        val finisher = p.swingIndex >= 2
        val arc = if (finisher) cfg.swingFinisherArc else cfg.swingArc
        val reach = cfg.swingRange * (if (finisher) 1.15f else 1f)
        val base = (if (blue) cfg.swingDamageBlue else cfg.swingDamageWhite) *
            (if (finisher) cfg.swingFinisherMultiplier else 1f)

        for (e in enemies) {
            if (!e.alive || e.dying || e.spawnGrace > 0f) continue
            if (swingHitIds.contains(e.id)) continue
            val dx = e.x - p.x
            val dy = e.y - p.y
            val dist = hypot(dx, dy)
            if (dist > reach + e.radius) continue
            if (abs(angleDelta(atan2(dy, dx), p.swingAngle)) > arc * 0.5f) continue
            swingHitIds.add(e.id)
            // The blue form keeps its read: a plant caught holding still takes more.
            val stationary = blue && e.isStationary()
            var damage = base * p.damageMultiplier()
            if (stationary) damage *= cfg.blueStationaryMultiplier
            val applied = e.takeDamage(damage)
            if (applied <= 0f) continue
            shove(e, dx, dy, dist, if (finisher) 1.8f else 1f)
            onEnemyDamaged(e, applied, blue = blue, stunned = stationary)
            if (finisher) hitStop = cfg.hitStopDuration * 1.8f
        }
        if (swingHitIds.isNotEmpty()) p.chainTimer = cfg.swingChainWindow
    }

    /**
     * A hit plant is shoved away, anchor included: the plants move around their
     * anchor, so pushing only the body would be undone on the very next frame.
     */
    private fun shove(e: Enemy, dx: Float, dy: Float, dist: Float, power: Float) {
        val nx = if (dist > 0.001f) dx / dist else player.facing
        val ny = if (dist > 0.001f) dy / dist else 0f
        val push = cfg.swingKnockback * power * (if (e.isBoss) 0.22f else 1f)
        val bandLeft = viewWidth * ViewLayout.ENEMY_BAND_LEFT - 10f
        val bandRight = viewWidth * ViewLayout.ENEMY_BAND_RIGHT + 10f
        e.anchorX = (e.anchorX + nx * push).coerceIn(bandLeft, bandRight)
        e.anchorY = (e.anchorY + ny * push * 0.7f).coerceIn(arena.top + e.radius, arena.bottom - e.radius)
        e.x = (e.x + nx * push).coerceIn(arena.left - 20f, viewWidth)
        e.y = (e.y + ny * push).coerceIn(-10f, viewHeight + 10f)
        // Kept moving for a moment, so a shoved plant is not instantly "stationary".
        e.vx += nx * push * 2f
        e.vy += ny * push * 2f
    }

    private fun clampAxis(v: Float) = v.coerceIn(-1f, 1f)

    /**
     * The blue form is the player's decision and nothing else: the gauge starts full,
     * refills on its own while Sans stays white, and entering costs a toll instead of
     * asking for permission. Taking a hit tops the gauge up as a bonus - it is never
     * the way in.
     */
    private fun handleMode(dt: Float) {
        val p = player
        if (p.mode == CombatMode.WHITE && p.attention < cfg.maxAttention) {
            p.attention = (p.attention + cfg.attentionRegenPerSecond * dt).coerceAtMost(cfg.maxAttention)
        }
        if (input.wantModeToggle) {
            if (p.mode == CombatMode.WHITE && p.canEnterBlueMode) {
                p.mode = CombatMode.BLUE
                p.attention = (p.attention - cfg.modeEnterCost).coerceAtLeast(0f)
                p.modeFlash = 0.5f
                p.modeCooldown = 0f
                hitStop = 0.09f
                events.add(BattleEvent(SimEvent.MODE_ENTERED, p.x, p.y, p.attention))
            } else if (p.mode == CombatMode.BLUE) {
                exitBlueMode()
            }
        }
        if (p.mode == CombatMode.BLUE) {
            p.attention -= cfg.modeDrainPerSecond * dt
            if (p.attention <= 0f) {
                p.attention = 0f
                exitBlueMode()
            }
        }
    }

    /**
     * Dropping out of the blue form is instant and unconditional: staying in it while a
     * seed is inbound would make the form a trap. What follows is a short lock, so the
     * eye cannot be lit again on the very next frame.
     */
    private fun exitBlueMode() {
        if (player.mode == CombatMode.BLUE) {
            player.mode = CombatMode.WHITE
            player.modeFlash = 0.35f
            player.modeCooldown = cfg.modeSwitchCooldown
            events.add(BattleEvent(SimEvent.MODE_EXITED, player.x, player.y, player.attention))
        }
    }

    // ---------------------------------------------------------------------
    // Bone throw: the ability of the white form, out and back like a hammer
    // ---------------------------------------------------------------------

    /**
     * The ability of the white form: the hand is emptied, the bone flies out and
     * homes back. [Player.canThrow] already refuses to fire in mid-arc, so nothing
     * here interrupts a swing; what the throw does cost is the combo, because it is
     * a different rhythm and the chain starts over afterwards.
     */
    private fun throwBone() {
        val p = player
        val angle = p.aimAngle
        val bone = Bone(nextId++)
        bone.x = p.x + cos(angle) * 9f
        bone.y = p.y + sin(angle) * 9f + 2f
        bone.vx = cos(angle) * cfg.boneLaunchSpeed
        bone.vy = sin(angle) * cfg.boneLaunchSpeed
        bone.angle = angle
        bone.state = BoneState.OUTBOUND
        bones.add(bone)
        p.boneInHand = false
        p.throwCooldown = cfg.boneThrowCooldown
        p.throwAnim = 0.3f
        p.swingIndex = 0
        p.chainTimer = 0f
        events.add(BattleEvent(SimEvent.BONE_THROWN, bone.x, bone.y, 0f))
    }

    private fun updateBones(dt: Float) {
        val iterator = bones.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            b.life += dt
            b.spin += dt * if (b.state == BoneState.OUTBOUND) 14f else 26f

            if (b.state == BoneState.OUTBOUND) {
                b.x += b.vx * dt
                b.y += b.vy * dt
                b.distanceTravelled += hypot(b.vx * dt, b.vy * dt)
                b.outTime += dt
                b.angle = atan2(b.vy, b.vx)
                val outOfRange = b.distanceTravelled >= cfg.boneReturnDistance
                val outOfPatience = b.outTime >= cfg.boneMaxOutTime
                if (outOfRange || outOfPatience) b.state = BoneState.RETURNING
            } else if (b.state == BoneState.RETURNING) {
                // Homing back to the hand, accelerating like a pulled hammer.
                val handX = player.x + player.facing * 7f
                val handY = player.y - 3f
                val dx = handX - b.x
                val dy = handY - b.y
                val dist = hypot(dx, dy).coerceAtLeast(0.001f)
                val ax = (dx / dist) * cfg.boneReturnAcceleration
                val ay = (dy / dist) * cfg.boneReturnAcceleration
                b.vx += ax * dt
                b.vy += ay * dt
                val speed = hypot(b.vx, b.vy)
                if (speed > cfg.boneMaxReturnSpeed) {
                    val k = cfg.boneMaxReturnSpeed / speed
                    b.vx *= k
                    b.vy *= k
                }
                b.x += b.vx * dt
                b.y += b.vy * dt
                b.angle = atan2(b.vy, b.vx)
                if (dist < 11f || b.life > cfg.boneLifetime) {
                    b.state = if (dist < 11f) BoneState.CAUGHT else BoneState.LOST
                    if (b.state == BoneState.CAUGHT) {
                        events.add(BattleEvent(SimEvent.BONE_CAUGHT, handX, handY, 0f))
                    }
                    iterator.remove()
                    continue
                }
            }

            if (b.life > cfg.boneLifetime) {
                iterator.remove()
                continue
            }

            collideBoneWithEnemies(b)
        }
        // The hammer always comes home: an empty list means the hand is free again,
        // and the melee must not stay locked if the bone is lost off-board.
        if (bones.isEmpty()) returnBoneToHand()
    }

    private fun returnBoneToHand() {
        if (player.boneInHand) return
        player.boneInHand = true
        events.add(BattleEvent(SimEvent.BONE_BACK_IN_HAND, player.x, player.y, 0f))
    }

    /**
     * The thrown bone is the plainest damage in the game: one number, no punish,
     * no stun. The blue read belongs to the swing, not to the ability.
     */
    private fun collideBoneWithEnemies(bone: Bone) {
        for (e in enemies) {
            if (!e.alive || e.spawnGrace > 0f) continue
            if (!bone.canHit(e.id)) continue
            if (hypot(bone.x - e.x, bone.y - e.y) > e.radius + cfg.boneRadius) continue
            bone.registerHit(e.id)
            val applied = e.takeDamage(cfg.boneDamageWhite * player.damageMultiplier())
            onEnemyDamaged(e, applied, blue = false, stunned = false)
        }
    }

    // ---------------------------------------------------------------------
    // Gaster blaster (second form only)
    // ---------------------------------------------------------------------

    private fun summonBlaster() {
        val p = player
        if (p.blasterCooldown > 0f) return
        if (p.attention < cfg.blasterAttentionCost) return
        val active = blasters.count { it.phase != BlasterPhase.GONE }
        if (active >= cfg.blasterMaxActive) return

        val angle = p.aimAngle
        val b = Blaster(nextId++)
        b.x = p.x + player.facing * 16f
        b.y = p.y - 26f
        b.angle = angle
        b.phase = BlasterPhase.CHARGE
        b.timer = cfg.blasterChargeTime
        blasters.add(b)
        p.attention -= cfg.blasterAttentionCost
        p.blasterCooldown = cfg.blasterCooldown
        events.add(BattleEvent(SimEvent.BLASTER_SUMMONED, b.x, b.y, 0f))
    }

    private fun updateBlasters(dt: Float) {
        val iterator = blasters.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            b.timer -= dt
            when (b.phase) {
                BlasterPhase.CHARGE -> {
                    val charge = 1f - (b.timer / cfg.blasterChargeTime).coerceIn(0f, 1f)
                    b.jawOpen = charge * 0.45f
                    // Reported once, shortly before the beam: the presentation layer
                    // turns it into a rising cue, which is what makes the weapon
                    // readable instead of a random flash.
                    if (!b.chargedCue && charge >= cfg.blasterChargeCue) {
                        b.chargedCue = true
                        events.add(BattleEvent(SimEvent.BLASTER_CHARGED, b.x, b.y, 0f))
                    }
                    if (b.timer <= 0f) {
                        b.phase = BlasterPhase.FIRE
                        b.timer = cfg.blasterFireTime
                        b.hitThisShot.clear()
                        events.add(BattleEvent(SimEvent.BLASTER_FIRED, b.x, b.y, 0f))
                        hitStop = 0.06f
                    }
                }
                BlasterPhase.FIRE -> {
                    b.jawOpen = 1f
                    fireBeamDamage(b)
                    if (b.timer <= 0f) {
                        b.phase = BlasterPhase.FADE
                        b.timer = cfg.blasterFadeTime
                    }
                }
                BlasterPhase.FADE -> {
                    b.jawOpen = (b.timer / cfg.blasterFadeTime).coerceIn(0f, 1f)
                    if (b.timer <= 0f) {
                        b.phase = BlasterPhase.GONE
                        iterator.remove()
                        continue
                    }
                }
                BlasterPhase.GONE -> {
                    iterator.remove()
                    continue
                }
            }
        }
    }

    private fun fireBeamDamage(b: Blaster) {
        val dx = cos(b.angle)
        val dy = sin(b.angle)
        val halfWidth = cfg.blasterBeamWidth * 0.5f
        for (e in enemies) {
            if (!e.alive || e.spawnGrace > 0f) continue
            if (b.hitThisShot.contains(e.id)) continue
            // Distance from the enemy centre to the beam segment.
            val relX = e.x - b.x
            val relY = e.y - b.y
            val along = relX * dx + relY * dy
            if (along < -e.radius || along > cfg.blasterBeamLength) continue
            val perpendicular = abs(relX * dy - relY * dx)
            if (perpendicular > halfWidth + e.radius * 0.75f) continue
            b.hitThisShot.add(e.id)
            val applied = e.takeDamage(cfg.blasterDamage * player.damageMultiplier())
            onEnemyDamaged(e, applied, blue = true, stunned = false)
        }
        if (cfg.blasterClearsBullets) {
            val bulletIterator = bullets.iterator()
            while (bulletIterator.hasNext()) {
                val bullet = bulletIterator.next()
                val relX = bullet.x - b.x
                val relY = bullet.y - b.y
                val along = relX * dx + relY * dy
                if (along < 0f || along > cfg.blasterBeamLength) continue
                val perpendicular = abs(relX * dy - relY * dx)
                if (perpendicular > halfWidth + bullet.radius) continue
                events.add(BattleEvent(SimEvent.BULLET_DESTROYED, bullet.x, bullet.y, bullet.kind.ordinal.toFloat()))
                bulletIterator.remove()
                score += 15L
            }
        }
    }

    // ---------------------------------------------------------------------
    // Enemies and their attacks
    // ---------------------------------------------------------------------

    private fun updateEnemies(dt: Float) {
        walkingEnemies = true
        try {
            val iterator = enemies.iterator()
            while (iterator.hasNext()) {
                val e = iterator.next()
                e.hitFlash = (e.hitFlash - dt).coerceAtLeast(0f)
                // Credit the kill the moment the plant dies. The death animation keeps it
                // in the list for a few frames and the dying branch below skips the rest of
                // the update, so checking after the AI would never run and the kill, its
                // score and its combo step would be lost.
                if (!e.alive && !e.killCounted) {
                    e.killCounted = true
                    onKilled(e)
                }
                if (e.dying) {
                    e.deathTimer -= dt
                    e.spin += dt * 6f
                    if (e.deathTimer <= 0f) iterator.remove()
                    continue
                }
                if (e.spawnGrace > 0f) {
                    e.spawnGrace -= dt
                    continue
                }
                if (e.stunTimer > 0f) {
                    e.stunTimer -= dt
                    e.vx = approach(e.vx, 0f, 120f * dt)
                    e.vy = approach(e.vy, 0f, 120f * dt)
                    e.x += e.vx * dt
                    e.y += e.vy * dt
                    continue
                }
                EnemyAi.update(this, e, dt)
            }
        } finally {
            // Nothing may be left stranded here: a plant that never reached the board would
            // also never be counted by the wave-clear check.
            walkingEnemies = false
            releaseDeferredEnemies()
        }
    }

    private fun releaseDeferredEnemies() {
        if (deferredEnemies.isEmpty()) return
        for (e in deferredEnemies) commitEnemy(e)
        deferredEnemies.clear()
    }

    /** Called by [EnemyAi] when a plant finishes casting. */
    internal fun resetAttackTimer(e: Enemy, seconds: Float) {
        e.attackTimer = seconds
    }

    internal fun spawnBullet(
        kind: BulletKind,
        x: Float,
        y: Float,
        vx: Float,
        vy: Float,
        radius: Float,
        telegraph: Float,
        maxLife: Float,
        curve: Float = 0f,
        stationary: Boolean = false,
    ): Bullet {
        val b = Bullet(nextId++, kind)
        b.x = x; b.y = y; b.vx = vx; b.vy = vy
        b.radius = radius
        b.telegraph = telegraph
        b.maxLife = maxLife
        b.curve = curve
        b.stationary = stationary
        b.angle = atan2(vy, vx)
        bullets.add(b)
        events.add(BattleEvent(SimEvent.BULLET_SPAWNED, x, y, 0f))
        return b
    }

    /**
     * Puts a plant on the board, or queues it when the board is being walked - see
     * [deferredEnemies].
     */
    internal fun addEnemyToField(spec: WaveDirector.EnemySpec) {
        val e = buildEnemy(spec)
        if (walkingEnemies) {
            deferredEnemies.add(e)
            return
        }
        commitEnemy(e)
    }

    private fun buildEnemy(spec: WaveDirector.EnemySpec): Enemy {
        val e = Enemy(nextId++, spec.kind)
        e.maxHp = spec.hp
        e.hp = spec.hp
        e.radius = spec.radius
        // The plants hold the right-hand band: xFraction places them inside it,
        // yFraction picks the row of the air band they hover on. The bottom row is the
        // grass itself, so a plant is never buried in it.
        e.anchorX = viewWidth * (ViewLayout.ENEMY_BAND_LEFT +
            spec.xFraction.coerceIn(0f, 1f) * (ViewLayout.ENEMY_BAND_RIGHT - ViewLayout.ENEMY_BAND_LEFT))
        e.anchorY = (arena.top + clampFraction(spec.yFraction) * arena.height)
            .coerceAtMost(arena.bottom - e.radius * 0.5f)
        e.x = e.anchorX
        e.y = e.anchorY
        e.spawnGrace = cfg.enemySpawnGrace
        e.contactDamage = spec.contactDamage
        e.attackTimer = if (spec.kind.isBoss) 1.1f else cfg.randomOpeningDelay()
        e.bobPhase = rng.nextFloat() * 6.2832f
        e.phase = spec.phase
        return e
    }

    /** The plant is on the board: it joins the list the renderer reads and reports itself. */
    private fun commitEnemy(e: Enemy) {
        enemies.add(e)
        events.add(BattleEvent(SimEvent.ENEMY_SPAWNED, e.x, e.y, e.maxHp))
    }

    private fun updateBullets(dt: Float) {
        val iterator = bullets.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            b.life += dt
            if (b.telegraph > 0f) {
                b.telegraph -= dt
                if (b.telegraph <= 0f && b.stationary) {
                    b.vx = 0f; b.vy = 0f
                }
                continue
            }
            if (!b.stationary) {
                if (b.curve != 0f) {
                    val angle = atan2(b.vy, b.vx) + b.curve * dt
                    val speed = hypot(b.vx, b.vy)
                    b.vx = cos(angle) * speed
                    b.vy = sin(angle) * speed
                }
                b.x += b.vx * dt
                b.y += b.vy * dt
                b.angle = atan2(b.vy, b.vx)
                b.spin += dt * 9f
            }
            val outside = isOffScreen(b)
            if (b.life > b.maxLife || outside) {
                iterator.remove()
                continue
            }
            // Spikes and lunging bodies hurt on contact, seeds hurt on contact.
            if (player.alive && hypot(b.x - player.x, b.y - player.y) < b.radius + player.cfgRadius()) {
                damagePlayer()
                // A fatal hit empties the bullet list from inside damagePlayer, which
                // invalidates this iterator: touching it again throws
                // ConcurrentModificationException and kills the render thread.
                if (!player.alive) return
                if (!b.stationary) {
                    iterator.remove()
                    continue
                }
            }
        }
    }

    /**
     * A bullet only leaves the board for good once it is travelling away from it.
     * Vine sweeps and returning bones start life just outside the frame, and the
     * old unconditional cull deleted them on the very first step.
     */
    private fun isOffScreen(b: Bullet): Boolean {
        if (b.stationary) return false
        if (b.x < arena.left - 30f && b.vx < 0f) return true
        if (b.x > viewWidth + 30f && b.vx > 0f) return true
        if (b.y < -30f && b.vy < 0f) return true
        return b.y > viewHeight + 30f && b.vy > 0f
    }

    /** Body contact from a lunging plant (Snapper, exploding Bud). */
    private fun resolvePlayerDamage() {
        if (!player.alive) return
        for (e in enemies) {
            if (!e.alive || e.dying || e.spawnGrace > 0f) continue
            if (e.contactDamage <= 0) continue
            if (hypot(e.x - player.x, e.y - player.y) < e.radius * 0.8f + player.cfgRadius()) {
                damagePlayer()
                return
            }
        }
    }

    // ---------------------------------------------------------------------
    // Hearts: the drop, the fall, the pick-up
    // ---------------------------------------------------------------------

    /**
     * A heart is shed where the plant went down and comes to rest on the grass, at the height
     * Sans walks at. The plants hold rows far above him: a pickup left hanging at the height of
     * the death is something to look at, not something to walk into.
     */
    internal fun spawnHeart(x: Float, y: Float): Pickup {
        val heart = Pickup(nextId++)
        val rest = heartRestY()
        heart.x = x
        heart.y = y
        heart.anchorY = maxOf(y, rest)
        heart.landed = y >= heart.anchorY
        heart.maxLife = cfg.heartLifetime
        heart.bobPhase = randomFraction() * 6.2832f
        pickups.add(heart)
        events.add(BattleEvent(SimEvent.HEART_DROPPED, x, y, 0f))
        return heart
    }

    /** The line a heart rests on: the centre of a Sans standing on the grass, a little lower. */
    private fun heartRestY(): Float = arena.bottom - cfg.heartRestHeight

    /**
     * A plant that dies may hand a heart back. The board holds only a couple at a time: a
     * field littered with pickups would read as a reward for standing still.
     */
    private fun maybeDropHeart(e: Enemy) {
        if (pickups.size >= cfg.maxHeartsOnBoard) return
        if (randomFloat() >= cfg.heartChanceOf(e.kind)) return
        spawnHeart(e.x, e.y)
    }

    private fun updatePickups(dt: Float) {
        if (pickups.isEmpty()) return
        val iterator = pickups.iterator()
        while (iterator.hasNext()) {
            val heart = iterator.next()
            heart.life += dt
            if (heart.life >= heart.maxLife) {
                iterator.remove()
                continue
            }
            if (heart.landed) {
                // The bob belongs to the simulation and not to the draw: the pickup test below
                // and the sprite on screen have to agree about where the heart is.
                heart.y = heart.anchorY + sin(time * 2.6f + heart.bobPhase) * 2.4f
            } else {
                // Still coming down: pulled to its rest line, no bob until it settles, so the
                // heart lands instead of blinking through the grass.
                heart.vy += cfg.heartFallAcceleration * dt
                heart.y += heart.vy * dt
                if (heart.y >= heart.anchorY) {
                    heart.y = heart.anchorY
                    heart.vy = 0f
                    heart.landed = true
                    events.add(BattleEvent(SimEvent.HEART_LANDED, heart.x, heart.y, 0f))
                }
            }
            if (!player.alive) continue
            if (hypot(heart.x - player.x, heart.y - player.y) < heart.radius + player.cfgRadius()) {
                heal(heart)
                iterator.remove()
            }
        }
    }

    /**
     * Walking into a heart is a life kept. The bank has no ceiling - a heart at three hearts full
     * is worth exactly as much as a heart at one, because the one thing it buys is the hit that
     * comes later, and the last breath is whatever the bank is down to when it arrives.
     */
    private fun heal(heart: Pickup) {
        player.hearts++
        heartsPicked++
        // amount: how many hearts the bank holds now, which is what the pop and the HUD count.
        events.add(BattleEvent(SimEvent.HEART_PICKED, heart.x, heart.y, player.hearts.toFloat()))
    }

    // ---------------------------------------------------------------------
    // Damage bookkeeping: the hearts live here
    // ---------------------------------------------------------------------

    private fun onEnemyDamaged(e: Enemy, applied: Float, blue: Boolean, stunned: Boolean) {
        damageDealt += applied
        if (applied <= 0f) return
        val gain = if (blue) cfg.attentionPerBlueDamage else cfg.attentionPerWhiteDamage
        player.attention = (player.attention + applied * gain).coerceIn(0f, cfg.maxAttention)
        events.add(BattleEvent(SimEvent.ENEMY_HIT, e.x, e.y, applied))
        if (stunned) {
            e.stunTimer = cfg.blueStationaryStun
            events.add(BattleEvent(SimEvent.ENEMY_STUNNED, e.x, e.y, cfg.blueStationaryStun))
        }
        hitStop = cfg.hitStopDuration
    }

    private fun onKilled(e: Enemy) {
        kills++
        combo++
        comboTimer = cfg.comboWindow
        val multiplier = 1f + (combo - 1) * 0.12f + (wave - 1) * 0.25f
        score += (WaveDirector.scoreFor(e.kind) * multiplier).toLong()
        player.attention = (player.attention + cfg.attentionPerKill).coerceIn(0f, cfg.maxAttention)
        events.add(BattleEvent(SimEvent.ENEMY_KILLED, e.x, e.y, e.maxHp, e.kind.ordinal.toFloat()))
        hitStop = 0.07f
        maybeDropHeart(e)
        // extra: which king fell, so the victory toast can name him.
        if (e.isBoss) events.add(BattleEvent(SimEvent.RUN_WON, e.x, e.y, score.toFloat(), e.kind.ordinal.toFloat()))
    }

    /**
     * The heart of the game design: every hit costs a heart, and the last one does not kill,
     * it *empowers* - faster, harder, with the gauge topped up. The hit after that ends the
     * run. Picking a heart up moves the line again, so the boost can be handed back.
     */
    private fun damagePlayer() {
        val p = player
        if (p.isInvulnerable()) return
        // Whether the boost was already running: only the hit that *arrives* at the last heart
        // is the last breath, not every one of the hearts the bank holds.
        val onLastHeartBefore = p.lastBreath
        p.hitsTaken++
        p.hearts = (p.hearts - 1).coerceAtLeast(0)
        p.hurtAnim = 0.5f
        // Being hit always interrupts whatever Sans was doing.
        p.swingPhase = SwingPhase.NONE
        p.swingTimer = 0f
        p.swingProgress = 0f
        p.swingIndex = 0
        p.chainTimer = 0f
        p.swingCooldown = 0.3f
        // amount: the hearts left after this hit, which is what the HUD counts.
        events.add(BattleEvent(SimEvent.PLAYER_HIT, p.x, p.y, p.hearts.toFloat()))
        hitStop = 0.12f
        if (p.hearts <= 0) {
            p.alive = false
            p.mode = CombatMode.WHITE
            p.boneInHand = true
            state = RunState.LOST
            events.add(BattleEvent(SimEvent.PLAYER_DIED, p.x, p.y, 0f))
            bullets.clear()
            bones.clear()
            return
        }
        p.invulnTimer = cfg.hitInvulnerability
        if (!onLastHeartBefore && p.lastBreath) {
            if (cfg.lastBreathRefillAttention) p.attention = cfg.maxAttention
            events.add(BattleEvent(SimEvent.LAST_BREATH, p.x, p.y, 0f))
        }
    }

    /** Exposed for tests: force a hit ignoring the mercy invulnerability. */
    internal fun forcePlayerHitForTest() {
        player.invulnTimer = 0f
        damagePlayer()
    }

    // ---------------------------------------------------------------------
    // Waves
    // ---------------------------------------------------------------------

    private fun startNextWave() {
        wave++
        state = RunState.FIGHTING
        pendingSpawns.clear()
        for (spec in WaveDirector.planFor(wave)) {
            if (spec.delay <= 0f) addEnemyToField(spec) else pendingSpawns.add(spec)
        }
        events.add(BattleEvent(SimEvent.WAVE_STARTED, arena.centerX, arena.top, wave.toFloat()))
    }

    private fun clampFraction(v: Float) = v.coerceIn(0.08f, 0.92f)

    private fun checkWaveCleared() {
        if (state != RunState.FIGHTING) return
        if (enemies.isNotEmpty() || pendingSpawns.isNotEmpty()) return
        clearHostileFire()
        if (!endless && wave >= WaveDirector.FINAL_WAVE) {
            state = RunState.WON
            score += 1500L
            events.add(
                BattleEvent(
                    SimEvent.RUN_WON, arena.centerX, arena.centerY, score.toFloat(),
                    WaveDirector.bossFor(wave).ordinal.toFloat(),
                )
            )
        } else {
            state = RunState.BREAK
            breakTimer = cfg.waveBreakDuration
            score += 250L + wave * 120L
            events.add(BattleEvent(SimEvent.WAVE_CLEARED, arena.centerX, arena.centerY, wave.toFloat()))
        }
    }

    /**
     * A wave that is over must not keep shooting. A seed whose plant is gone is still a seed the
     * player has to dodge for nothing, and a spike garden telegraphed under his feet is worse:
     * it would land after the fight that produced it has been won. Each one is reported so the
     * presentation can pop it where it hung - the sound of the sweep is the WAVE_CLEAR cue of the
     * same frame, not one shot per seed.
     */
    private fun clearHostileFire() {
        val iterator = bullets.iterator()
        while (iterator.hasNext()) {
            val b = iterator.next()
            events.add(BattleEvent(SimEvent.BULLET_VANISHED, b.x, b.y, b.kind.ordinal.toFloat()))
            iterator.remove()
        }
    }

    /** Called by the victory screen when the player wants to keep going. */
    fun continueEndless() {
        endless = true
        state = RunState.BREAK
        breakTimer = cfg.waveBreakDuration
    }

    /** Advances delayed reinforcements; called from [updateEnemies] indirectly. */
    internal fun tickPendingSpawns(dt: Float) {
        if (pendingSpawns.isEmpty()) return
        val iterator = pendingSpawns.iterator()
        while (iterator.hasNext()) {
            val spec = iterator.next()
            if (spec.delay <= 0f) continue
            spec.delay -= dt
            if (spec.delay <= 0f) {
                addEnemyToField(spec.copy(delay = 0f))
                iterator.remove()
            }
        }
    }

    /**
     * A king crosses into his angry half at fifty percent.
     *
     * Every king takes his own [Enemy.phase]: it is what the shot set and the sprite read, so a
     * second king in an endless run has to go angry too or he would fight below his own strength.
     * The sting and the guaranteed heart are a different matter - they belong to the run, and one
     * of each is what makes the half-way point of the longest fight there is feel like an event.
     */
    internal fun enterBossPhaseTwo(boss: Enemy) {
        val first = !bossPhaseTwo
        bossPhaseTwo = true
        boss.phase = 1
        if (!first) return
        events.add(BattleEvent(SimEvent.BOSS_PHASE_TWO, boss.x, boss.y, 0f))
        // The one guaranteed heart of a run: the king is the longest fight there is, and the
        // phase that follows is the densest shot on the board. It falls out of him to the grass.
        spawnHeart(boss.x, boss.y + boss.radius + 10f)
    }

    internal fun emitTelegraph(e: Enemy) {
        events.add(BattleEvent(SimEvent.ATTACK_TELEGRAPH, e.x, e.y, 0f))
    }

    /** Auto-aim picks the closest living plant, favouring the ones in front. */
    private fun autoAimAngle(): Float {
        var best: Enemy? = null
        var bestScore = Float.MAX_VALUE
        for (e in enemies) {
            if (!e.alive || e.dying) continue
            val dx = e.x - player.x
            val dy = e.y - player.y
            val d = hypot(dx, dy)
            // The plants live to the right, so a target in front is worth closing on.
            val weighted = d - (if (dx > 0f) 26f else 0f) + abs(dy) * 0.15f
            if (weighted < bestScore) {
                bestScore = weighted
                best = e
            }
        }
        val target = best ?: return player.aimAngle
        return atan2(target.y - player.y, target.x - player.x)
    }

    internal fun randomFloat() = rng.nextFloat()
    internal fun randomFraction() = rng.nextFloat()
    internal fun randomRange(min: Float, max: Float) = min + rng.nextFloat() * (max - min)
    internal fun enemyCount(): Int = enemies.size
    internal fun viewHeightForAi(): Float = viewHeight
    internal fun viewWidthForAi(): Float = viewWidth

    /** Left and right edges of the band the plants hold, in world units. */
    internal fun bandLeft(): Float = viewWidth * ViewLayout.ENEMY_BAND_LEFT
    internal fun bandRight(): Float = viewWidth * ViewLayout.ENEMY_BAND_RIGHT
    internal fun arenaOf(): Arena = arena
    internal fun config(): GameConfig = cfg
    internal fun isBossAlive(): Boolean = enemies.any { it.isBoss && it.alive }
}

private fun Player.cfgRadius(): Float = cfg.playerRadius
private fun Player.damageSpeedFactor(): Float = if (mode == CombatMode.BLUE) 0.94f else 1f

/** How much of the normal walk speed is still available during each swing phase. */
private fun Player.swingSpeedFactor(): Float = when (swingPhase) {
    SwingPhase.NONE -> 1f
    SwingPhase.WINDUP -> cfg.swingMoveWindup
    SwingPhase.ACTIVE -> cfg.swingMoveActive
    SwingPhase.RECOVERY -> cfg.swingMoveRecovery
}

/** Signed smallest difference between two angles, in [-pi, pi]. */
internal fun angleDelta(a: Float, b: Float): Float {
    val full = 2f * Math.PI.toFloat()
    var d = (a - b + Math.PI.toFloat()) % full
    if (d < 0f) d += full
    return d - Math.PI.toFloat()
}

/** First attack of a fresh plant is staggered so a wave never syncs up. */
private fun GameConfig.randomOpeningDelay(): Float = 0.9f + Math.random().toFloat() * 1.3f

/** Keeps [sin] import used and available for AI helpers. */
internal fun sineWave(phase: Float): Float = sin(phase)
