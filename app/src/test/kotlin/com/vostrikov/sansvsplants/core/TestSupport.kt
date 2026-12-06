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

internal fun testSim(config: GameConfig = testConfig()): BattleSim =
    BattleSim(cfg = config, rng = Random(0x5EEDBEEFL)).apply {
        setViewport(ViewLayout.REFERENCE_WIDTH, 640f)
    }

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
 */
internal fun BattleSim.withStableBoard(): Enemy {
    makePlayerUntouchable()
    val enemy = spawnOne(EnemyKind.SPROUT, hp = 100000f)
    freeze(enemy, x = arena.centerX, y = arena.top - 70f, hp = 100000f)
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
