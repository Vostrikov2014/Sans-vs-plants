package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The second form: what pays for it, how long it lasts, and what it changes.
 *
 * The rules were written to keep the choice with the player: the gauge is charged
 * from the first frame and refills by itself, so no hit is ever required to put the
 * blue eye on.
 */
class CombatModeTest {

    @Test
    @DisplayName("the second form is available on the very first frame")
    fun blueFormIsReadyFromTheStart() {
        val cfg = testConfig()
        val sim = testSim(cfg)
        sim.withStableBoard()

        assertEquals(cfg.initialAttention, sim.player.attention, 0.001f)
        assertEquals(0, sim.player.hitsTaken)
        assertTrue(sim.player.canEnterBlueMode, "switching is the player's choice, not a consequence")

        val rec = Recorder(sim)
        sim.input.wantModeToggle = true
        rec.step(1)

        assertEquals(CombatMode.BLUE, sim.player.mode)
        assertTrue(rec.happened(SimEvent.MODE_ENTERED))
        assertEquals(0, sim.player.hitsTaken, "nothing had to hurt for this")
    }

    @Test
    @DisplayName("an empty gauge fills back on its own, without damage")
    fun gaugeRefillsWithoutBeingHit() {
        val sim = testSim()
        sim.withStableBoard()
        val cfg = sim.cfg
        sim.player.attention = 0f
        val rec = Recorder(sim)

        // One entry fee arrives in modeEnterCost / attentionRegenPerSecond seconds.
        val seconds = Math.ceil((cfg.modeEnterCost / cfg.attentionRegenPerSecond).toDouble()).toInt()
        rec.step(seconds * 60)

        assertEquals(0, sim.player.hitsTaken, "waiting is a way back into the form")
        assertTrue(sim.player.attention >= cfg.modeEnterCost)
        assertTrue(sim.player.canEnterBlueMode)
    }

    @Test
    @DisplayName("the gauge has to cover the entry fee, and that is the whole gate")
    fun blueModeNeedsAttention() {
        val sim = testSim()
        sim.withStableBoard()
        sim.player.attention = sim.cfg.modeEnterCost - 1f
        val rec = Recorder(sim)

        sim.input.wantModeToggle = true
        rec.step(2)

        assertEquals(CombatMode.WHITE, sim.player.mode)
        assertFalse(rec.happened(SimEvent.MODE_ENTERED))
    }

    @Test
    @DisplayName("entering blue pays the entry fee once")
    fun enteringBluePaysTheFee() {
        val sim = testSim()
        sim.withStableBoard()
        val cfg = sim.cfg
        sim.player.attention = cfg.maxAttention
        val rec = Recorder(sim)

        sim.input.wantModeToggle = true
        rec.step(1)

        assertEquals(CombatMode.BLUE, sim.player.mode)
        // The entry fee and the first frame of the drain land in the same update.
        assertEquals(cfg.maxAttention - cfg.modeEnterCost - cfg.blueFrameCost(), sim.player.attention, 0.01f)
        assertTrue(rec.happened(SimEvent.MODE_ENTERED))
        assertTrue(sim.player.canEnterBlueMode || sim.player.mode == CombatMode.BLUE)
    }

    @Test
    @DisplayName("blue mode drains and ends on its own")
    fun blueModeDrains() {
        val sim = testSim()
        sim.withStableBoard()
        val cfg = sim.cfg
        sim.player.attention = cfg.maxAttention
        val rec = Recorder(sim)

        sim.input.wantModeToggle = true
        rec.step(1)
        rec.reset()

        // (maxAttention - modeEnterCost) / modeDrainPerSecond = 8.9 s of blue.
        val needed = Math.ceil(((cfg.maxAttention - cfg.modeEnterCost) / cfg.modeDrainPerSecond).toDouble()).toInt()
        rec.step(needed * 60 + 30)

        assertEquals(CombatMode.WHITE, sim.player.mode, "the form ends on its own")
        assertTrue(rec.happened(SimEvent.MODE_EXITED))
        // The tank ran dry; the frames left in the test have only begun to refill it.
        assertTrue(sim.player.attention < cfg.modeEnterCost, "not enough to jump straight back in")
    }

