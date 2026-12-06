package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Things that happened during a step and that the presentation layer reacts to. */
enum class SimEvent {
    BONE_THROWN, BONE_CAUGHT, BLASTER_SUMMONED, BLASTER_CHARGED, BLASTER_FIRED,
    ENEMY_HIT, ENEMY_KILLED, ENEMY_STUNNED, ENEMY_SPAWNED, ATTACK_TELEGRAPH,
    BULLET_SPAWNED, BULLET_DESTROYED,
    PLAYER_HIT, PLAYER_DIED, LAST_BREATH, MODE_ENTERED, MODE_EXITED,
    WAVE_STARTED, WAVE_CLEARED, BOSS_PHASE_TWO, RUN_WON,
}

/**
 * @param type   what happened
 * @param x,y    world position of the happening (0 when irrelevant)
 * @param amount damage / score / any numeric payload
 */
data class BattleEvent(val type: SimEvent, val x: Float, val y: Float, val amount: Float)

/** Player intent for one frame. The touch layer fills it, the sim consumes it. */
class BattleInput {
    /** Normalised-ish move axis, -1..1, y-down (negative is up). */
    var moveX: Float = 0f
    var moveY: Float = 0f

    /** Set true for exactly one step to request a bone throw. */
    var wantThrow: Boolean = false

    /** Set true for exactly one step to toggle the second (blue) form. */
    var wantModeToggle: Boolean = false

    /** Set true for exactly one step to summon a blaster skull. */
    var wantBlaster: Boolean = false

    /** When positive the aim is forced to this angle, otherwise auto-aim is used. */
    var aimOverride: Float? = null

    fun consume() {
        wantThrow = false
        wantModeToggle = false
        wantBlaster = false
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
    private val events = ArrayList<BattleEvent>(16)
    private val pendingSpawns = ArrayList<WaveDirector.EnemySpec>(8)

    val input = BattleInput()

    var arena: Arena = Arena.of(ViewLayout.REFERENCE_WIDTH, 640f)
        private set

    var viewWidth: Float = ViewLayout.REFERENCE_WIDTH; private set
    var viewHeight: Float = 640f; private set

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

    /** Incremented so pooled entity ids stay unique for hit tracking. */
    private var nextId: Int = 1
    private var bossPhaseTwo: Boolean = false

    /** True once the player chose to keep fighting after the boss. */
    var endless: Boolean = false
        private set

    /** Snapshot accessors for the renderer; never mutate through them. */
    fun bones(): List<Bone> = bones
    fun blasters(): List<Blaster> = blasters
    fun enemies(): List<Enemy> = enemies
    fun bullets(): List<Bullet> = bullets

    /** Drains the events produced since the last call. */
    fun drainEvents(): List<BattleEvent> {
        if (events.isEmpty()) return emptyList()
        val copy = ArrayList(events)
        events.clear()
        return copy
    }

    fun setViewport(width: Float, height: Float) {
        val first = viewHeight == 640f && wave == 0
        viewWidth = width
        viewHeight = height
        arena = Arena.of(width, height)
        if (first) {
            player.x = arena.centerX
            player.y = arena.centerY + arena.height * 0.2f
        } else {
            player.x = arena.clampX(player.x)
            player.y = arena.clampY(player.y)
        }
    }

    fun start() {
        player.x = arena.centerX
        player.y = arena.centerY + arena.height * 0.2f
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
                updateEffectsOnly(dt)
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
        checkWaveCleared()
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

    private fun updatePlayer(dt: Float) {
        val p = player
        if (!p.alive) return

        p.invulnTimer = (p.invulnTimer - dt).coerceAtLeast(0f)
        p.throwCooldown = (p.throwCooldown - dt).coerceAtLeast(0f)
        p.blasterCooldown = (p.blasterCooldown - dt).coerceAtLeast(0f)

        val mx = p.currentSpeed() * p.damageSpeedFactor() * clampAxis(input.moveX)
        val my = p.currentSpeed() * p.damageSpeedFactor() * clampAxis(input.moveY)
        // Velocity is set directly: dodging must feel 1:1 with the thumb.
        p.vx = mx
        p.vy = my
        p.moving = abs(mx) + abs(my) > 4f
        if (p.moving) p.facing = if (mx < -0.01f) -1f else if (mx > 0.01f) 1f else p.facing

        p.x = (p.x + mx * dt).let { it.coerceIn(arena.left + p.cfgRadius(), arena.right - p.cfgRadius()) }
        p.y = (p.y + my * dt).let { it.coerceIn(arena.top + p.cfgRadius(), arena.bottom - p.cfgRadius()) }

        p.aimAngle = input.aimOverride ?: autoAimAngle()

        handleMode(dt)

        if (input.wantThrow && p.throwCooldown <= 0f) throwBone()
        if (input.wantBlaster && p.mode == CombatMode.BLUE) summonBlaster()
    }

    private fun clampAxis(v: Float) = v.coerceIn(-1f, 1f)

    private fun handleMode(dt: Float) {
        val p = player
        if (input.wantModeToggle) {
            if (p.mode == CombatMode.WHITE && p.canEnterBlueMode) {
                p.mode = CombatMode.BLUE
                p.attention -= cfg.modeEnterCost
                p.modeFlash = 0.5f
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

    private fun exitBlueMode() {
        if (player.mode == CombatMode.BLUE) {
            player.mode = CombatMode.WHITE
            player.modeFlash = 0.35f
            events.add(BattleEvent(SimEvent.MODE_EXITED, player.x, player.y, player.attention))
        }
    }

    // ---------------------------------------------------------------------
    // Bone throw: out like a hammer, back into the hand
    // ---------------------------------------------------------------------

    private fun throwBone() {
        val p = player
        val blue = p.mode == CombatMode.BLUE
        val angle = p.aimAngle
        val bone = Bone(nextId++)
        bone.blue = blue
        bone.x = p.x + cos(angle) * 9f
        bone.y = p.y + sin(angle) * 9f + 2f
        bone.vx = cos(angle) * cfg.boneLaunchSpeed
        bone.vy = sin(angle) * cfg.boneLaunchSpeed
        bone.angle = angle
        bone.state = BoneState.OUTBOUND
        bones.add(bone)
        p.throwCooldown = cfg.boneThrowCooldown
        p.throwAnim = 0.3f
        events.add(BattleEvent(SimEvent.BONE_THROWN, bone.x, bone.y, if (blue) 1f else 0f))
    }

    private fun updateBones(dt: Float) {
        var removed = false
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
                        events.add(BattleEvent(SimEvent.BONE_CAUGHT, handX, handY, if (b.blue) 1f else 0f))
                    }
                    iterator.remove()
                    removed = true
                    continue
                }
            }

            if (b.life > cfg.boneLifetime) {
                iterator.remove()
                removed = true
                continue
            }

            collideBoneWithEnemies(b)
        }
        if (removed && bones.isEmpty()) { /* nothing to keep alive */ }
    }

    private fun collideBoneWithEnemies(bone: Bone) {
        for (e in enemies) {
            if (!e.alive || e.spawnGrace > 0f) continue
            if (!bone.canHit(e.id)) continue
            if (hypot(bone.x - e.x, bone.y - e.y) > e.radius + cfg.boneRadius) continue
            bone.registerHit(e.id)
            val base = if (bone.blue) cfg.boneDamageBlue else cfg.boneDamageWhite
            val stationaryBonus = bone.blue && e.isStationary()
            var damage = base * player.damageMultiplier()
            if (stationaryBonus) damage *= cfg.boneBlueStationaryMultiplier
            val applied = e.takeDamage(damage)
            onEnemyDamaged(e, applied, blue = bone.blue, stunned = stationaryBonus)
            // A blue bone stops dead in the target like a stun baton.
            if (bone.blue) bone.state = BoneState.RETURNING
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
                events.add(BattleEvent(SimEvent.BULLET_DESTROYED, bullet.x, bullet.y, 0f))
                bulletIterator.remove()
                score += 15L
            }
        }
    }

