package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.hypot

/** Which of Sans' two fighting styles is active. Blue is the second form. */
enum class CombatMode { WHITE, BLUE }

/**
 * Plant roster. Every kind has its own movement and attack behaviour.
 *
 * Three of the kinds are kings. They share what a boss *is* - a health bar of its own, a duel
 * framing, an angry second half at fifty percent - and none of what a boss *looks like*: each
 * one is a different plant with a different shot set, so the third wave, the seventh and the
 * eleventh are three different fights. [isBoss] belongs to the kind instead of being a name
 * check at the call sites, which is what lets the sim treat the three of them alike.
 */
enum class EnemyKind(val isBoss: Boolean = false) {
    /** Basic hovering sprout that spits seed volleys. */
    SPROUT,

    /** Fast lunging plant: it telegraphs, then charges across the board. */
    SNAPPER,

    /** Armoured potted plant that denial-spikes the board. */
    THISTER,

    /** Small homing mine of the endless waves that drifts at Sans and pops. */
    BUD,

    /** The flower king: petal rings, seed volleys, swept rows of petals and a rain. No thorns. */
    FLOWER_KING(true),

    /** The king of maws: the second one, and the only boss whose own body is a weapon. */
    MAW_KING(true),

    /** The king of thorns: the third one, slow, armoured, best at walls, and the owner of the brambles. */
    THORN_KING(true),
}

/** Visual shape used when the bullet is drawn. */
enum class BulletKind { SEED, PETAL, SPIKE, VINE }

enum class BoneState { OUTBOUND, RETURNING, CAUGHT, LOST }

/** Where the current bone swing is in its three-phase timeline. */
enum class SwingPhase { NONE, WINDUP, ACTIVE, RECOVERY }

enum class BlasterPhase { CHARGE, FIRE, FADE, GONE }

/**
 * Sans himself. Note [hearts]: the run ends when the last one goes out, and the hearts a dead
 * plant dropped are kept rather than spent on the spot - which is the only way to undo a mistake,
 * and the reason a long run outlives the three hearts it started with.
 */
