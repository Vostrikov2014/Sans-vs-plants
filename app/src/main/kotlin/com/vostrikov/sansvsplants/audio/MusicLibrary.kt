package com.vostrikov.sansvsplants.audio

import kotlin.math.pow

/**
 * Soundtrack data.
 *
 * All five tracks are original compositions written for this game; nothing here
 * is a transcription of an existing song. Patterns are declared as text, one
 * character per 16th-note step:
 *
 *   '.'  rest
 *   '_'  hold the previous note for one more step
 *   0-9  index into the track scale (10 and up wrap into the next octave)
 *
 * That keeps a whole song readable in a few lines and makes it easy to retune.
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

private val MINOR_PENTATONIC = intArrayOf(0, 3, 5, 7, 10)
private val NATURAL_MINOR = intArrayOf(0, 2, 3, 5, 7, 8, 10)
private val MAJOR_PENTATONIC = intArrayOf(0, 2, 4, 7, 9)
private val MINOR = NATURAL_MINOR

object MusicLibrary {

    /** Menu: calm, snowy, wide. */
    val TITLE = TrackSpec(
        bpm = 78f,
        scale = MAJOR_PENTATONIC,
        level = 0.85f,
        parts = listOf(
            Part(Wave.TRI, 45, "0_______4_______3_______2_______", 0.16f, staccato = 1f, release = 0.4f),
            Part(Wave.SINE, 57, "0.2.4.2.4.2.0.2.", 0.13f, staccato = 0.7f, echo = 0.25f),
            Part(Wave.TRI, 69, "....7...5...4.......2...4...5...", 0.10f, staccato = 1.4f, echo = 0.35f),
        ),
    )

    /** The fight: driving, syncopated, 16th-note arpeggio. */
    val BATTLE = TrackSpec(
        bpm = 152f,
        scale = MINOR_PENTATONIC,
        level = 1f,
        parts = listOf(
            Part(
                wave = Wave.SAW,
                rootMidi = 45,
                pattern = "0.0.0.0.3.0.0.0.5.0.0.0.3.0.2.0.",
                gain = 0.17f,
                staccato = 0.6f,
            ),
            Part(
                wave = Wave.PULSE25,
                rootMidi = 57,
                pattern = "0242.242" + "1341.131" + "0242.242" + "4321.123",
                gain = 0.075f,
                staccato = 0.5f,
                echo = 0.18f,
            ),
            Part(
                wave = Wave.SQUARE,
                rootMidi = 69,
                pattern = "6...6.5." + "4...2.4." + "5...4.2." + "0...0...",
                gain = 0.115f,
                staccato = 1.2f,
                echo = 0.3f,
            ),
        ),
        drums = Drums(
            kick = "x.......x......." + "x.......x.......",
            snare = "....x.......x..." + "....x.......x...",
            hat = "x.x.x.x." + "x.x.x.x." + "x.x.x.x." + "x.x.x.x.",
        ),
    )

    /**
     * "The last breath": it takes over the moment the first hit lands. Bleak
     * drone, slow heartbeat, a lead that keeps reaching upward.
     */
    val LAST_BREATH = TrackSpec(
        bpm = 96f,
        scale = MINOR,
        level = 1f,
        parts = listOf(
            Part(Wave.TRI, 45, "0_______" + "5_______" + "3_______" + "4_______", 0.18f, staccato = 1f, release = 0.5f),
            Part(Wave.SINE, 57, "0...2...4...2...", 0.10f, staccato = 1.6f, echo = 0.4f),
            Part(Wave.SQUARE, 69, "....6...5...3..." + "....4...5...6...", 0.095f, staccato = 1.5f, echo = 0.45f),
            Part(Wave.PULSE25, 62, "3...3...4...5...", 0.05f, staccato = 0.9f, echo = 0.2f),
        ),
        drums = Drums(
            kick = "x..x....x..x...." + "x..x....x..x....",
            snare = "........o......." + "........o.......",
            hat = "............x.x." + "............x.x.",
        ),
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
    in 'a'..'f' -> 10 + (token - 'a')
    else -> null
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
