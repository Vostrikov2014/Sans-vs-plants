package com.vostrikov.sansvsplants.audio

import kotlin.math.pow

/**
 * Soundtrack data.
 *
 * The theme of the fight is "Megalovania" by Toby Fox, written out note by note for
 * this synth — it is the tune the whole game is built around, and it is the only
 * borrowed one; the cues around it are original. No sound was taken from Undertale:
 * these are just numbers the synthesiser turns into waves. Patterns are declared as
 * text, one character per 16th-note step:
 *
 *   '.'  rest
 *   '_'  hold the previous note for one more step
 *   0-9  index into the track scale (10 and up wrap into the next octave)
 *   a-z  the same count from 10 up to 35, for tunes that need more than two octaves
 *
 * A tune that leaves its scale — the chromatic riff below — is written with
 * [chromatic] instead, which compiles note names ("D5 D5 D6:2") into that same grid, so
 * the transcription can be read against the song it comes from.
 */

/** Oscillator families available to the synth. Effects still use these directly. */
enum class Wave { SQUARE, PULSE25, TRI, SAW, SINE, NOISE }

/**
 * One sequenced part.
 *
 * Beyond the notes it carries how the part is *played*: [humanize] spreads the timing,
 * the velocity and the intonation of every note the way a hand does, [vibrato] arrives
 * after [vibDelay] rather than from the first millimetre of the note, [filterOpen] and
 * [filterClose] let the tone open brightly and settle dark, and [reverb] says how much
 * of it belongs to the room. Those four things together are the difference between a
 * sequencer and a performance.
 *
 * @param rootMidi midi note the degree 0 resolves to
 * @param pattern  one character per step
 * @param gain     mix level of the part
 * @param detune   cents of spread of the voice's second oscillator, which is what gives a
 *                 tone its thickness without giving it a beat to wobble on
 */
data class Part(
    val timbre: Timbre,
    val rootMidi: Int,
    val pattern: String,
    val gain: Float,
    val staccato: Float = 0.85f,
    val attack: Float = 0.008f,
    val release: Float = 0.12f,
    val echo: Float = 0f,
    val reverb: Float = 0f,
    val pan: Float = 0f,
    val vibrato: Float = 0f,
    val vibRate: Float = 5.4f,
    val vibDelay: Float = 0.14f,
    val detune: Float = 0f,
    val filterOpen: Float = 4200f,
    val filterClose: Float = 1100f,
    val filterDecay: Float = 0.14f,
    val resonance: Float = 0.3f,
    val humanize: Float = 0f,
    val breath: Float = 0f,
    val decay: Float = 0f,
)

/**
 * One struck drum.
 *
 * @param level 1 is a normal hit, above it an accent, below it a ghost note; a machine
 *              plays every hit at the same level, which is the second thing that gives it away
 * @param open  for the hi-hat only: the cymbals are released and the sound rings on
 */
class DrumHit(val step: Int, val level: Float, val open: Boolean)

data class Drums(
    val kick: String = "",
    val snare: String = "",
    val hat: String = "",
)

/**
 * @param scale semitone offsets of the scale the degrees resolve inside
 * @param level master trim of the whole cue, applied to every note and drum it schedules;
 *              above 1 deliberately, to push one track past the others
 */
data class TrackSpec(
    val bpm: Float,
    val scale: IntArray,
    val parts: List<Part>,
    val drums: Drums = Drums(),
    /** Master level so a quieter track still switches instantly. */
    val level: Float = 1f,
) {
    val steps: Int get() = maxOf(parts.maxOfOrNull { it.pattern.length } ?: 16, drumsLength())

    private fun drumsLength(): Int = maxOf(drums.kick.length, maxOf(drums.snare.length, drums.hat.length))
}

private val NATURAL_MINOR = intArrayOf(0, 2, 3, 5, 7, 8, 10)
private val MAJOR_PENTATONIC = intArrayOf(0, 2, 4, 7, 9)
private val MINOR = NATURAL_MINOR

/** Every semitone: on this scale a degree is a plain semitone count from the root. */
private val CHROMATIC = IntArray(12) { it }

