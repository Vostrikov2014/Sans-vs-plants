package com.vostrikov.sansvsplants.core

import kotlin.random.Random

/**
 * Shared fixtures for the simulation tests.
 *
 * The rules under test are timing sensitive (a bone flies for about a second, the
 * charge has three phases), so every helper here works in fixed 60 Hz steps and a
 * seeded [Random]: the same test always runs the exact same frames.
 */

internal fun testConfig() = GameConfig(
    // Freeze frames and spawn grace would swallow events in short tests, and the
    // opening delay only adds noise; the values under test are left at the defaults.
    hitStopDuration = 0f,
    enemySpawnGrace = 0f,
    telegraphTime = 0.05f,
)

/**
 * The board the tests fight on: the landscape default, 480x240 logical units, so the
 * arena runs from x 14 to 336 and y 101 to 216, the grass being the bottom edge, and the
 * plant band from x 211 to 329.
 */
internal fun testSim(config: GameConfig = testConfig()): BattleSim =
    BattleSim(cfg = config, rng = Random(0x5EEDBEEFL)).apply {
        setViewport(ViewLayout.DEFAULT_WIDTH, ViewLayout.REFERENCE_HEIGHT)
    }

/**
 * Sans's spot in a weapon rig: middle of the board, away from every clamp. The height is
 * the one he stands at on the grass, [ViewLayout.ARENA_BOTTOM] minus
 * [GameConfig.playerStandHeight]: a rig placed any higher starts the test airborne, and
 * an airborne Sans neither walks nor runs his leg cycle.
 */
internal const val RIG_PLAYER_X = 175f
internal const val RIG_PLAYER_Y = 200f

/** A plant parked straight above him, [RIG_TARGET_GAP] units away. */
internal const val RIG_TARGET_X = 175f
internal const val RIG_TARGET_Y = 120f
internal const val RIG_TARGET_GAP = RIG_PLAYER_Y - RIG_TARGET_Y

/**
 * The same plant moved into melee range: [GameConfig.swingRange] is 46 and a plant radius
 * adds another 12.5, so a target 40 up is hit without any doubt about the arc, while
 * [RIG_TARGET_GAP] is comfortably out of it.
 */
internal const val RIG_MELEE_Y = 160f
internal const val RIG_MELEE_GAP = RIG_PLAYER_Y - RIG_MELEE_Y

/** Collects the events of every step so a test can assert on the whole sequence. */
internal class Recorder(val sim: BattleSim) {
    val events = ArrayList<BattleEvent>()

    init {
        collect()
    }

    /**
     * Moves everything queued since the last call into the log. The simulation
     * discards its queue on a freeze frame, so [step] collects both before and
     * after the update instead of only after it.
     */
    fun collect() {
        events.addAll(sim.drainEvents())
    }

    fun step(frames: Int, dt: Float = 1f / 60f) {
        repeat(frames) {
            collect()
            sim.update(dt)
            collect()
        }
    }

    fun types(): List<SimEvent> = events.map { it.type }

    fun happened(type: SimEvent): Boolean = events.any { it.type == type }

    fun occurrences(type: SimEvent): Int = events.count { it.type == type }

    fun amounts(type: SimEvent): List<Float> = events.filter { it.type == type }.map { it.amount }

    fun firstIndexOf(type: SimEvent): Int = types().indexOf(type)

    /** Drops everything recorded so far, for tests that assert on one phase only. */
    fun reset() {
        events.clear()
        collect()
    }

    /**
     * Holds STRIKE for [frames] frames, which is what a thumb kept on the button
     * does: the simulation clears its intent at the end of every update.
     */
    fun holdSwing(frames: Int) {
        repeat(frames) {
            sim.input.wantSwing = true
            step(1)
        }
    }
}

/**
 * Parks a plant exactly where the test needs it: no spawn grace, no attacks, no
 * drift. A stunned enemy is skipped by the AI and its velocity is driven to zero,
 * which makes it both immovable and "stationary" for the blue-bone rule.
 */
internal fun BattleSim.freeze(
    enemy: Enemy,
    x: Float,
    y: Float,
    hp: Float = 1000f,
): Enemy {
    enemy.x = x
    enemy.y = y
    enemy.anchorX = x
    enemy.anchorY = y
    enemy.vx = 0f
    enemy.vy = 0f
    enemy.spawnGrace = 0f
    enemy.telegraph = 0f
    enemy.attackTimer = 900f
    enemy.stunTimer = 900f
    enemy.maxHp = hp
    enemy.hp = hp
    return enemy
}

/** Adds a single plant of the wanted kind and returns it. */
internal fun BattleSim.spawnOne(
    kind: EnemyKind,
    hp: Float = 400f,
    radius: Float = 12.5f,
    contactDamage: Int = 0,
): Enemy {
    addEnemyToField(
        WaveDirector.EnemySpec(
            kind = kind,
            xFraction = 0.5f,
            yFraction = 0.5f,
            hp = hp,
            radius = radius,
            delay = 0f,
            contactDamage = contactDamage,
            phase = 0,
        )
    )
    return enemies().last()
}

/**
 * Leaves one immortal, motionless plant on the board. The wave director starts the
 * next wave as soon as the field is empty, so a test that runs for a few seconds
 * would otherwise drift into a real wave and stop being isolated.
 *
 * The plant sits in the middle height of the band it is meant to hold, so nothing has
 * to drag it back once the freeze runs out.
 */
internal fun BattleSim.withStableBoard(): Enemy {
    makePlayerUntouchable()
    val enemy = spawnOne(EnemyKind.SPROUT, hp = 100000f)
    freeze(enemy, x = viewWidthForAi() * 0.62f, y = arena.centerY, hp = 100000f)
    return enemy
}

/** Makes the plants unable to interrupt a weapon test with a hit. */
internal fun BattleSim.makePlayerUntouchable() {
    player.invulnTimer = 10000f
}

/** Blue form with a full tank, without walking through the mode-entry code path. */
internal fun BattleSim.giveBlueMode() {
    player.attention = cfg.maxAttention
    player.mode = CombatMode.BLUE
}

/**
 * What [frames] frames of the blue form cost from the gauge. The drain and the entry
 * fee are applied inside the same update as everything else, so a test that reads the
 * gauge one frame later has to account for it.
 */
internal fun GameConfig.blueFrameCost(frames: Int = 1): Float = modeDrainPerSecond * frames / 60f
