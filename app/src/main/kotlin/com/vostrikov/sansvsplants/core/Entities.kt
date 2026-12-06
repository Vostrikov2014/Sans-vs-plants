package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.hypot

/** Which of Sans' two fighting styles is active. Blue is the second form. */
enum class CombatMode { WHITE, BLUE }

/** Plant roster. Every kind has its own movement and attack behaviour. */
enum class EnemyKind {
    /** Basic hovering sprout that spits seed volleys. */
    SPROUT,

    /** Fast lunging plant: it telegraphs, then charges across the board. */
    SNAPPER,

    /** Armoured potted plant that denial-spikes the board. */
    THISTER,

    /** Small summoned bud that drifts at Sans and pops. */
    BUD,

    /** The flower boss: several attack patterns and an angry second phase. */
    FLOWER_KING,
}

/** Visual shape used when the bullet is drawn. */
enum class BulletKind { SEED, PETAL, SPIKE, VINE }

enum class BoneState { OUTBOUND, RETURNING, CAUGHT, LOST }

enum class BlasterPhase { CHARGE, FIRE, FADE, GONE }

/**
 * Sans himself. Note [hitsTaken]: the run ends on the *second* hit — the first
 * one only hurts and triggers the last-breath power spike.
 */
class Player(val cfg: GameConfig) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f

    var hitsTaken: Int = 0
    var alive: Boolean = true

    /** True after the first hit: faster, harder, blue eye always available. */
    var lastBreath: Boolean = false

    /** Counts down the mercy invulnerability right after being hit. */
    var invulnTimer: Float = 0f

    var mode: CombatMode = CombatMode.WHITE
    var attention: Float = 0f

    var throwCooldown: Float = 0f
    var blasterCooldown: Float = 0f

    /** Angle the next bone / blaster will follow, radians, y-down screen space. */
    var aimAngle: Float = -1.5707964f

    var facing: Float = 1f
    var animTime: Float = 0f
    var moving: Boolean = false

    /** Short timers used purely to drive animation/reactive visuals. */
    var throwAnim: Float = 0f
    var hurtAnim: Float = 0f
    var modeFlash: Float = 0f

    val canEnterBlueMode: Boolean
        get() = alive && mode == CombatMode.WHITE && attention >= cfg.modeEnterCost

    fun damageMultiplier(): Float = if (lastBreath) cfg.firstHitDamageBonus else 1f

    fun currentSpeed(): Float =
        if (lastBreath) cfg.playerSpeed * cfg.firstHitSpeedBonus else cfg.playerSpeed

    fun isInvulnerable(): Boolean = invulnTimer > 0f || !alive
}

/** A thrown bone. It pierces, hits on the way out *and* on the way back. */
class Bone(val id: Int) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var state: BoneState = BoneState.OUTBOUND
    var blue: Boolean = false
    var life: Float = 0f
    var distanceTravelled: Float = 0f
    var outTime: Float = 0f
    var spin: Float = 0f
    var angle: Float = 0f

    /** Enemies already hit while the bone was leaving the hand. */
    val hitOnWayOut = HashSet<Int>(4)

    /** Enemies already hit while the bone was coming back. */
    val hitOnWayBack = HashSet<Int>(4)

    fun canHit(enemyId: Int): Boolean =
        if (state == BoneState.OUTBOUND) !hitOnWayOut.contains(enemyId) else !hitOnWayBack.contains(enemyId)

    fun registerHit(enemyId: Int) {
        if (state == BoneState.OUTBOUND) hitOnWayOut.add(enemyId) else hitOnWayBack.add(enemyId)
    }
}

/** The floating skull of the second form: charges, then sweeps a blue beam. */
class Blaster(val id: Int) {
    var x: Float = 0f
    var y: Float = 0f
    var angle: Float = 0f
    var phase: BlasterPhase = BlasterPhase.CHARGE
    var timer: Float = 0f
    var jawOpen: Float = 0f

    /** True once the "about to fire" cue has been reported, so it plays only once. */
    var chargedCue: Boolean = false
    val hitThisShot = HashSet<Int>(4)

    fun beamEndX(): Float = x + kotlin.math.cos(angle) * 900f
    fun beamEndY(): Float = y + kotlin.math.sin(angle) * 900f
}

/** A plant. Field names describe behaviour, not just appearance. */
class Enemy(val id: Int, val kind: EnemyKind) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var hp: Float = 1f
    var maxHp: Float = 1f
    var radius: Float = 10f
    var alive: Boolean = true
    var dying: Boolean = false
    var deathTimer: Float = 0f

    /** True once the death has been turned into score, so it is credited exactly once. */
    var killCounted: Boolean = false

    /** Hovers between these two y values; used for the sine bobbing. */
    var anchorX: Float = 0f
    var anchorY: Float = 0f
    var bobPhase: Float = 0f

    var stunTimer: Float = 0f
    var hitFlash: Float = 0f
    var attackTimer: Float = 1f
    var attackIndex: Int = 0

    /** > 0 while a lunging attack is being telegraphed. */
    var telegraph: Float = 0f
    var lungeDirX: Float = 0f
    var lungeDirY: Float = 0f

    /** Multi-step cast state machine used by the boss patterns. */
    var castStep: Int = 0
    var castTimer: Float = 0f
    var castPattern: Int = 0

    var spin: Float = 0f
    var phase: Int = 0
    var spawnGrace: Float = 0f

    /** Body contact damage; 0 for everything that only shoots. */
    var contactDamage: Int = 0

    /** Set for the boss so the renderer can frame it specially. */
    val isBoss: Boolean get() = kind == EnemyKind.FLOWER_KING

    /**
     * The blue-bone rule: a plant that is holding still is wide open. Only
     * genuinely motionless, non-attacking targets count as stationary.
     */
    fun isStationary(speedThreshold: Float = 9f): Boolean =
        hypot(vx, vy) < speedThreshold && telegraph <= 0f && !dying

    fun takeDamage(amount: Float): Float {
        // A plant that is already gone cannot be hit again: it would reset the death
        // animation on every frame of overlap and its corpse would never leave the
        // board, so a wave could never be declared cleared.
        if (!alive || dying) return 0f
        val applied = amount.coerceAtMost(hp)
        hp -= applied
        hitFlash = 0.16f
        if (hp <= 0f) {
            alive = false
            dying = true
            deathTimer = 0.42f
        }
        return applied
    }

    fun hpFraction(): Float = if (maxHp <= 0f) 0f else (hp / maxHp).coerceIn(0f, 1f)

    fun absoluteHpChange(previous: Float): Float = abs(hp - previous)
}

/** A hostile projectile or a board hazard. */
class Bullet(val id: Int, val kind: BulletKind) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var radius: Float = 4f
    var life: Float = 0f
    var maxLife: Float = 6f
    var spin: Float = 0f
    var angle: Float = 0f

    /** Curvature per second applied to the velocity (spinning petals). */
    var curve: Float = 0f

    /** While positive the bullet is only a warning marker, not yet lethal. */
    var telegraph: Float = 0f

    /** Spikes stay in place and hurt on contact for a while. */
    var stationary: Boolean = false

    fun isLive(): Boolean = telegraph <= 0f
}