/** Bb4, the lowest note the lead of the riff reaches. */
private const val MELODY_ROOT = 70

/** Bb2, the lowest note of the bass line. */
private const val BASS_ROOT = 46

/**
 * One bar of the Megalovania riff: two pickup notes, the leap an octave up, the
 * descent A - G# - G, then the push F - D - F - G into the next bar. Four bars make the
 * phrase, and only the pickups move — they fall one chromatic step per bar.
 */
private fun megalovaniaBar(pickups: String) = "$pickups D6:2 A5:2 G#5:2 G5:2 F5 D5 F5:2 G5:2"

private val MEGALOVANIA_BARS = listOf(
    megalovaniaBar("D5 D5"),
    megalovaniaBar("C5 C5"),
    megalovaniaBar("B4 B4"),
    megalovaniaBar("Bb4 Bb4"),
).joinToString(" ")

/** Eight driving eighth notes per bar, the root walking down with the phrase. */
private fun bassBar(root: String) = "$root:2 ".repeat(8)

private val MEGALOVANIA_BASS_BARS = listOf(
    bassBar("D3"), bassBar("C3"), bassBar("B2"), bassBar("Bb2"),
).joinToString(" ")

/** The riff, played twice: eight bars of sixteenth-note steps. */
private val MEGALOVANIA_LEAD =
    chromatic(MELODY_ROOT, "$MEGALOVANIA_BARS $MEGALOVANIA_BARS")

/** The second cycle joins an octave lower, which is where the arrangement opens up. */
private val MEGALOVANIA_LEAD_LOW =
    chromatic(MELODY_ROOT - 12, ".:64 ${transposeOctaves(MEGALOVANIA_BARS, -1)}")

private val MEGALOVANIA_BASS =
    chromatic(BASS_ROOT, "$MEGALOVANIA_BASS_BARS $MEGALOVANIA_BASS_BARS")

/**
 * The two notes the harmony sits on, an octave and a half below the riff.
 *
 * Only the third and the fifth, never the root: the bass line already plays it, and a pad
 * that doubles the root makes the low end mud. The voicing follows the bass as it walks
 * down - D minor, C, B diminished, Bb - which is the descent the riff is built on.
 */
private val MEGALOVANIA_PAD_THIRD =
    chromatic(BASS_ROOT, "F3:16 E3:16 D3:16 D3:16 ".repeat(2))

private val MEGALOVANIA_PAD_FIFTH =
    chromatic(BASS_ROOT, "A3:16 G3:16 F3:16 F3:16 ".repeat(2))

/** The same four bars, once: the half-speed cue loops inside one phrase. */
private val MEGALOVANIA_SLOW_LEAD = chromatic(MELODY_ROOT, MEGALOVANIA_BARS)

/** The roots of those bars, held for a whole bar each. */
private val MEGALOVANIA_DRONE = chromatic(BASS_ROOT, "D3:16 C3:16 B2:16 Bb2:16")

/** The slow bed of the half-speed cue: the third and the fifth of each bar, alternating. */
private val LAST_BREATH_PAD =
    chromatic(BASS_ROOT, "F3:8 A3:8 E3:8 G3:8 D3:8 F3:8 D3:8 F3:8")

/**
 * The fill that turns eight bars into a phrase instead of a loop: the last bar walks down
 * from the top of the riff to the note the loop opens on, on bells, so it arrives as an
 * echo rather than as a second melody.
 */
private val MEGALOVANIA_BELL_FILL =
    chromatic(MELODY_ROOT, ".:112 Bb5:2 A5:2 G5:2 F5:2 E5:2 D5:2 C5:2 B4:2")

// ---------------------------------------------------------------------------
// "Финал": the cue of the duel with a king
// ---------------------------------------------------------------------------

/** D4, the lowest note of the finale's melody. */
private const val FINALE_MELODY_ROOT = 62

/** G1, the lowest note of the ostinato under it. */
private const val FINALE_BASS_ROOT = 31

/** Bb2, the note the held thirds of the bed are measured from. */
private const val FINALE_THIRD_ROOT = 46