    // ---------------------------------------------------------------------
    // Enemies and their attacks
    // ---------------------------------------------------------------------

    private fun updateEnemies(dt: Float) {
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

    internal fun addEnemyToField(spec: WaveDirector.EnemySpec) {
        val e = Enemy(nextId++, spec.kind)
        e.maxHp = spec.hp
        e.hp = spec.hp
        e.radius = spec.radius
        e.anchorX = arena.left + spec.xFraction.coerceIn(0.06f, 0.94f) * arena.width
        e.anchorY = viewHeight * (ViewLayout.ENEMY_BAND_TOP +
            spec.yFraction.coerceIn(0f, 1f) * (ViewLayout.ENEMY_BAND_BOTTOM - ViewLayout.ENEMY_BAND_TOP))
        e.x = e.anchorX
        e.y = e.anchorY - 40f
        e.spawnGrace = cfg.enemySpawnGrace
        e.contactDamage = spec.contactDamage
        e.attackTimer = if (spec.kind == EnemyKind.FLOWER_KING) 1.1f else cfg.randomOpeningDelay()
        e.bobPhase = rng.nextFloat() * 6.2832f
        e.phase = spec.phase
        enemies.add(e)
        events.add(BattleEvent(SimEvent.ENEMY_SPAWNED, e.x, e.y, spec.hp))
    }

    /** Boss reinforcement (summoned buds) that shows up mid-fight. */
    internal fun spawnReinforcement(
        kind: EnemyKind,
        xFraction: Float,
        yFraction: Float,
        delay: Float,
    ) {
        val (baseHp, radius, contact) = WaveDirector.statsOf(kind)
        val scale = 1f + (wave - 1) * 0.34f
        val spec = WaveDirector.EnemySpec(
            kind = kind,
            xFraction = xFraction,
            yFraction = yFraction,
            hp = baseHp * scale,
            radius = radius,
            delay = delay,
            contactDamage = contact,
            phase = 0,
        )
        if (delay <= 0f) addEnemyToField(spec) else pendingSpawns.add(spec)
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
            val outside = b.x < arena.left - 30f || b.x > arena.right + 30f ||
                b.y < 0f || b.y > viewHeight + 30f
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
    // Damage bookkeeping: the 1-HP rule lives here
    // ---------------------------------------------------------------------

    private fun onEnemyDamaged(e: Enemy, applied: Float, blue: Boolean, stunned: Boolean) {
        damageDealt += applied
        if (applied <= 0f) return
        val gain = if (blue) cfg.attentionPerBlueDamage else cfg.attentionPerWhiteDamage
        player.attention = (player.attention + applied * gain).coerceIn(0f, cfg.maxAttention)
        if (player.mode == CombatMode.WHITE && player.lastBreath && player.attention >= cfg.modeEnterCost) {
            // Last breath keeps the blue form charged but does not auto-switch.
        }
        events.add(BattleEvent(SimEvent.ENEMY_HIT, e.x, e.y, applied))
        if (stunned) {
            e.stunTimer = cfg.boneBlueStun
            events.add(BattleEvent(SimEvent.ENEMY_STUNNED, e.x, e.y, cfg.boneBlueStun))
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
        events.add(BattleEvent(SimEvent.ENEMY_KILLED, e.x, e.y, e.maxHp))
        hitStop = 0.07f
        if (e.isBoss) events.add(BattleEvent(SimEvent.RUN_WON, e.x, e.y, score.toFloat()))
    }

    /**
     * The heart of the game design: the first hit never kills, it *empowers*.
     * The second one ends the run.
     */
    private fun damagePlayer() {
        val p = player
        if (p.isInvulnerable()) return
        p.hitsTaken++
        p.hurtAnim = 0.5f
        events.add(BattleEvent(SimEvent.PLAYER_HIT, p.x, p.y, p.hitsTaken.toFloat()))
        hitStop = 0.12f
        if (p.hitsTaken >= cfg.hitsUntilDeath) {
            p.alive = false
            p.mode = CombatMode.WHITE
            state = RunState.LOST
            events.add(BattleEvent(SimEvent.PLAYER_DIED, p.x, p.y, 0f))
            bullets.clear()
            return
        }
        p.lastBreath = true
        p.invulnTimer = cfg.firstHitInvulnerability
        if (cfg.firstHitRefillAttention) p.attention = cfg.maxAttention
        events.add(BattleEvent(SimEvent.LAST_BREATH, p.x, p.y, 0f))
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
        if (!endless && wave >= WaveDirector.FINAL_WAVE) {
            state = RunState.WON
            score += 1500L
            events.add(BattleEvent(SimEvent.RUN_WON, arena.centerX, arena.centerY, score.toFloat()))
        } else {
            state = RunState.BREAK
            breakTimer = cfg.waveBreakDuration
            score += 250L + wave * 120L
            events.add(BattleEvent(SimEvent.WAVE_CLEARED, arena.centerX, arena.centerY, wave.toFloat()))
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

    /** Boss crosses into its angry half-health form. */
    internal fun enterBossPhaseTwo(boss: Enemy) {
        if (bossPhaseTwo) return
        bossPhaseTwo = true
        boss.phase = 1
        events.add(BattleEvent(SimEvent.BOSS_PHASE_TWO, boss.x, boss.y, 0f))
    }

    internal fun emitTelegraph(e: Enemy) {
        events.add(BattleEvent(SimEvent.ATTACK_TELEGRAPH, e.x, e.y, 0f))
    }

    /** Auto-aim picks the closest living plant so throws feel decisive. */
    private fun autoAimAngle(): Float {
        var best: Enemy? = null
        var bestScore = Float.MAX_VALUE
        for (e in enemies) {
            if (!e.alive || e.dying) continue
            val d = hypot(e.x - player.x, e.y - player.y)
            // Prefer targets above the player: the arena reads cleaner that way.
            val weighted = d - (player.y - e.y) * 0.35f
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
    internal fun bandTop(): Float = viewHeight * ViewLayout.ENEMY_BAND_TOP
    internal fun bandBottom(): Float = viewHeight * ViewLayout.ENEMY_BAND_BOTTOM
    internal fun arenaOf(): Arena = arena
    internal fun config(): GameConfig = cfg
    internal fun isBossAlive(): Boolean = enemies.any { it.isBoss && it.alive }
}

private fun Player.cfgRadius(): Float = cfg.playerRadius
private fun Player.damageSpeedFactor(): Float = if (mode == CombatMode.BLUE) 0.94f else 1f

/** First attack of a fresh plant is staggered so a wave never syncs up. */
private fun GameConfig.randomOpeningDelay(): Float = 0.9f + Math.random().toFloat() * 1.3f

/** Keeps [sin] import used and available for AI helpers. */
internal fun sineWave(phase: Float): Float = sin(phase)
