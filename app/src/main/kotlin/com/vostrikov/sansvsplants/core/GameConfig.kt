package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Everything that can be tuned about the fight lives here: no magic numbers are
 * duplicated inside the simulation, and a test can build its own variant.
 *
 * Units: the world is expressed in reference pixels of a 240-unit-tall landscape
 * viewport (see [ViewLayout]), time is in seconds.
 */
data class GameConfig(
    // --- Player: a bank of hearts, and the last one is the last breath -------
    val playerSpeed: Float = 132f,
    val playerRadius: Float = 5.5f,

    /**
     * Hearts Sans walks into the first wave with. It is a starting amount, not a ceiling: every
     * heart picked up off the grass joins the bank and stays there for the rest of the run, so
     * how many hits he survives is how many hearts he collected - see [heartChanceOf] for where
     * they come from and `BattleSim.heartsPicked` for what was banked in this run. The number is
     * also how many pips the HUD draws: above it the bank is a number rather than a row.
     */
    val startingHearts: Int = 3,

    /** Grace after every hit: enough to step out of a crowd, not to ignore the fight. */
    val hitInvulnerability: Float = 2.1f,

    /** What standing on the final heart gives: speed and damage, so falling behind hurts. */
    val lastBreathSpeedBonus: Float = 1.18f,
    val lastBreathDamageBonus: Float = 1.35f,

    // --- Feet on the grass: walking, jumping, dodging -------------------------
    /**
     * Sans does not hover any more: he stands on the grass and only leaves it when the
     * player asks for a jump, so [gravity] is what brings him back down.
     */
    val gravity: Float = 1050f,

    /** The upward impulse of a jump; the apex is jumpSpeed^2 / (2 * gravity). */
    val jumpSpeed: Float = 400f,

    /** Releasing the button early shortens the rise, but never below this much of it. */
    val jumpMinHold: Float = 0.09f,
    val jumpCutFactor: Float = 0.45f,

    /** A press that lands this close before the feet touch down still jumps. */
    val jumpBufferWindow: Float = 0.12f,

    /** Stepping off a height does not cancel the jump for this long. */
    val coyoteTime: Float = 0.1f,

    /**
     * How far above the grass line Sans' body centre sits while he stands. Sixteen is the
     * exact half-height of the 26-unit body drawn at its 1.25 scale, so the slippers land on
     * the drawn grass edge instead of floating above it or sinking through it.
     */
    val playerStandHeight: Float = 16f,

    /**
     * The dodge: a short, flat burst sideways that passes through a projectile. It is
     * the answer to anything a single jump cannot clear, and it is on a cooldown.
     */
    val dashSpeed: Float = 470f,
    val dashDuration: Float = 0.15f,
    val dashCooldown: Float = 1.1f,

    /** How long the dodge makes him untouchable: a little past the burst itself. */
    val dashInvulnerability: Float = 0.2f,

    /** Standing on the last heart tops the gauge up as a bonus; it is not the way in. */
    val lastBreathRefillAttention: Boolean = true,

    // --- Attention points: the fuel of the second (blue) form ---------------
    val maxAttention: Float = 100f,

    /**
     * A run starts with a charged gauge. Being hit is not the way into the second
     * form: the player may switch the moment they want it.
     */
    val initialAttention: Float = 100f,

    /** What entering the blue form takes off the gauge: a toll, never a lock. */
    val modeEnterCost: Float = 20f,
    val modeDrainPerSecond: Float = 9f,

    /**
     * Attention comes back on its own while the white form is up, so the gauge refills
     * through fighting and waiting, not only through damage taken.
     */
    val attentionRegenPerSecond: Float = 8f,

    /** Neither transition may be repeated instantly: it stops a mode flicker. */
    val modeSwitchCooldown: Float = 0.4f,

    val attentionPerWhiteDamage: Float = 0.62f,
    val attentionPerBlueDamage: Float = 0.34f,
    val attentionPerKill: Float = 7f,

    // --- Bone melee: how Sans actually fights --------------------------------
    val swingDamageWhite: Float = 11f,
    val swingDamageBlue: Float = 8f,
    /** Distance from Sans' centre to the far edge of the arc. */
    val swingRange: Float = 46f,
    /** Total angle of the arc, radians; the target must sit inside it. */
    val swingArc: Float = 2.27f,
    val swingWindup: Float = 0.07f,
    val swingActive: Float = 0.10f,
    val swingRecovery: Float = 0.15f,
    /** Idle time between two swings when the button is held down. */
    val swingCooldown: Float = 0.26f,
    /** The third swing of a chain: heavier, wider, and it ends the chain. */
    val swingFinisherMultiplier: Float = 1.7f,
    val swingFinisherArc: Float = 3.14f,
    /** How long a landed hit keeps the chain alive for the next swing. */
    val swingChainWindow: Float = 0.62f,
    /** Sans steps forward when he swings: it extends the reach and sells the weight. */
    val swingLunge: Float = 14f,
    /** A hit plant is shoved away by this much, which spaces out a crowd. */
    val swingKnockback: Float = 42f,
    /** Movement is dialled down while a swing runs, so attacking is a commitment. */
    val swingMoveWindup: Float = 0.45f,
    val swingMoveActive: Float = 0.7f,
    val swingMoveRecovery: Float = 0.4f,
    /** The blue read: a plant caught holding still takes this much more and is stunned. */
    val blueStationaryMultiplier: Float = 2.6f,
    val blueStationaryStun: Float = 0.45f,

    // --- Bone throw: the ability of the first (white) mode -------------------
    /** The bone leaves the hand, so the melee is locked out until it comes back. */
    val boneThrowCooldown: Float = 1.8f,
    val boneLaunchSpeed: Float = 250f,
    val boneReturnDistance: Float = 118f,
    val boneMaxOutTime: Float = 0.52f,
    val boneReturnAcceleration: Float = 900f,
    val boneMaxReturnSpeed: Float = 430f,
    val boneLifetime: Float = 2.4f,
    val boneDamageWhite: Float = 14f,
    val boneRadius: Float = 5f,

    // --- Gaster blaster (second form): floating skull that fires a blue beam --
    val blasterCooldown: Float = 1.05f,
    val blasterAttentionCost: Float = 18f,
    val blasterChargeTime: Float = 0.5f,

    /** Fraction of the charge after which the "about to fire" cue is reported. */
    val blasterChargeCue: Float = 0.72f,
    val blasterFireTime: Float = 0.38f,
    val blasterFadeTime: Float = 0.28f,
    val blasterDamage: Float = 26f,
    val blasterBeamWidth: Float = 9f,
    val blasterBeamLength: Float = 520f,
    val blasterMaxActive: Int = 2,
    val blasterClearsBullets: Boolean = true,

    // --- Hearts: what a dead plant can leave behind -------------------------
    /**
     * The chance a plant of each kind leaves a heart. Cannon fodder almost never does, the
     * armoured ones often: the drop pays for the plant that was hardest to clear. A test may
     * copy the map to make the rule deterministic.
     */
    val heartChances: Map<EnemyKind, Float> = mapOf(
        EnemyKind.SPROUT to 0.14f,
        EnemyKind.SNAPPER to 0.24f,
        EnemyKind.THISTER to 0.5f,
        EnemyKind.BUD to 0.1f,
        EnemyKind.FLOWER_KING to 0f,
        EnemyKind.MAW_KING to 0f,
        EnemyKind.THORN_KING to 0f,
    ),

    /** How long a heart stays on the board before it fades: long enough to walk back for it. */
    val heartLifetime: Float = 9f,

    /**
     * How far above the grass a dropped heart comes to rest. Ten units is the height of the soul
     * on Sans' body, so the heart lands at the level he walks at and is taken by walking into it
     * rather than by jumping for it - the plant's row is not the player's row.
     */
    val heartRestHeight: Float = 10f,

    /**
     * The pull that takes it down. Softer than [gravity]: a heart drifts down out of the plant
     * that shed it, it does not slam into the soil.
     */
    val heartFallAcceleration: Float = 340f,

    /** A dying wave must not litter the board, so only this many hearts may lie there. */
    val maxHeartsOnBoard: Int = 2,

    // --- Feel -----------------------------------------------------------------
    val hitStopDuration: Float = 0.045f,
    val bulletHitGrace: Float = 0.12f,
    val waveBreakDuration: Float = 1.9f,
    val comboWindow: Float = 3.4f,
    val enemySpawnGrace: Float = 0.55f,
    val telegraphTime: Float = 0.36f,

    /** World units per full walk cycle; the leg animation is locked to real speed. */
    val walkStrideLength: Float = 34f,
) {
    companion object {
        val Default = GameConfig()
    }

    /**
     * The drop chance of one kind. The kings are exempt - killing one ends the run, so a heart
     * there would never be picked up; their heart comes with the angry second phase instead.
     */
    fun heartChanceOf(kind: EnemyKind): Float = heartChances[kind] ?: 0f
}