/** A2, the note the held fifths are measured from. */
private const val FINALE_FIFTH_ROOT = 45

/** A3, the register of the reed that answers the melody. */
private const val FINALE_REED_ROOT = 58

/**
 * The four bars the finale turns on: D minor, Bb, G minor, A major.
 *
 * This is the oldest progression there is - a descent by thirds that ends on the dominant - and
 * the last chord is the reason it is called a finale: the third of that chord is raised by hand,
 * which is what makes it pull back to the D minor the melody opens on instead of simply ending.
 * Nothing else in the soundtrack moves anywhere, because nothing else is meant to be arrived at.
 */
private val FINALE_LEAD_BARS = listOf(
    // The statement: the triad run up, and a sigh of two notes back down.
    "D5:2 A4:2 D5:2 F5:2 A5:4 G5:2 F5:2",
    "Bb5:4 A5:2 F5:2 D5:4 F5:2 A5:2",
    "G5:2 D5:2 G5:2 Bb5:4 A5:2 G5:2 F5:2",
    // The dominant: the raised third of the chord, held, then the fall into the next cycle.
    "A5:4 E5:2 A5:2 C#6:4 B5:2 E5:2",
).joinToString(" ")

/**
 * The melody stated, then answered an octave higher: the climax is the same tune, and the
 * loop returns to the low statement, which is what keeps a twelve-second cue listenable.
 */
private val FINALE_LEAD =
    chromatic(FINALE_MELODY_ROOT, "$FINALE_LEAD_BARS ${transposeOctaves(FINALE_LEAD_BARS, 1)}")

/** The root hammered in alternating octaves, eight notes to a bar - the sound of being chased. */
private fun finaleBassBar(root: String, upper: String) = "$root:2 $upper:2 ".repeat(4)

private val FINALE_BASS_BARS = listOf(
    finaleBassBar("D2", "D3"),
    finaleBassBar("Bb1", "Bb2"),
    finaleBassBar("G1", "G2"),
    finaleBassBar("A1", "A2"),
).joinToString(" ")

private val FINALE_BASS = chromatic(FINALE_BASS_ROOT, "$FINALE_BASS_BARS $FINALE_BASS_BARS")

/** The chord held under every bar: its third, then its fifth, neither ever its root. */
private val FINALE_PAD_THIRD = chromatic(FINALE_THIRD_ROOT, "F3:16 D3:16 Bb2:16 C#3:16 ".repeat(2))
private val FINALE_PAD_FIFTH = chromatic(FINALE_FIFTH_ROOT, "A2:16 F3:16 D3:16 E3:16 ".repeat(2))

/**
 * The reed answers the melody in the first phrase and leaves the octave climax alone: two
 * voices chasing each other over the same eight bars is not a duel, it is a traffic jam.
 */
private val FINALE_REED = chromatic(
    FINALE_REED_ROOT,
    "A4:8 F4:8 " + "Bb4:8 F4:8 " + "G4:8 D4:8 " + "C#5:8 E4:8 " + ".:64",
)

/** Bells on the chord tones of the second phrase only, so the two halves differ in body. */
private val FINALE_BELL = chromatic(MELODY_ROOT, ".:64 " + "F6:8 D6:8 Bb5:8 A5:8 ".repeat(2))

// ---------------------------------------------------------------------------
// The drum grid
// ---------------------------------------------------------------------------

/**
 * How hard each character of a drum pattern is struck.
 *
 * `o` leans on the drum, `x` plays it, `c` barely touches it, and the capitals let a hat
 * ring. Four levels are enough for a part to sound played: what a player does on every bar
 * is accent the downbeat and drop the last hit, and what a machine forgets is that the
 * ghost note is quieter.
 */
internal fun drumLevel(token: Char): Pair<Float, Boolean>? = when (token) {
    'o' -> 1.35f to false
    'x' -> 1f to false
    'c' -> 0.5f to false
    'O' -> 1.35f to true
    'C' -> 0.5f to true
    else -> null
}

