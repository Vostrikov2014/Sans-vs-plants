package com.vostrikov.sansvsplants.core

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Everything that can be tuned about the fight lives here: no magic numbers are
 * duplicated inside the simulation, and a test can build its own variant.
 *
 * Units: the world is expressed in reference pixels of a 360-unit-wide portrait
 * viewport (see [ViewLayout]), time is in seconds.
 */
data class GameConfig(
    // --- Player: Sans has a single hit point, i.e. two hits end the run ------
    val playerSpeed: Float = 132f,
    val playerRadius: Float = 5.5f,
    val hitsUntilDeath: Int = 2,
    val firstHitInvulnerability: Float = 2.1f,
    val firstHitSpeedBonus: Float = 1.18f,
    val firstHitDamageBonus: Float = 1.35f,
    val firstHitRefillAttention: Boolean = true,

    // --- Attention points: the fuel of the second (blue) form ---------------
    val maxAttention: Float = 100f,
    val modeEnterCost: Float = 45f,
    val modeDrainPerSecond: Float = 9f,
    val attentionPerWhiteDamage: Float = 0.62f,
    val attentionPerBlueDamage: Float = 0.34f,
    val attentionPerKill: Float = 7f,

    // --- Bone throw (mode 1): flies out, then comes back to the hand ---------
    val boneThrowCooldown: Float = 0.42f,
    val boneLaunchSpeed: Float = 250f,
    val boneReturnDistance: Float = 118f,
    val boneMaxOutTime: Float = 0.52f,
    val boneReturnAcceleration: Float = 900f,
    val boneMaxReturnSpeed: Float = 430f,
    val boneLifetime: Float = 2.4f,
    val boneDamageWhite: Float = 9f,
    val boneDamageBlue: Float = 7f,
    val boneBlueStationaryMultiplier: Float = 2.6f,
    val boneBlueStun: Float = 0.45f,
    val boneRadius: Float = 5f,

    // --- Gaster blaster (mode 2): floating skull that fires a blue beam ------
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

    // --- Feel -----------------------------------------------------------------
    val hitStopDuration: Float = 0.045f,
    val bulletHitGrace: Float = 0.12f,
    val waveBreakDuration: Float = 1.9f,
    val comboWindow: Float = 3.4f,
    val enemySpawnGrace: Float = 0.55f,
    val telegraphTime: Float = 0.36f,
) {
    companion object {
        val Default = GameConfig()
    }
}

/** Geometry of the portrait play field; shared by the simulation and renderer. */
object ViewLayout {
    /** Fixed logical width; the height follows the real device aspect ratio. */
    const val REFERENCE_WIDTH = 360f

    /** Top of the band where plants hover, as a fraction of the view height. */
    const val ENEMY_BAND_TOP = 0.115f
    const val ENEMY_BAND_BOTTOM = 0.34f

    /** The battle board Sans moves inside: [left, top, right, bottom] fractions. */
    const val ARENA_LEFT = 0.055f
    const val ARENA_TOP = 0.40f
    const val ARENA_RIGHT = 0.945f
    const val ARENA_BOTTOM = 0.735f

    /** Height reserved for the touch controls under the arena. */
    const val CONTROLS_TOP = 0.75f
}

/** Rectangle of the battle board in world units for a given view height. */
data class Arena(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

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