/**
 * Geometry of the landscape play field; shared by the simulation and renderer.
 *
 * The field is a side-view world: the grass line sits at [GROUND], the plants hold the
 * right-hand band, and the strip on the far right belongs to the thumb buttons. Because
 * Sans stands on the ground instead of hovering, the arena box is no longer the space he
 * can fly through but the vertical reach of a jump above the grass — everything a plant
 * row does has to be answered by jumping or dodging rather than by floating out of it.
 */
object ViewLayout {
    /** Fixed logical height; the width follows the real device aspect ratio. */
    const val REFERENCE_HEIGHT = 240f

    /** Neutral 2:1 viewport used by the tests and before the first resize. */
    const val DEFAULT_WIDTH = REFERENCE_HEIGHT * 2f

    /** Left and right edges of the band the plants stand in. */
    const val ENEMY_BAND_LEFT = 0.44f
    const val ENEMY_BAND_RIGHT = 0.72f

    /** The grass surface feet rest on, as a fraction of the view height. */
    const val GROUND = 0.90f

    /** The jump-reachable air band: [left, top, right, bottom] fractions. */
    const val ARENA_LEFT = 0.02f
    const val ARENA_TOP = 0.42f
    const val ARENA_RIGHT = 0.728f
    const val ARENA_BOTTOM = GROUND