/** One bar of the fight: an accented downbeat, the backbeat, and a ghost on the push. */
private const val KICK_BAR = "o.......x..x...."
private const val KICK_BAR_PUSH = "o.......x..x..c."
private const val SNARE_BAR = "....x.......x..."
private const val SNARE_FILL = "....x.....x.x..."
private const val SNARE_ROLL = "....x.......xcxo"
private const val HAT_BAR = "x.x.x.o.x.x.x.o."
private const val HAT_DRIVE = "x.x.xox.x.x.xox."
private const val HAT_OPEN_END = "x.x.x.o.x.x.x.O."

// The finale's grid: the kick lands on every beat and on the push of the third, and the hat
// runs sixteenths, so the cue drives harder than the fight even where its tune is slower.
private const val FINALE_KICK_BAR = "o..xo..xo..xo..x"
private const val FINALE_KICK_FILL = "o..xo..xo.xo.x.x"
private const val FINALE_HAT_BAR = "x.x.xox.x.x.xox."
private const val FINALE_HAT_OPEN = "x.x.xox.x.x.xoO."

object MusicLibrary {

    /**
     * Megalovania. The riff carries the tune, so the lead is the loudest voice and the
     * bass only walks the roots underneath it; the second cycle adds the octave below,
     * which is where the drums open up into sixteenth-note hats.
     *
     * Over the top sit a reed doubling, a two-note pad and a bell fill. They add no new
     * material: the riff is the tune, and everything else exists to give it a room, a
     * harmony and one place where the phrase breathes before it starts again.
     */
    val MEGALOVANIA = TrackSpec(
        bpm = 120f,
        scale = CHROMATIC,
        level = 1f,
        parts = listOf(
            Part(
                timbre = Timbre.LEAD, rootMidi = MELODY_ROOT, pattern = MEGALOVANIA_LEAD,
                gain = 0.105f, staccato = 0.72f, attack = 0.012f, release = 0.14f,
                echo = 0.16f, reverb = 0.22f, pan = -0.07f,
                vibrato = 0.006f, vibRate = 5.6f, vibDelay = 0.09f, detune = 7f,
                filterOpen = 5600f, filterClose = 1500f, filterDecay = 0.12f, resonance = 0.34f,
                humanize = 0.55f,
            ),
            Part(
                timbre = Timbre.REED, rootMidi = MELODY_ROOT - 12, pattern = MEGALOVANIA_LEAD_LOW,
                gain = 0.055f, staccato = 0.6f, attack = 0.016f, release = 0.1f,
                echo = 0.12f, reverb = 0.26f, pan = 0.12f,
                vibrato = 0.004f, vibDelay = 0.12f, detune = 5f,
                filterOpen = 3000f, filterClose = 900f, humanize = 0.4f,
            ),
            Part(
                timbre = Timbre.BASS, rootMidi = BASS_ROOT, pattern = MEGALOVANIA_BASS,
                gain = 0.115f, staccato = 0.5f, attack = 0.006f, release = 0.07f,
                filterOpen = 2400f, filterClose = 380f, filterDecay = 0.09f, resonance = 0.42f,
                humanize = 0.3f, decay = 5f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = BASS_ROOT, pattern = MEGALOVANIA_PAD_THIRD,
                gain = 0.05f, staccato = 0.98f, attack = 0.09f, release = 0.5f,
                reverb = 0.45f, pan = -0.2f,
                vibrato = 0.003f, vibRate = 4.6f, vibDelay = 0.4f, detune = 9f,
                filterOpen = 1500f, filterClose = 700f, filterDecay = 0.6f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = BASS_ROOT, pattern = MEGALOVANIA_PAD_FIFTH,
                gain = 0.045f, staccato = 0.98f, attack = 0.11f, release = 0.55f,
                reverb = 0.45f, pan = 0.2f,
                vibrato = 0.003f, vibRate = 4.2f, vibDelay = 0.45f, detune = 11f,
                filterOpen = 1300f, filterClose = 620f, filterDecay = 0.6f,
            ),
            Part(
                timbre = Timbre.BELL, rootMidi = MELODY_ROOT, pattern = MEGALOVANIA_BELL_FILL,
                gain = 0.05f, staccato = 0.95f, attack = 0.004f, release = 0.5f,
                echo = 0.3f, reverb = 0.5f, pan = 0.1f, humanize = 0.4f,
            ),
        ),
        drums = Drums(
            kick = KICK_BAR.repeat(4) + KICK_BAR_PUSH.repeat(4),
            snare = SNARE_BAR.repeat(6) + SNARE_FILL + SNARE_ROLL,
            hat = HAT_BAR.repeat(4) + HAT_DRIVE.repeat(3) + HAT_OPEN_END,
        ),
    )

