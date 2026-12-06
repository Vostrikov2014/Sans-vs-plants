package com.vostrikov.sansvsplants.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Saved records: what counts as a record, and what survives a restart. */
class ProgressTest {

    @Test
    @DisplayName("a fresh profile starts empty")
    fun freshProfile() {
        val progress = Progress(InMemoryProgressStore())
        assertEquals(0L, progress.bestScore)
        assertEquals(0, progress.bestWave)
        assertEquals(0, progress.totalRuns)
        assertEquals(0, progress.totalKills)
        assertEquals(0, progress.bestCombo)
        assertTrue(progress.musicEnabled, "sound is on by default")
        assertTrue(progress.sfxEnabled)
        assertFalse(progress.sawTutorial)
    }

    @Test
    @DisplayName("a better run reports a record and lifts every stat")
    fun newRecord() {
        val progress = Progress(InMemoryProgressStore())

        val record = progress.submitRun(score = 1500L, wave = 2, kills = 9, combo = 4)

        assertTrue(record)
        assertEquals(1500L, progress.bestScore)
        assertEquals(2, progress.bestWave)
        assertEquals(4, progress.bestCombo)
        assertEquals(1, progress.totalRuns)
        assertEquals(9, progress.totalKills)
    }

    @Test
    @DisplayName("a worse score is not a record but still counts")
    fun noRecordStillCounts() {
        val progress = Progress(InMemoryProgressStore())
        progress.submitRun(1000L, 3, 10, 2)

        val record = progress.submitRun(500L, 2, 3, 9)

        assertFalse(record)
        assertEquals(1000L, progress.bestScore, "the best score is never lowered")
        assertEquals(3, progress.bestWave, "the best wave is never lowered")
        assertEquals(9, progress.bestCombo, "a longer combo chain is a new best")
        assertEquals(2, progress.totalRuns)
        assertEquals(13, progress.totalKills)
    }

    @Test
    @DisplayName("settings are written through to storage")
    fun settingsPersist() {
        val store = InMemoryProgressStore()
        val first = Progress(store)
        first.musicEnabled = false
        first.sfxEnabled = false
        first.sawTutorial = true
        first.submitRun(700L, 1, 4, 1)

        // A new process reads the same file.
        val second = Progress(store)
        assertFalse(second.musicEnabled)
        assertFalse(second.sfxEnabled)
        assertTrue(second.sawTutorial)
        assertEquals(700L, second.bestScore)
        assertEquals(1, second.totalRuns)
    }

    @Test
    @DisplayName("erasing wipes the records but keeps the defaults readable")
    fun erase() {
        val store = InMemoryProgressStore()
        val progress = Progress(store)
        progress.submitRun(2000L, 3, 21, 7)

        progress.erase()

        assertEquals(0L, progress.bestScore)
        assertEquals(0, progress.bestWave)
        assertEquals(0, progress.totalRuns)
        assertEquals(0, progress.totalKills)
        assertEquals(0, progress.bestCombo)
        assertTrue(Progress(store).musicEnabled, "a cleared key falls back to the default")
    }

    @Test
    @DisplayName("an identical score is not a record")
    fun tiesAreNotRecords() {
        val progress = Progress(InMemoryProgressStore())
        progress.submitRun(900L, 1, 5, 1)
        assertFalse(progress.submitRun(900L, 1, 5, 1))
        assertEquals(2, progress.totalRuns)
    }
}
