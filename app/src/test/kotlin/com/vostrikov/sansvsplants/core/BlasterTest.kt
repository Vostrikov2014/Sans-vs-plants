package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * The skull of the second form: it is summoned, it charges, it sweeps a straight
 * blue beam that also deletes hostile bullets, and then it fades.
 */
class BlasterTest {

    /** Geometry of [summonBlaster]: muzzle = player + facing * 16, player.y - 26. */
    private class Rig(val sim: BattleSim, val target: Enemy, val rec: Recorder) {
        val muzzleX: Float = sim.player.x + sim.player.facing * 16f
        val muzzleY: Float = sim.player.y - 26f

        init {
            // Point the muzzle straight at the parked plant.
            sim.input.aimOverride = atan2(target.y - muzzleY, target.x - muzzleX)
        }
    }

    private fun rig(): Rig {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.player.facing = 1f
        val target = sim.spawnOne(EnemyKind.SPROUT, hp = 1000f)
        sim.freeze(target, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 1000f)
        sim.giveBlueMode()
        return Rig(sim, target, Recorder(sim))
    }

    @Test
    @DisplayName("summoning costs attention and a cooldown slot")
    fun summonPrice() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        sim.player.attention = cfg.maxAttention
        val rec = r.rec

        sim.input.wantBlaster = true
        rec.step(1)

        assertTrue(rec.happened(SimEvent.BLASTER_SUMMONED))
        assertEquals(1, sim.blasters().size)
        // The same frame also drains the blue form for the first time.
        assertEquals(cfg.maxAttention - cfg.blasterAttentionCost - cfg.blueFrameCost(), sim.player.attention, 0.01f)
        assertTrue(sim.player.blasterCooldown > 0f)