    /**
     * "Финал" - the cue of the duel with a king, and the only original tune in the game that
     * replaces Megalovania rather than colouring it. The fight theme is about the player
     * arriving; this one is about being answered, so it is built the opposite way: a slow
     * descent by thirds in place of the riff's chromatic climb, a hammered ostinato in place of
     * a walking bass, and a dominant that pulls the loop back into the minor rather than
     * resolving out of it.
     *
     * Twelve seconds rather than sixteen, and louder than the fight but not near the last
     * breath: the king is the hardest thing in the run, and a cracked soul is still worse.
     */
    val FINALE = TrackSpec(
        bpm = 150f,
        scale = CHROMATIC,
        level = 1.2f,
        parts = listOf(
            Part(
                timbre = Timbre.LEAD, rootMidi = FINALE_MELODY_ROOT, pattern = FINALE_LEAD,
                gain = 0.095f, staccato = 0.8f, attack = 0.014f, release = 0.18f,
                echo = 0.2f, reverb = 0.32f, pan = -0.06f,
                vibrato = 0.008f, vibRate = 5.2f, vibDelay = 0.12f, detune = 8f,
                filterOpen = 6000f, filterClose = 1500f, filterDecay = 0.16f, resonance = 0.32f,
                humanize = 0.55f,
            ),
            Part(
                timbre = Timbre.REED, rootMidi = FINALE_REED_ROOT, pattern = FINALE_REED,
                gain = 0.05f, staccato = 0.94f, attack = 0.03f, release = 0.3f,
                echo = 0.12f, reverb = 0.4f, pan = 0.16f,
                vibrato = 0.005f, vibDelay = 0.3f, detune = 6f,
                filterOpen = 2600f, filterClose = 800f, filterDecay = 0.4f,
                humanize = 0.45f,
            ),
            Part(
                timbre = Timbre.BASS, rootMidi = FINALE_BASS_ROOT, pattern = FINALE_BASS,
                gain = 0.11f, staccato = 0.45f, attack = 0.006f, release = 0.06f,
                filterOpen = 2200f, filterClose = 340f, filterDecay = 0.08f, resonance = 0.45f,
                humanize = 0.3f, decay = 5f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = FINALE_THIRD_ROOT, pattern = FINALE_PAD_THIRD,
                gain = 0.05f, staccato = 0.99f, attack = 0.12f, release = 0.6f,
                reverb = 0.5f, pan = -0.22f,
                vibrato = 0.003f, vibRate = 4.4f, vibDelay = 0.45f, detune = 10f,
                filterOpen = 1400f, filterClose = 650f, filterDecay = 0.7f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = FINALE_FIFTH_ROOT, pattern = FINALE_PAD_FIFTH,
                gain = 0.045f, staccato = 0.99f, attack = 0.14f, release = 0.65f,
                reverb = 0.5f, pan = 0.22f,
                vibrato = 0.003f, vibRate = 4f, vibDelay = 0.5f, detune = 12f,
                filterOpen = 1200f, filterClose = 580f, filterDecay = 0.7f,
            ),
            Part(
                timbre = Timbre.BELL, rootMidi = MELODY_ROOT, pattern = FINALE_BELL,
                gain = 0.055f, staccato = 0.95f, attack = 0.003f, release = 0.6f,
                echo = 0.32f, reverb = 0.55f, pan = 0.08f, humanize = 0.45f, decay = 1.5f,
            ),
        ),
        drums = Drums(
            kick = FINALE_KICK_BAR.repeat(7) + FINALE_KICK_FILL,
            snare = SNARE_BAR.repeat(7) + SNARE_FILL,
            hat = FINALE_HAT_BAR.repeat(7) + FINALE_HAT_OPEN,
        ),
    )

