package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * What plays, and how it is played.
 *
 * [MusicLibraryTest] pins the tune: the notes have to be Megalovania. These pin the parts
 * around it, which are the reason a cue stops being one lead over a click track. None of it
 * is a synthesis question — a wrong arrangement sounds wrong however warm the waveforms are —
 * so it belongs in a test of its own: which voices carry the harmony, where the phrase turns,
 * which hits a drummer would lean on.
 */
class MusicArrangementTest {

    private val fight = MusicLibrary.MEGALOVANIA.parse()
    private val bass = fight.parts[2].events
    private val padThird = fight.parts[3]
    private val padFifth = fight.parts[4]
    private val bells = fight.parts[5].events

    private fun midi(event: NoteEvent) = Math.round(
        69.0 + 12.0 * (Math.log(event.freq.toDouble() / 440.0) / Math.log(2.0)),
    ).toInt()

    private fun pitchClass(event: NoteEvent) = midi(event) % 12

    private fun List<NoteEvent>.atStep(step: Int) = first { it.step == step }

    /**
     * Every cue the game can put on the music bus. Three tests below walk this list instead of
     * naming one arrangement, because what they hold - a filter that opens above where it
     * closes, something uneven and something wet in every cue, no hit past the end of a loop -
     * is what separates an instrument from a click, and a cue written later is precisely the one
     * that has never been checked against them.
     */
    private val allCues = listOf(
        MusicLibrary.TITLE, MusicLibrary.MEGALOVANIA, MusicLibrary.FINALE, MusicLibrary.LAST_BREATH,
        MusicLibrary.GAME_OVER, MusicLibrary.VICTORY,
    )

    @Test
    @DisplayName("the fight has a harmony, a colour and a turn, not only a riff")
    fun sixVoices() {
        assertEquals(
            listOf(Timbre.LEAD, Timbre.REED, Timbre.BASS, Timbre.PAD, Timbre.PAD, Timbre.BELL),
            fight.parts.map { it.timbre },
            "the arrangement of the riff changed",
        )
        assertEquals(128, fight.steps)
    }

    @Test
    @DisplayName("the pad takes the third and the fifth and leaves the root to the bass")
    fun padDoesNotMudTheBass() {
        for (bar in 0 until 4) {
            val start = bar * 16
            val root = pitchClass(bass.atStep(start))
            for (pad in listOf(padThird, padFifth)) {
                val note = pad.events.atStep(start)
                assertNotEquals(
                    root, pitchClass(note),
                    "bar ${bar + 1}: the bed doubles the bass root, and the low end turns to mud",
                )
                assertTrue(
                    midi(note) > midi(bass.atStep(start)),
                    "bar ${bar + 1}: the bed sits below the bass it is supposed to sit on",
                )
            }
        }
    }

    @Test
    @DisplayName("the bed holds whole bars, so it breathes instead of ticking")
    fun padIsLegato() {
        for (pad in listOf(padThird, padFifth)) {
            assertEquals(8, pad.events.size, "one chord per bar, twice through")
            assertTrue(pad.events.all { it.duration > 1.5f }, "a pad of blips is a second lead")
            assertTrue(pad.attack > 0.05f, "strings that start in two milliseconds are a hammer")
            assertTrue(pad.staccato > 0.9f, "the bed has to overlap the next chord")
        }
    }

    @Test
    @DisplayName("the bells only answer at the turn, and walk down into the repeat")
    fun bellFillIsATurn() {
        assertEquals(8, bells.size)
        assertTrue(bells.all { it.step >= 112 }, "the fill belongs to the last bar, not the whole loop")
        assertEquals(
            bells.map { midi(it) }.sortedDescending(),
            bells.map { midi(it) },
            "the fill descends to the note the loop opens on",
        )
        assertEquals(71, midi(bells.last()), "and it lands on the leading note under the D the riff starts from")
    }

    @Test
    @DisplayName("the drums are played: the downbeat leans, the last hit is barely touched")
    fun drumsHaveDynamics() {
        val levels = fight.kicks.map { it.level }
        assertTrue(levels.maxOrNull()!! > 1.2f, "no kick is accented")
        assertTrue(levels.minOrNull()!! < 0.8f, "no kick is a ghost note")
        assertTrue(fight.hats.any { it.open }, "a hat that never opens is a metronome")
        for (bar in 0 until 8) {
            val inBar = fight.kicks.filter { it.step in bar * 16 until bar * 16 + 16 }
            assertEquals(
                inBar.maxOf { it.level },
                inBar.first { it.step == bar * 16 }.level,
                "bar ${bar + 1} does not lean on its first beat",
            )
        }
    }

    @Test
    @DisplayName("the second cycle drives harder, and the loop turns on an open hat")
    fun drumsMoveWithThePhrase() {
        val perBarFirst = fight.snares.count { it.step < 16 }
        val perBarLast = fight.snares.count { it.step >= 112 }
        assertTrue(perBarLast > perBarFirst, "the fill never arrives: $perBarFirst then $perBarLast")
        val opening = fight.hats.count { it.step in 0 until 48 }
        val driving = fight.hats.count { it.step in 64 until 112 }
        assertTrue(driving > opening, "the hats do not open up into sixteenths: $opening then $driving")
        assertTrue(fight.hats.any { it.open && it.step >= 112 }, "the phrase has to be released, not cut")
    }