    /**
     * Left edge of the control column: everything right of the board.
     *
     * The column and the board are two halves of one decision, so the two numbers are kept
     * together on purpose: the board may reach [ARENA_RIGHT], and the *hit* zone of a plate -
     * the plate plus the finger margin [com.vostrikov.sansvsplants.ui.TouchControls] adds to it
     * - must stay clear of that edge, or a swipe near the right side of the meadow would press a
     * button instead of placing the stick. The gap is about six logical units on every screen the
     * game is played on, and `ControlLayoutTest` is what holds it there.
     */
    const val CONTROLS_LEFT = 0.750f

    /** Sans starts on the left third so the first swing has to be walked into. */
    const val PLAYER_START_X = 0.14f
}

/** Rectangle of the battle board in world units for a given view height. */
data class Arena(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    /** The grass surface: the bottom edge of the field is what feet rest on. */
    val groundY: Float get() = bottom

    /** Body centre of a Sans standing on the grass. */
    fun standY(standHeight: Float): Float = bottom - standHeight

    /** The highest a body centre may go: a plant row above this cannot be reached. */
    fun ceilingY(radius: Float): Float = top + radius

    fun clampX(v: Float) = v.coerceIn(left, right)
    fun clampY(v: Float) = v.coerceIn(top, bottom)

    companion object {
        fun of(viewWidth: Float, viewHeight: Float): Arena = Arena(
            left = viewWidth * ViewLayout.ARENA_LEFT,
            top = viewHeight * ViewLayout.ARENA_TOP,
            right = viewWidth * ViewLayout.ARENA_RIGHT,
            bottom = viewHeight * ViewLayout.ARENA_BOTTOM,
        )
    }
}

internal fun Float.clamp(min: Float, max: Float): Float = if (this < min) min else if (this > max) max else this
internal fun Float.lengthOf(x: Float, y: Float): Float = hypot(x, y)
internal fun approach(current: Float, target: Float, delta: Float): Float {
    val diff = target - current
    return when {
        abs(diff) <= delta -> target
        diff > 0 -> current + delta
        else -> current - delta
    }
}