    /**
     * The menu plays the same tune a little quieter: the game is a joke about this song,
     * so the screen the player lands on already says it.
     */
    val TITLE = MEGALOVANIA.copy(level = 0.8f)

    /**
     * "The last breath": the same riff at half speed, taken apart until only a music box,
     * a drone on the roots, a slow bed and a heartbeat are left. Still Megalovania, but the
     * moment the soul cracks the arrangement turns against the player.
     *
     * It is also the loudest cue in the game. One hit stands between Sans and the end of
     * the run, and the soundtrack has to say so over every effect on the board.
     */
    val LAST_BREATH = TrackSpec(
        bpm = 60f,
        scale = CHROMATIC,
        level = 1.45f,
        parts = listOf(
            Part(
                timbre = Timbre.BELL, rootMidi = MELODY_ROOT, pattern = MEGALOVANIA_SLOW_LEAD,
                gain = 0.13f, staccato = 1.6f, attack = 0.003f, release = 0.9f,
                echo = 0.4f, reverb = 0.55f, pan = -0.05f, humanize = 0.5f, decay = 1.4f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = BASS_ROOT, pattern = MEGALOVANIA_DRONE,
                gain = 0.16f, staccato = 1f, attack = 0.14f, release = 0.8f,
                reverb = 0.5f, detune = 12f,
                filterOpen = 1100f, filterClose = 420f, filterDecay = 1.2f,
            ),
            Part(
                timbre = Timbre.WIND, rootMidi = BASS_ROOT, pattern = LAST_BREATH_PAD,
                gain = 0.055f, staccato = 0.95f, attack = 0.12f, release = 0.7f,
                reverb = 0.6f, pan = 0.25f, breath = 0.05f,
                vibrato = 0.005f, vibRate = 4.4f, vibDelay = 0.5f,
                filterOpen = 1800f, filterClose = 700f, filterDecay = 0.9f,
            ),
        ),
        drums = Drums(kick = "o..c....x...c...".repeat(4)),
    )

    /** Defeat: descending, sparse, almost silent. */
    val GAME_OVER = TrackSpec(
        bpm = 66f,
        scale = MINOR,
        level = 0.8f,
        parts = listOf(
            // A lament in three falls: the same shape over and over, each one lower.
            Part(
                timbre = Timbre.WIND, rootMidi = 45,
                pattern = "0_______4_______" + "3_______2_______" + "1_______0_______",
                gain = 0.13f, staccato = 0.98f, attack = 0.09f, release = 0.7f,
                reverb = 0.55f, echo = 0.2f, breath = 0.06f,
                vibrato = 0.008f, vibRate = 4.8f, vibDelay = 0.35f,
                filterOpen = 1600f, filterClose = 600f, filterDecay = 0.8f, humanize = 0.5f,
            ),
            Part(
                timbre = Timbre.BELL, rootMidi = 69,
                pattern = "4...3...2...1..." + "0...2...4...5..." + "3...2...1...0...",
                gain = 0.075f, staccato = 1.2f, attack = 0.003f, release = 0.6f,
                echo = 0.35f, reverb = 0.6f, pan = 0.18f, humanize = 0.6f, decay = 1.6f,
            ),
            Part(
                timbre = Timbre.PAD, rootMidi = 45,
                pattern = "0_______4_______".repeat(3),
                gain = 0.06f, staccato = 0.98f, attack = 0.2f, release = 1f,
                reverb = 0.7f, detune = 14f,
                filterOpen = 900f, filterClose = 350f, filterDecay = 1.4f,
            ),
        ),
    )