    @Test
    @DisplayName("dropping out of blue locks the switch for a moment, then frees it")
    fun exitingBlocksAnInstantReturn() {
        val sim = testSim()
        sim.withStableBoard()
        val cfg = sim.cfg
        sim.giveBlueMode()
        val rec = Recorder(sim)

        sim.input.wantModeToggle = true
        rec.step(1)

        assertEquals(CombatMode.WHITE, sim.player.mode)
        assertEquals(cfg.modeSwitchCooldown, sim.player.modeCooldown, 0.02f)
        assertFalse(sim.player.canEnterBlueMode, "a full tank is not enough inside the lock")

        sim.input.wantModeToggle = true
        rec.step(1)
        assertEquals(CombatMode.WHITE, sim.player.mode, "the form cannot be flickered on the next frame")

        rec.step((cfg.modeSwitchCooldown * 60).toInt() + 2)
        sim.input.wantModeToggle = true
        rec.step(1)
        assertEquals(CombatMode.BLUE, sim.player.mode, "once the lock is over, the player chooses again")
    }

    @Test
    @DisplayName("toggling again drops out of blue immediately")
    fun togglingExitsBlue() {
        val sim = testSim()
        sim.withStableBoard()
        sim.giveBlueMode()
        val rec = Recorder(sim)

        sim.input.wantModeToggle = true
        rec.step(1)

        assertEquals(CombatMode.WHITE, sim.player.mode)
        assertTrue(rec.happened(SimEvent.MODE_EXITED))
    }

    @Test
    @DisplayName("the last breath can hold the gauge ready without switching")
    fun lastBreathKeepsTheGaugeButDoesNotSwitch() {
        val sim = testSim()
        sim.withStableBoard()
        val cfg = sim.cfg
        // Two hearts left: the hit below is the one that lands him on the last one.
        sim.player.hearts = 2
        sim.forcePlayerHitForTest()
        sim.player.attention = cfg.maxAttention
        val rec = Recorder(sim)

        rec.step(30)

        assertTrue(sim.player.lastBreath, "the rig is the last breath, not a fresh soul")
        assertEquals(CombatMode.WHITE, sim.player.mode, "the form is always the player's choice")
        assertTrue(sim.player.canEnterBlueMode)
        assertFalse(rec.happened(SimEvent.MODE_ENTERED))
    }

    @Test
    @DisplayName("the blaster belongs to the blue form only")
    fun blasterNeedsBlueMode() {
        val sim = testSim()
        sim.withStableBoard()
        sim.player.attention = sim.cfg.maxAttention
        val rec = Recorder(sim)

        sim.input.wantBlaster = true
        rec.step(2)

        assertEquals(CombatMode.WHITE, sim.player.mode)
        assertFalse(rec.happened(SimEvent.BLASTER_SUMMONED))
        assertTrue(sim.blasters().isEmpty())
    }

    @Test
    @DisplayName("Player.canEnterBlueMode is a pure gate on the gauge and the lock")
    fun gatePredicate() {
        val cfg = testConfig()
        val player = Player(cfg)

        assertEquals(cfg.initialAttention, player.attention, 0.001f, "a run starts charged")
        assertTrue(cfg.initialAttention >= cfg.modeEnterCost, "the first switch must never need a hit")
        assertTrue(player.canEnterBlueMode)

        player.attention = cfg.modeEnterCost - 0.5f
        assertFalse(player.canEnterBlueMode)
        player.attention = cfg.modeEnterCost
        assertTrue(player.canEnterBlueMode)
        player.modeCooldown = cfg.modeSwitchCooldown
        assertFalse(player.canEnterBlueMode, "the lock that follows an exit is part of the gate")
        player.modeCooldown = 0f
        assertTrue(player.canEnterBlueMode)
        player.mode = CombatMode.BLUE
        assertFalse(player.canEnterBlueMode, "already in the second form")
        player.mode = CombatMode.WHITE
        player.alive = false
        assertFalse(player.canEnterBlueMode, "a dead Sans has no forms left")
    }

    @Test
    @DisplayName("movement stays inside the board")
    fun playerIsClampedToTheArena() {
        val sim = testSim()
        sim.withStableBoard()
        sim.makePlayerUntouchable()
        val rec = Recorder(sim)

        // The jump replaced the vertical axis: held, it keeps him in the air above the
        // grass, and he never leaves the board while doing it.
        val floor = sim.arena.standY(sim.cfg.playerStandHeight)
        repeat(120) {
            sim.input.wantJump = true
            sim.input.jumpHeld = true
            rec.step(1)
        }
        assertTrue(sim.player.y >= sim.arena.top, "Sans cannot leave the board upwards")
        assertTrue(sim.player.y <= floor, "and he cannot dig through the grass")

        sim.input.wantJump = false
        sim.input.jumpHeld = false
        rec.step(120)
        assertTrue(sim.player.grounded, "gravity hands him back to the floor")
        assertEquals(floor, sim.player.y, 0.5f)

        sim.input.moveX = -1f
        rec.step(300)
        assertEquals(sim.arena.left + sim.cfg.playerRadius, sim.player.x, 0.5f)
    }
}