        // Still on cooldown: a second press cannot stack another skull.
        sim.input.wantBlaster = true
        rec.step(1)
        assertEquals(1, rec.occurrences(SimEvent.BLASTER_SUMMONED))
    }

    @Test
    @DisplayName("charge, fire and fade happen in that order")
    fun fullCycle() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        sim.input.wantBlaster = true
        r.rec.step(1)

        val cycle = ((cfg.blasterChargeTime + cfg.blasterFireTime + cfg.blasterFadeTime) * 60).toInt() + 10
        r.rec.step(cycle)

        val types = r.rec.types()
        assertTrue(types.containsAll(listOf(SimEvent.BLASTER_SUMMONED, SimEvent.BLASTER_CHARGED, SimEvent.BLASTER_FIRED)))
        assertTrue(
            types.indexOf(SimEvent.BLASTER_CHARGED) < types.indexOf(SimEvent.BLASTER_FIRED),
            "the cue must come before the beam, that is what makes it readable",
        )
        assertTrue(sim.blasters().isEmpty(), "the skull is gone once it faded")
    }

    @Test
    @DisplayName("the charge cue fires once per skull")
    fun chargeCueOnce() {
        val r = rig()
        r.sim.input.wantBlaster = true
        r.rec.step(120)
        assertEquals(1, r.rec.occurrences(SimEvent.BLASTER_CHARGED))
    }

    @Test
    @DisplayName("the beam damages what sits on its line")
    fun beamDamage() {
        val r = rig()
        val cfg = r.sim.cfg
        r.sim.input.wantBlaster = true
        r.rec.step(90)

        val hits = r.rec.amounts(SimEvent.ENEMY_HIT)
        assertTrue(hits.isNotEmpty(), "the beam must reach the plant it is aimed at")
        assertEquals(cfg.blasterDamage, hits.first(), 0.01f)
        assertEquals(1, hits.size, "one skull, one hit per target")
    }

    @Test
    @DisplayName("the beam sweeps bullets away")
    fun beamClearsBullets() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg
        assertTrue(cfg.blasterClearsBullets)

        // A seed parked on the beam line, far enough from Sans to be harmless.
        val angle = atan2(r.target.y - r.muzzleY, r.target.x - r.muzzleX)
        val bullet = sim.spawnBullet(
            kind = BulletKind.SEED,
            x = r.muzzleX + cos(angle) * 60f,
            y = r.muzzleY + sin(angle) * 60f,
            vx = 0f,
            vy = 0f,
            radius = 4f,
            telegraph = 0f,
            maxLife = 20f,
            stationary = true,
        )
        assertTrue(sim.bullets().contains(bullet))

        sim.input.wantBlaster = true
        r.rec.step(90)

        assertTrue(r.rec.happened(SimEvent.BULLET_DESTROYED))
        assertFalse(sim.bullets().contains(bullet))
    }

    @Test
    @DisplayName("only a limited number of skulls is on screen")
    fun maxActiveSkulls() {
        val r = rig()
        val sim = r.sim
        val cfg = sim.cfg

        repeat(cfg.blasterMaxActive + 2) {
            sim.player.attention = cfg.maxAttention
            sim.player.blasterCooldown = 0f
            sim.input.wantBlaster = true
            r.rec.step(1)
        }

        assertEquals(cfg.blasterMaxActive, sim.blasters().size)
        assertEquals(cfg.blasterMaxActive, r.rec.occurrences(SimEvent.BLASTER_SUMMONED))
    }

    @Test
    @DisplayName("a skull that cannot afford its cost is not summoned")
    fun notEnoughAttention() {
        val r = rig()
        val sim = r.sim
        sim.player.mode = CombatMode.BLUE
        sim.player.attention = sim.cfg.blasterAttentionCost - 1f
        sim.player.blasterCooldown = 0f

        sim.input.wantBlaster = true
        r.rec.step(2)

        assertFalse(r.rec.happened(SimEvent.BLASTER_SUMMONED))
        assertTrue(sim.blasters().isEmpty())
    }

    @Test
    @DisplayName("the beam chews through the boss")
    fun bossTakesBeamDamage() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        sim.player.facing = 1f
        val boss = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 260f, radius = 21f)
        sim.freeze(boss, x = RIG_TARGET_X, y = RIG_TARGET_Y, hp = 260f)
        sim.giveBlueMode()
        val muzzleX = sim.player.x + sim.player.facing * 16f
        val muzzleY = sim.player.y - 26f
        sim.input.aimOverride = atan2(boss.y - muzzleY, boss.x - muzzleX)
        val rec = Recorder(sim)

        val before = boss.hp
        // One skull does 26 of the boss' 260 hit points, so two of them must show.
        repeat(2) {
            sim.player.attention = sim.cfg.maxAttention
            sim.player.blasterCooldown = 0f
            sim.input.wantBlaster = true
            rec.step(1)
            rec.step(70)
        }

        assertEquals(2, rec.amounts(SimEvent.ENEMY_HIT).size)
        assertTrue(boss.hp < before, "the beam must damage the boss")
        assertEquals(260f - 2 * sim.cfg.blasterDamage, boss.hp, 0.01f)
    }

    @Test
    @DisplayName("the boss turns angry below half health")
    fun bossSecondPhase() {
        val sim = testSim()
        sim.makePlayerUntouchable()
        sim.player.x = RIG_PLAYER_X
        sim.player.y = RIG_PLAYER_Y
        val boss = sim.spawnOne(EnemyKind.FLOWER_KING, hp = 260f, radius = 21f)
        // Half health, and left free so its own behaviour runs: that is where the
        // phase switch lives.
        sim.freeze(boss, x = RIG_TARGET_X, y = 150f, hp = 120f)
        boss.maxHp = 260f
        boss.stunTimer = 0f
        val rec = Recorder(sim)

        rec.step(1)

        assertEquals(1, boss.phase, "crossing half health switches the form")
        assertTrue(rec.happened(SimEvent.BOSS_PHASE_TWO))
    }
}