    /** Victory: short, bright fanfare. */
    val VICTORY = TrackSpec(
        bpm = 128f,
        scale = MAJOR_PENTATONIC,
        level = 0.95f,
        parts = listOf(
            Part(
                timbre = Timbre.PLUCK, rootMidi = 45,
                pattern = "0.0.0.0.4.4.2.2." + "0.0.0.0.4.4.7.7.",
                gain = 0.11f, staccato = 0.6f, attack = 0.005f, release = 0.09f,
                filterOpen = 3200f, filterClose = 500f, filterDecay = 0.1f, resonance = 0.4f,
                humanize = 0.4f, decay = 5f,
            ),
            Part(
                timbre = Timbre.LEAD, rootMidi = 69,
                pattern = "0.2.4.5.4.2.0..." + "4.5.7.8.7.5.4...",
                gain = 0.1f, staccato = 0.9f, attack = 0.012f, release = 0.16f,
                echo = 0.25f, reverb = 0.35f, pan = -0.08f,
                vibrato = 0.007f, vibDelay = 0.1f, detune = 6f, humanize = 0.5f,
            ),
            Part(
                // The fanfare stated twice: the bells an octave above the lead in the first
                // bar, the lead alone in the second, which is the oldest arrangement trick
                // there is and the reason a victory jingle sounds like more than one player.
                timbre = Timbre.BELL, rootMidi = 81,
                pattern = "0.2.4.5.4.2.0..." + "................",
                gain = 0.06f, staccato = 0.9f, attack = 0.003f, release = 0.5f,
                echo = 0.3f, reverb = 0.55f, pan = 0.2f, humanize = 0.5f,
            ),
        ),
        drums = Drums(
            kick = "o...x...o...x..." + "o...x...o...x.c.",
            snare = "....x.......x..." + "....x.....x.x.co",
            hat = "x.x.x.x.x.x.x.x." + "x.x.xox.x.x.xoO.",
        ),
    )
}

// ---------------------------------------------------------------------------
// Parsing
// ---------------------------------------------------------------------------

/** A scheduled note of a part, ready to spawn a synth voice. */
data class NoteEvent(val step: Int, val freq: Float, val duration: Float, val gain: Float)

class ParsedPart(
    val timbre: Timbre,
    val events: List<NoteEvent>,
    val echo: Float,
    val staccato: Float,
    val attack: Float,
    val release: Float,
    val reverb: Float,
    val pan: Float,
    val vibrato: Float,
    val vibRate: Float,
    val vibDelay: Float,
    val detune: Float,
    val filterOpen: Float,
    val filterClose: Float,
    val filterDecay: Float,
    val resonance: Float,
    val humanize: Float,
    val breath: Float,
    val decay: Float,
)

class ParsedTrack(
    val steps: Int,
    val stepSeconds: Float,
    val parts: List<ParsedPart>,
    val kicks: List<DrumHit>,
    val snares: List<DrumHit>,
    val hats: List<DrumHit>,
    val level: Float,
)

private fun degreeToMidi(root: Int, scale: IntArray, degree: Int): Int {
    val size = scale.size
    val octave = Math.floorDiv(degree, size)
    val index = Math.floorMod(degree, size)
    return root + scale[index] + 12 * octave
}

internal fun midiToFreq(midi: Int): Float =
    440f * 2f.pow((midi - 69) / 12f)

/** Converts the text patterns into scheduled events once, at load time. */
fun TrackSpec.parse(): ParsedTrack {
    val total = steps
    val stepSeconds = 60f / bpm / 4f // 16th notes
    val parsed = ArrayList<ParsedPart>(parts.size)

    for (part in parts) {
        val events = ArrayList<NoteEvent>(32)
        var step = 0
        while (step < part.pattern.length) {
            val token = part.pattern[step]
            if (token == '.' || token == '_') {
                step++
                continue
            }
            val degree = tokenToDegree(token) ?: run { step++; continue }
            // Count how long the note is held ('_' extends the previous one).
            var length = 1
            while (step + length < part.pattern.length && part.pattern[step + length] == '_') length++
            val midi = degreeToMidi(part.rootMidi, scale, degree)
            events.add(
                NoteEvent(
                    step = step % total,
                    freq = midiToFreq(midi),
                    duration = length * stepSeconds * part.staccato,
                    gain = part.gain,
                )
            )
            step += length
        }
        parsed.add(
            ParsedPart(
                timbre = part.timbre,
                events = events,
                echo = part.echo,
                staccato = part.staccato,
                attack = part.attack,
                release = part.release,
                reverb = part.reverb,
                pan = part.pan,
                vibrato = part.vibrato,
                vibRate = part.vibRate,
                vibDelay = part.vibDelay,
                detune = part.detune,
                filterOpen = part.filterOpen,
                filterClose = part.filterClose,
                filterDecay = part.filterDecay,
                resonance = part.resonance,
                humanize = part.humanize,
                breath = part.breath,
                decay = part.decay,
            )
        )
    }

    return ParsedTrack(
        steps = total,
        stepSeconds = stepSeconds,
        parts = parsed,
        kicks = drumHits(drums.kick, total),
        snares = drumHits(drums.snare, total),
        hats = drumHits(drums.hat, total),
        level = level,
    )
}