    @Test
    @DisplayName("every part opens bright and settles dark, the way a struck body does")
    fun brightnessFalls() {
        for (cue in allCues) {
            for (part in cue.parts) {
                assertTrue(
                    part.filterOpen > part.filterClose,
                    "${cue.parts.indexOf(part)} of ${cue.bpm} bpm holds ${part.filterOpen} Hz open",
                )
                assertTrue(part.filterClose > 0f, "a closed filter of zero mutes the note")
            }
        }
    }

    @Test
    @DisplayName("nothing in a cue is perfectly even or perfectly dry")
    fun everyCueIsPerformed() {
        for (cue in allCues) {
            val parsed = cue.parse()
            assertTrue(
                parsed.parts.any { it.humanize > 0.2f },
                "a cue with no spread anywhere is a sequencer",
            )
            assertTrue(parsed.parts.any { it.reverb > 0f }, "a dry cue is an anechoic box")
            assertTrue(parsed.parts.any { it.vibrato > 0f }, "a held note without a wobble is a tone")
            assertTrue(
                parsed.parts.any { it.detune > 0f },
                "one oscillator per note has no thickness to it",
            )
        }
    }

    @Test
    @DisplayName("the human spread stays a performance, not a drunk player")
    fun spreadIsSmall() {
        val stepSeconds = MusicLibrary.MEGALOVANIA.parse().stepSeconds
        for (part in fight.parts) {
            assertTrue(part.humanize in 0f..1f, "a spread of ${part.humanize} is not a nuance")
            val late = part.humanize * 0.009f
            val cents = part.humanize * 7f
            assertTrue(late < stepSeconds * 0.15f, "notes ${late}s late drag behind the beat")
            assertTrue(cents < 12f, "${cents} cents of scatter is audible as out of tune")
        }
    }

    @Test
    @DisplayName("the riff is still the loudest thing, and the bed never overtakes it")
    fun mixIsBalanced() {
        // Levels belong to the transcription, not to the parsed grid: a ParsedPart carries
        // the notes it scheduled, and each of those notes already knows what it is worth.
        val spec = MusicLibrary.MEGALOVANIA.parts
        val lead = spec.first()
        for (part in spec.drop(1)) {
            if (part.timbre == Timbre.BASS) continue // A low note needs more level to match.
            assertTrue(
                lead.gain > part.gain,
                "the ${part.timbre} at ${part.gain} outweighs the tune at ${lead.gain}",
            )
        }
        val padSum = spec[3].gain + spec[4].gain
        assertTrue(padSum < lead.gain * 1.2f, "two pads louder than the riff is an arrangement mistake")
    }

    @Test
    @DisplayName("the last breath is a music box over a drone, with no kit behind it")
    fun lastBreathIsBare() {
        val slow = MusicLibrary.LAST_BREATH.parse()
        assertEquals(Timbre.BELL, slow.parts.first().timbre, "the riff cracks on a music box")
        assertTrue(slow.snares.isEmpty() && slow.hats.isEmpty(), "a hi-hat would put the beat back")
        assertTrue(slow.kicks.isNotEmpty(), "the heartbeat is the whole point of the cue")
        assertTrue(slow.parts.any { it.timbre == Timbre.WIND }, "and something has to breathe underneath")
        val kickLevels = slow.kicks.map { it.level }.distinct()
        assertTrue(kickLevels.size > 1, "four beats at one level is a metronome, not a pulse")
    }

    @Test
    @DisplayName("the victory bells state the fanfare an octave above, once")
    fun victoryCallAndResponse() {
        val lead = MusicLibrary.VICTORY.parts[1]
        val bells = MusicLibrary.VICTORY.parts[2]
        assertEquals(lead.rootMidi + 12, bells.rootMidi, "the answer is the same line, higher")
        assertEquals(
            lead.pattern.take(16),
            bells.pattern.take(16),
            "the first bar has to be the same statement",
        )
        assertTrue(bells.pattern.take(16).count { it != '.' } > 1)
        assertTrue(
            bells.pattern.drop(16).all { it == '.' },
            "the second bar belongs to the lead alone",
        )
    }

    @Test
    @DisplayName("a drum mark is either a hit with a level or nothing")
    fun drumGrammar() {
        assertEquals(1.35f to false, drumLevel('o'))
        assertEquals(1f to false, drumLevel('x'))
        assertEquals(0.5f to false, drumLevel('c'))
        assertEquals(1.35f to true, drumLevel('O'))
        assertEquals(0.5f to true, drumLevel('C'))
        assertNullMark('.')
        assertNullMark(' ')
    }

    private fun assertNullMark(token: Char) {
        assertTrue(drumLevel(token) == null, "'$token' should be a rest")
    }

    @Test
    @DisplayName("no cue schedules a hit outside its own loop")
    fun everythingFitsTheLoop() {
        for (cue in allCues) {
            val parsed = cue.parse()
            val hits = parsed.kicks + parsed.snares + parsed.hats
            assertTrue(hits.all { it.step in 0 until parsed.steps }, "a drum hit past the end of the loop")
            assertTrue(hits.all { it.level > 0f && it.level <= 1.4f }, "a hit above the accent ceiling clips")
            for (part in parsed.parts) {
                assertTrue(part.events.all { it.gain > 0f }, "a silent note is a mistake, not a rest")
            }
        }
    }
}
