package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The second form: what pays for it, how long it lasts, and what it changes.
 */
class CombatModeTest {

    @Test
    @DisplayName("the gauge has to be filled before the eye can burn")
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

        // (maxAttention - modeEnterCost) / modeDrainPerSecond = 5 s of blue.
        val needed = Math.ceil(((cfg.maxAttention - cfg.modeEnterCost) / cfg.modeDrainPerSecond).toDouble()).toInt()
        rec.step(needed * 60 + 30)

        assertEquals(0f, sim.player.attention, 0.001f, "the gauge must bottom out")
        assertEquals(CombatMode.WHITE, sim.player.mode)
        assertTrue(rec.happened(SimEvent.MODE_EXITED))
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
        sim.forcePlayerHitForTest()
        sim.player.attention = cfg.maxAttention
        val rec = Recorder(sim)

        rec.step(30)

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
    @DisplayName("Player.canEnterBlueMode is a pure gate on the gauge")
    fun gatePredicate() {
        val cfg = testConfig()
        val player = Player(cfg)

        player.attention = cfg.modeEnterCost - 0.5f
        assertFalse(player.canEnterBlueMode)
        player.attention = cfg.modeEnterCost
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

        sim.input.moveY = -1f
        rec.step(180)
        assertTrue(sim.player.y >= sim.arena.top, "Sans cannot leave the board upwards")
        assertEquals(sim.arena.top + sim.cfg.playerRadius, sim.player.y, 0.5f)

        sim.input.moveY = 1f
        rec.step(360)
        assertTrue(sim.player.y <= sim.arena.bottom)
        assertEquals(sim.arena.bottom - sim.cfg.playerRadius, sim.player.y, 0.5f)

        sim.input.moveY = 0f
        sim.input.moveX = -1f
        rec.step(300)
        assertEquals(sim.arena.left + sim.cfg.playerRadius, sim.player.x, 0.5f)
    }
}