/** Reads one drum pattern into hits with their dynamics, wrapped into the loop. */
private fun drumHits(pattern: String, total: Int): List<DrumHit> {
    if (pattern.isEmpty()) return emptyList()
    val hits = ArrayList<DrumHit>(pattern.length / 4)
    for (index in pattern.indices) {
        val (level, open) = drumLevel(pattern[index]) ?: continue
        hits.add(DrumHit(step = index % total, level = level, open = open))
    }
    return hits
}

private fun tokenToDegree(token: Char): Int? = when (token) {
    in '0'..'9' -> token - '0'
    in 'a'..'z' -> 10 + (token - 'a')
    else -> null
}

/** D4 is 62: the octave number counts from the C below middle C, as every synth does. */
private fun noteNameToMidi(name: String): Int {
    // A lookup table would be a top-level property, and the transcriptions above are
    // initialized before it — a when() has no order to get wrong.
    val letter = when (name.firstOrNull()?.uppercaseChar()) {
        'C' -> 0
        'D' -> 2
        'E' -> 4
        'F' -> 5
        'G' -> 7
        'A' -> 9
        'B' -> 11
        else -> throw IllegalArgumentException("not a note name: '$name'")
    }
    var index = 1
    while (index < name.length && (name[index] == '#' || name[index] == 'b')) index++
    val accidentals = name.substring(1, index)
        .sumOf { if (it == '#') 1 else -1 }
    val octave = name.substring(index).toIntOrNull()
        ?: throw IllegalArgumentException("no octave in note name '$name'")
    return 12 * (octave + 1) + letter + accidentals
}

/**
 * Compiles a transcription written in note names into the one-character-per-step grid
 * [parse] reads. Tokens are separated by spaces, ":K" holds a note or a rest for K steps,
 * "." is a rest:
 *
 *   chromatic(70, "D5 D5 D6:2 A5:2 .:4")
 *
 * [rootMidi] is the note degree 0 resolves to, so it has to sit at or below the lowest
 * note of the source; a grid step can only carry 0..35 semitones.
 */
private fun chromatic(rootMidi: Int, source: String): String {
    val grid = StringBuilder()
    for (token in source.split(' ')) {
        if (token.isEmpty()) continue
        val name = token.substringBefore(':')
        val length = token.substringAfter(':', "1").toIntOrNull()
            ?: throw IllegalArgumentException("bad length in token '$token'")
        if (name == ".") {
            repeat(length) { grid.append('.') }
            continue
        }
        val degree = noteNameToMidi(name) - rootMidi
        require(degree in 0..35) { "'$name' is $degree semitones from the root; a step holds 0..35" }
        grid.append(if (degree < 10) '0' + degree else 'a' + (degree - 10))
        repeat(length - 1) { grid.append('_') }
    }
    return grid.toString()
}

/** Shifts every note name of a transcription by whole octaves, rests aside. */
private fun transposeOctaves(source: String, octaves: Int): String =
    source.split(' ').joinToString(" ") { token ->
        val name = token.substringBefore(':')
        if (name.isEmpty() || name == ".") return@joinToString token
        val shifted = name.dropLast(1) + (name.last().digitToInt() + octaves)
        if (token.contains(':')) "$shifted:${token.substringAfter(':')}" else shifted
    }
