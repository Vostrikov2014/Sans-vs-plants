package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * The soundtrack is a transcription of a tune everybody has heard, which makes one kind
 * of bug invisible to the compiler: notes that parse perfectly and simply are not the
 * riff. These checks pin what the ear recognises — the shape of the bar, the way its
 * pickups fall a chromatic step, the register it lives in — so a retune that breaks the
 * tune fails instead of only sounding odd.
 */
class MusicLibraryTest {

    private val battle = MusicLibrary.MEGALOVANIA.parse()
    private val lead = battle.parts.first().events
    private val doubled = battle.parts[1].events
    private val bass = battle.parts[2].events

    /** Compares a scheduled pitch to the note the transcription asks for. */
    private fun assertNote(event: NoteEvent, midi: Int, message: String) {
        assertEquals(midiToFreq(midi), event.freq, 0.01f, message)
    }

    private fun List<NoteEvent>.at(step: Int): NoteEvent =
        firstOrNull { it.step == step } ?: error("no note scheduled at step $step")

    @Test
    @DisplayName("the riff bar is the two pickups, the octave leap and the descent")
    fun riffShape() {
        val expected = listOf(74, 74, 86, 81, 80, 79, 77, 74, 77, 79) // D5 D5 D6 A5 G#5 G5 F5 D5 F5 G5
        val firstBar = lead.filter { it.step < 16 }
        assertEquals(expected.size, firstBar.size, "a bar of the riff holds ten notes")
        assertEquals(listOf(0, 1, 2, 4, 6, 8, 10, 11, 12, 14), firstBar.map { it.step })
        firstBar.forEachIndexed { index, event ->
            assertNote(event, expected[index], "note $index of the riff bar")
        }
    }

    @Test
    @DisplayName("the pickups fall a chromatic step every bar while the tail stays")
    fun descendingPickups() {
        assertNote(lead.at(0), 74, "bar 1 opens on D")
        assertNote(lead.at(16), 72, "bar 2 opens a step lower")
        assertNote(lead.at(32), 71, "bar 3 opens on the leading note")
        assertNote(lead.at(48), 70, "bar 4 opens a semitone above the root")
        // The tail of every bar is the same A - G# - G - F.
        for (bar in 0 until 4) {
            assertNote(lead.at(bar * 16 + 4), 81, "bar ${bar + 1} tail")
            assertNote(lead.at(bar * 16 + 6), 80, "bar ${bar + 1} tail")
            assertNote(lead.at(bar * 16 + 8), 79, "bar ${bar + 1} tail")
            assertNote(lead.at(bar * 16 + 10), 77, "bar ${bar + 1} tail")
        }
    }

    @Test
    @DisplayName("the bass walks the same roots an octave and a half below")
    fun bassRoots() {
        for (bar in 0 until 4) {
            assertNote(bass.at(bar * 16), listOf(50, 48, 47, 46)[bar], "bass root of bar ${bar + 1}")
            assertEquals(8, bass.count { it.step in bar * 16 until bar * 16 + 16 }, "eight driving eighths")
        }
    }

    @Test
    @DisplayName("the doubling joins only for the second cycle")
    fun secondCycleOpensUp() {
        assertEquals(64, doubled.first().step, "nothing plays under the first four bars")
        assertEquals(lead.size / 2, doubled.size, "the doubling covers the second cycle only")
        assertNote(doubled.first(), 62, "an octave below the lead")
    }

    @Test
    @DisplayName("the loop is eight bars of sixteenth notes at 120 bpm")
    fun timing() {
        assertEquals(128, battle.steps)
        assertEquals(0.125f, battle.stepSeconds, 0.0001f, "one sixteenth at 120 bpm")
        assertEquals(16f, battle.steps * battle.stepSeconds, 0.01f, "16 seconds before it restarts")
    }

    @Test
    @DisplayName("the menu plays the same tune, only quieter")
    fun titleIsMegalovaniaToo() {
        val title = MusicLibrary.TITLE
        assertEquals(MusicLibrary.MEGALOVANIA.parts.map { it.pattern }, title.parts.map { it.pattern })
        assertEquals(MusicLibrary.MEGALOVANIA.bpm, title.bpm)
        assertTrue(title.level < MusicLibrary.MEGALOVANIA.level, "the menu leaves headroom for the fight")
    }

    @Test
    @DisplayName("one heart left is the loudest the soundtrack ever gets")
    fun lastBreathIsTheLoudestCue() {
        // The engine scales every note and drum of a cue by this level, so the number is
        // the whole of the difference the player is supposed to feel on the hit.
        val others = listOf(
            "the fight" to MusicLibrary.MEGALOVANIA,
            "the menu" to MusicLibrary.TITLE,
            "defeat" to MusicLibrary.GAME_OVER,
            "victory" to MusicLibrary.VICTORY,
        )
        for ((name, track) in others) {
            assertTrue(
                MusicLibrary.LAST_BREATH.level > track.level,
                "the last breath has to outshine $name at ${track.level}",
            )
        }
        // Half the tempo, more than the fight: the sparseness is what carries the sting.
        assertTrue(MusicLibrary.LAST_BREATH.bpm < MusicLibrary.MEGALOVANIA.bpm)
    }

    @Test
    @DisplayName("the last breath is the same riff at half speed")
    fun lastBreathIsTheRiffSlow() {
        val slow = MusicLibrary.LAST_BREATH.parse()
        assertEquals(60f, MusicLibrary.LAST_BREATH.bpm, 0.001f)
        assertEquals(0.25f, slow.stepSeconds, 0.0001f, "a sixteenth lasts twice as long")
        val slowLead = slow.parts.first().events
        val bars = slowLead.filter { it.step < 16 }
        assertEquals(lead.filter { it.step < 16 }.map { it.freq }, bars.map { it.freq }, "the same bar, slower")
        assertEquals(bars.map { it.step }, lead.filter { it.step < 16 }.map { it.step })
        assertTrue(slow.parts[1].events.isNotEmpty(), "the drone underneath is still there")
    }

    @Test
    @DisplayName("every cue parses into something that can actually be played")
    fun tracksArePlayable() {
        val tracks = listOf(
            MusicLibrary.TITLE, MusicLibrary.MEGALOVANIA, MusicLibrary.LAST_BREATH,
            MusicLibrary.GAME_OVER, MusicLibrary.VICTORY,
        )
        for (track in tracks) {
            val parsed = track.parse()
            assertTrue(parsed.parts.isNotEmpty(), "a track without parts is silence")
            assertTrue(parsed.parts.any { it.events.isNotEmpty() }, "every part of every track is empty")
            assertTrue(parsed.stepSeconds > 0f)
            for (part in parsed.parts) {
                for (event in part.events) {
                    assertTrue(event.step in 0 until parsed.steps, "a note outside the loop")
                    assertTrue(event.freq > 0f && event.duration > 0f, "an unplayable note")
                }
            }
        }
    }
}