class Player(val cfg: GameConfig) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f

    /**
     * Hearts in the bank: what the run has to spend. It starts at [GameConfig.startingHearts]
     * and every heart walked into is added to it - nothing is ever turned away, so the bank of a
     * finished run is exactly the hearts it collected. Zero means the run is over.
     */
    var hearts: Int = cfg.startingHearts

    /** How many hits this run has cost in total; a readout, not the life counter. */
    var hitsTaken: Int = 0
    var alive: Boolean = true

    /**
     * Standing on the final heart: faster and harder, and the next hit is fatal. Derived from
     * [hearts] instead of being stored, because a picked-up heart ends the state as surely as
     * a hit starts it.
     */
    val lastBreath: Boolean get() = alive && hearts <= 1

    /** Counts down the mercy invulnerability right after being hit. */
    var invulnTimer: Float = 0f

    var mode: CombatMode = CombatMode.WHITE

    /** Fuel of the blue form; a run starts charged, see [GameConfig.initialAttention]. */
    var attention: Float = cfg.initialAttention

    /** Blocks an instant re-entry right after the blue form was dropped. */
    var modeCooldown: Float = 0f

    var throwCooldown: Float = 0f
    var blasterCooldown: Float = 0f

    // --- bone melee ---------------------------------------------------------
    /** Phase of the swing being performed right now. */
    var swingPhase: SwingPhase = SwingPhase.NONE

    /** Counts down the rest of the current phase. */
    var swingTimer: Float = 0f

    /** Position in the three-hit chain: 0 jab, 1 second hit, 2 finisher. */
    var swingIndex: Int = 0

    /** Time until the next swing may start. */
    var swingCooldown: Float = 0f

    /** How long the chain stays alive after a hit of it. */
    var chainTimer: Float = 0f

    /** Direction the current swing travels, radians, y-down screen space. */
    var swingAngle: Float = 0f

    /** 0..1 through the current swing; the renderer sweeps the bone with it. */
    var swingProgress: Float = 0f

    /** False while the thrown bone is away, which also disables the melee. */
    var boneInHand: Boolean = true

    /** Angle the next bone / blaster will follow, radians, y-down screen space. */
    var aimAngle: Float = 0f

    var facing: Float = 1f
    var animTime: Float = 0f
    var moving: Boolean = false

    /**
     * Continuous position in the walk cycle, in cycles. It advances in proportion
     * to the speed actually used, so footsteps match the thumb instead of running
     * at a fixed tempo while Sans slides.
     */
    var walkPhase: Float = 0f

    /** 0..1 of the current speed that is being requested; drives the lean. */
    var stride: Float = 0f

    // --- feet on the grass ---------------------------------------------------
    /** True while the feet are on the grass: the only state a jump may start from. */
    var grounded: Boolean = true

    /** A jump press is kept for this long so a landing that is a frame late still jumps. */
    var jumpBuffer: Float = 0f

    /** Grace period after walking off the ground in which a jump is still allowed. */
    var coyote: Float = 0f

    /** How long the current jump has been rising; bounds the early-release cut. */
    var jumpRise: Float = 0f

    /** The rise may only be cut while still going up and only once per jump. */
    var jumpCutAvailable: Boolean = false

    /** Remaining time of the dodge burst; > 0 means Sans is mid-dodge. */
    var dashTimer: Float = 0f

    /** Time until the dodge can be used again. */
    var dashCooldown: Float = 0f

    /** The dodge keeps him untouchable a little past the burst itself. */
    var dashIFrame: Float = 0f

    /** Direction of the current dodge: -1, +1, or the facing when none was held. */
    var dashDir: Float = 1f

    /** Short timers used purely to drive animation/reactive visuals. */
    var throwAnim: Float = 0f
    var hurtAnim: Float = 0f
    var modeFlash: Float = 0f

    /**
     * The gate for the second form: fuel and a clear cooldown, nothing else. Being hit
     * is not a requirement, and neither is a wave, a combo or a boss phase - the gauge
     * is the only price, and it refills by itself while Sans stays white.
     */
    val canEnterBlueMode: Boolean
        get() = alive && mode == CombatMode.WHITE && modeCooldown <= 0f && attention >= cfg.modeEnterCost

    /** The melee is only available with the bone in hand and nothing in flight. */
    fun canSwing(): Boolean =
        alive && boneInHand && swingPhase == SwingPhase.NONE && swingCooldown <= 0f

    /** The throw is the ability of the first form: white mode, empty cooldown. */
    fun canThrow(): Boolean =
        alive && boneInHand && mode == CombatMode.WHITE && throwCooldown <= 0f && swingPhase == SwingPhase.NONE

    /**
     * A jump needs the feet on the grass (or the coyote grace) and no dodge: the dodge is
     * flat, so letting it be interrupted would remove its whole point.
     */
    fun canJump(): Boolean = alive && (grounded || coyote > 0f) && dashTimer <= 0f

    /** The dodge is purely cooldown-gated, so it works in mid-air too. */
    fun canDodge(): Boolean = alive && dashCooldown <= 0f && dashTimer <= 0f

    fun damageMultiplier(): Float = if (lastBreath) cfg.lastBreathDamageBonus else 1f

    fun currentSpeed(): Float =
        if (lastBreath) cfg.playerSpeed * cfg.lastBreathSpeedBonus else cfg.playerSpeed

    fun isDashing(): Boolean = dashTimer > 0f

    fun isInvulnerable(): Boolean = invulnTimer > 0f || dashIFrame > 0f || !alive
}

/**
 * A bone in flight: the ability of the white form. It pierces, hits on the way out
 * *and* on the way back, and it is always plain white — the blue form never throws.
 */
class Bone(val id: Int) {
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var state: BoneState = BoneState.OUTBOUND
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

    /** The point the plant bobs around: inside the band it holds on the right. */
    var anchorX: Float = 0f
    var anchorY: Float = 0f
    var bobPhase: Float = 0f

    var stunTimer: Float = 0f
    var hitFlash: Float = 0f
    var attackTimer: Float = 1f
    var attackIndex: Int = 0

    /** > 0 while a lunging attack is being telegraphed. */
    var telegraph: Float = 0f

    /** Seconds left of the active dash; 0 once the plant is on its way back. */
    var lungeTimer: Float = 0f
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

    /** Set for every king so the renderer can frame them specially. */
    val isBoss: Boolean get() = kind.isBoss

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

/**
 * A heart a plant dropped. It is not a projectile: it cannot hurt. It falls out of the plant
 * that shed it down to the grass, waits there to be walked into - for a limited time.
 */
class Pickup(val id: Int) {
    /** The point the heart rests on and bobs around; [y] is that point plus its bob. */
    var x: Float = 0f
    var anchorY: Float = 0f
    var y: Float = 0f
    var radius: Float = 6f

    /** Seconds it has been on the board, and the moment it fades away. */
    var life: Float = 0f
    var maxLife: Float = 9f
    var bobPhase: Float = 0f

    /** Speed of the fall; only the hearts that have not reached the grass yet carry it. */
    var vy: Float = 0f

    /** False while the heart is still coming down, true from the moment it rests. */
    var landed: Boolean = false

    /** True for the last seconds, when the heart is about to be gone. */
    fun isFading(): Boolean = life > maxLife - 2.4f
}
