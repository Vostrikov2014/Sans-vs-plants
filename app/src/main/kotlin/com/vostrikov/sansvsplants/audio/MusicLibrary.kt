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

/** Oscillator families available to the synth. */
enum class Wave { SQUARE, PULSE25, TRI, SAW, SINE, NOISE }

/**
 * One sequenced part.
 *
 * @param rootMidi midi note the degree 0 resolves to
 * @param pattern  one character per step
 * @param gain     mix level of the part
 * @param detune   cents of random-ish spread applied as a second oscillator
 */
data class Part(
    val wave: Wave,
    val rootMidi: Int,
    val pattern: String,
    val gain: Float,
    val staccato: Float = 0.85f,
    val echo: Float = 0f,
    val attack: Float = 0.004f,
    val release: Float = 0.08f,
)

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

/** The same four bars, once: the half-speed cue loops inside one phrase. */
private val MEGALOVANIA_SLOW_LEAD = chromatic(MELODY_ROOT, MEGALOVANIA_BARS)

/** The roots of those bars, held for a whole bar each. */
private val MEGALOVANIA_DRONE = chromatic(BASS_ROOT, "D3:16 C3:16 B2:16 Bb2:16")

object MusicLibrary {

    /**
     * Megalovania. The riff carries the tune, so the lead is the loudest voice and the
     * bass only walks the roots underneath it; the second cycle adds the octave below,
     * which is where the drums open up into sixteenth-note hats.
     */
    val MEGALOVANIA = TrackSpec(
        bpm = 120f,
        scale = CHROMATIC,
        level = 1f,
        parts = listOf(
            Part(Wave.SQUARE, MELODY_ROOT, MEGALOVANIA_LEAD, 0.115f, staccato = 0.7f, echo = 0.2f),
            Part(Wave.TRI, MELODY_ROOT - 12, MEGALOVANIA_LEAD_LOW, 0.07f, staccato = 0.6f, echo = 0.15f),
            Part(Wave.SAW, BASS_ROOT, MEGALOVANIA_BASS, 0.125f, staccato = 0.5f),
        ),
        drums = Drums(
            kick = "x.......x..x....".repeat(4) + "x.......x..x..x.".repeat(4),
            snare = "....x.......x...".repeat(8),
            hat = "x.x.x.x.x.x.x.x.".repeat(4) + "x.xx.x.x.xx.x.x.".repeat(4),
        ),
    )

    /**
     * The menu plays the same tune a little quieter: the game is a joke about this song,
     * so the screen the player lands on already says it.
     */
    val TITLE = MEGALOVANIA.copy(level = 0.8f)

    /**
     * "The last breath": the same riff at half speed, taken apart until only a music-box
     * lead, a drone on the roots and a heartbeat are left. Still Megalovania, but the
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
            Part(Wave.SINE, MELODY_ROOT, MEGALOVANIA_SLOW_LEAD, 0.15f, staccato = 1.6f, echo = 0.45f),
            Part(Wave.TRI, BASS_ROOT, MEGALOVANIA_DRONE, 0.19f, staccato = 1f, release = 0.6f),
        ),
        drums = Drums(kick = "x..x....x...x...".repeat(4)),
    )

    /** Defeat: descending, sparse, almost silent. */
    val GAME_OVER = TrackSpec(
        bpm = 66f,
        scale = MINOR,
        level = 0.8f,
        parts = listOf(
            Part(Wave.TRI, 45, "0_______" + "6_______", 0.16f, staccato = 1f, release = 0.6f),
            Part(Wave.SQUARE, 69, "4...3...2...1..." + "0.......", 0.09f, staccato = 1.6f, echo = 0.4f),
        ),
    )

    /** Victory: short, bright fanfare. */
    val VICTORY = TrackSpec(
        bpm = 128f,
        scale = MAJOR_PENTATONIC,
        level = 0.95f,
        parts = listOf(
            Part(Wave.SAW, 45, "0.0.0.0.4.4.2.2." + "0.0.0.0.4.4.7.7.", 0.15f, staccato = 0.6f),
            Part(Wave.SQUARE, 69, "0.2.4.5.4.2.0..." + "4.5.7.8.7.5.4...", 0.12f, staccato = 0.9f, echo = 0.3f),
        ),
        drums = Drums(
            kick = "x...x...x...x..." + "x...x...x...x...",
            snare = "....x.......x..." + "....x......ox.o.",
            hat = "x.x.x.x.x.x.x.x." + "x.x.x.x.x.x.x.x.",
        ),
    )
}

// ---------------------------------------------------------------------------
// Parsing
// ---------------------------------------------------------------------------

/** A scheduled note of a part, ready to spawn a synth voice. */
data class NoteEvent(val step: Int, val freq: Float, val duration: Float, val gain: Float)

class ParsedPart(val wave: Wave, val events: List<NoteEvent>, val echo: Float, val staccato: Float,
                 val attack: Float, val release: Float)

class ParsedTrack(
    val steps: Int,
    val stepSeconds: Float,
    val parts: List<ParsedPart>,
    val kicks: IntArray,
    val snares: IntArray,
    val hats: IntArray,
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
        parsed.add(ParsedPart(part.wave, events, part.echo, part.staccato, part.attack, part.release))
    }

    return ParsedTrack(
        steps = total,
        stepSeconds = stepSeconds,
        parts = parsed,
        kicks = stepsWithHits(drums.kick),
        snares = stepsWithHits(drums.snare),
        hats = stepsWithHits(drums.hat),
        level = level,
    )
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

private fun stepsWithHits(pattern: String): IntArray {
    if (pattern.isEmpty()) return IntArray(0)
    val hits = ArrayList<Int>(pattern.length / 4)
    for (i in pattern.indices) {
        val c = pattern[i]
        if (c == 'x' || c == 'o') hits.add(i)
    }
    return hits.toIntArray()
}

/** Convenience for [parse]: hats live in the same struct as the other drums. */
private fun Drums.hats(): String = hat

/** Standard equal-temperament helper used by the sound effects too. */
internal fun hzToRadPerSample(freq: Float, sampleRate: Int): Float = 2f * 3.1415927f * freq / sampleRate
