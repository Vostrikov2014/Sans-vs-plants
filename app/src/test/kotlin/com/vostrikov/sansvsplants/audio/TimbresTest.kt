package com.vostrikov.sansvsplants.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/**
 * The measurements behind the claim that these timbres are less digital.
 *
 * Whether a waveform sounds like a buzzer or like an instrument is not a matter of taste: it
 * is how much energy sits in its upper partials, how sharp the edge of its cycle is, and
 * whether anything in it survives the sampling rate at all. All three are numbers, so they
 * are pinned here instead of being left to an ear that is not in the build server.
 */
class TimbresTest {

    private val rate = 44100
    private val tableTimbres = listOf(
        Timbre.LEAD, Timbre.PAD, Timbre.PLUCK, Timbre.BASS, Timbre.WIND, Timbre.REED,
    )

    /** D5, the note the riff spends most of its time in. */
    private val testFreq = midiToFreq(74)

    /**
     * Amplitude of harmonic [n] of one cycle.
     *
     * A table holds exactly one period, so bin [n] of its spectrum is harmonic [n] and a
     * plain Goertzel turn is enough — no window, no leakage, no FFT to explain.
     */
    private fun partial(table: FloatArray, n: Int): Double {
        var re = 0.0
        var im = 0.0
        for (i in table.indices) {
            val angle = 2.0 * PI * n * i / table.size
            re += table[i] * cos(angle)
            im -= table[i] * sin(angle)
        }
        return 2.0 * hypot(re, im) / table.size
    }

    /** Energy of the partials above 4 kHz against the energy of the whole note. */
    private fun harshness(timbre: Timbre, f0: Float): Double {
        val limit = harmonicCount(timbre, f0, rate)
        var top = 0.0
        var all = 0.0
        for (n in 1..limit) {
            val power = harmonicAmplitude(timbre, n).toDouble().let { it * it }
            all += power
            if (n * f0 > 4000.0) top += power
        }
        return top / all
    }

    private fun dbRatio(ratio: Double) = 10.0 * ln(ratio) / ln(10.0)

    @Test
    @DisplayName("no part of the palette is a square wave wearing a costume")
    fun thirdPartialIsQuiet() {
        // A square and a saw both put a third of the fundamental into harmonic 3 (0.333 and
        // 0.5 before normalisation). Every table here is well under 0.2, which is what leaves
        // room for the ear to hear a pitch instead of a buzz.
        for (timbre in tableTimbres) {
            val table = buildWaveTable(timbre, testFreq, rate)
            val fundamental = partial(table, 1)
            assertTrue(fundamental > 0.0, "$timbre has no fundamental to measure against")
            val ratio = partial(table, 3) / fundamental
            assertTrue(ratio < 0.2, "$timbre puts ${"%.3f".format(ratio)} of the fundamental in harmonic 3")
        }
    }

    @Test
    @DisplayName("the top end of a note falls away faster than a saw's 1/n")
    fun spectrumIsTilted() {
        // A saw at the same pitch keeps a tenth of the fundamental at harmonic 10 and a
        // square keeps a third of that again; the lead is meant to be quieter still.
        val saw = 1.0 / 10.0
        val lead = harmonicAmplitude(Timbre.LEAD, 10) / harmonicAmplitude(Timbre.LEAD, 1)
        assertTrue(lead < saw * 0.4, "the tenth partial of the lead is $lead, a saw's is $saw")
        val pad = harmonicAmplitude(Timbre.PAD, 6) / harmonicAmplitude(Timbre.PAD, 1)
        assertTrue(pad < 0.02, "the bed has to stay out of the riff's way, got $pad")
        assertTrue(harmonicAmplitude(Timbre.REED, 2) == 0f, "a reed has no even partials")
        assertTrue(harmonicAmplitude(Timbre.WIND, 4) == 0f, "a flute is nearly only its fundamental")
    }

    @Test
    @DisplayName("a note carries at least eight dB less fizz above 4 kHz than a saw would")
    fun lessHarshnessThanASaw() {
        // The reference is a raw saw of the same band limit: 1/n over the same 48 partials.
        val sawPower = (1..48).sumOf { n -> (1.0 / n).let { it * it } }
        val sawAbove = (1..48).sumOf { n ->
            if (n * testFreq > 4000.0) (1.0 / n).let { it * it } else 0.0
        }
        val sawRatio = sawAbove / sawPower
        for (timbre in tableTimbres) {
            val saving = dbRatio(sawRatio / harshness(timbre, testFreq))
            assertTrue(saving > 8.0, "$timbre saves only ${"%.1f".format(saving)} dB against a saw")
        }
    }

    @Test
    @DisplayName("one cycle has no edge: the biggest step is a fraction of a raw saw's jump")
    fun cycleIsContinuous() {
        for (timbre in tableTimbres) {
            val table = buildWaveTable(timbre, testFreq, rate)
            var maxStep = 0f
            for (i in table.indices) {
                val step = abs(table[i] - table[(i + 1) % table.size])
                if (step > maxStep) maxStep = step
            }
            // A naive saw of the same peak moves 2.0 in one sample; that single step is the
            // broadband fizz, and none of these tables may come close to it.
            assertTrue(maxStep < 0.15f, "$timbre steps $maxStep between neighbours")
        }
    }

    @Test
    @DisplayName("a table is one cycle, normalised, and reads the same at both ends")
    fun tableIsNormalisedAndPeriodic() {
        for (timbre in tableTimbres) {
            val table = buildWaveTable(timbre, testFreq, rate)
            var peak = 0f
            for (value in table) peak = max(peak, abs(value))
            assertEquals(1f, peak, 0.002f, "$timbre should peak at exactly one")
            assertEquals(
                readWaveTable(table, 0.37f),
                readWaveTable(table, 1.37f),
                1e-4f, "$timbre is not periodic across the wrap",
            )
            // The two samples either side of the seam are neighbours, not an edge.
            assertEquals(
                readWaveTable(table, 0.999999f),
                readWaveTable(table, -0.000001f),
                0.01f, "$timbre jumps at the point where the cycle restarts",
            )
        }
    }

    @Test
    @DisplayName("nothing is generated that the sample rate cannot carry")
    fun bandLimitedToNyquist() {
        for (timbre in tableTimbres) {
            for (f0 in floatArrayOf(55f, 440f, 2000f, 6000f, 12000f)) {
                val count = harmonicCount(timbre, f0, rate)
                assertTrue(count in 1..48, "$timbre at $f0 asked for $count harmonics")
                assertTrue(count * f0 <= rate * 0.5f, "$timbre at $f0 would fold back")
            }
        }
        // A note that high is a sine, because a second partial would already be gone.
        assertEquals(1, harmonicCount(Timbre.LEAD, 12000f, rate))
    }

    @Test
    @DisplayName("reading between the samples does not overshoot the cycle")
    fun tableReadStaysInside() {
        val table = buildWaveTable(Timbre.LEAD, testFreq, rate)
        var steps = 0
        while (steps < 4096) {
            val phase = steps / 4096f
            val value = readWaveTable(table, phase)
            assertTrue(abs(value) <= 1.02f, "cubic read overshot to $value at phase $phase")
            steps++
        }
    }

    @Test
    @DisplayName("the sine lookup is a sine, in either direction and past the wrap")
    fun sinesAreSines() {
        assertEquals(0f, Sines.at(0f), 0.001f)
        assertEquals(1f, Sines.at(0.25f), 0.002f)
        assertEquals(0f, Sines.at(0.5f), 0.001f)
        assertEquals(-1f, Sines.at(0.75f), 0.002f)
        assertEquals(-1f, Sines.at(-0.25f), 0.002f, "a negative phase is still a phase")
        assertEquals(1f, Sines.at(1.25f), 0.002f, "and so is a phase past the cycle")
        assertEquals(0.707f, Sines.at(0.125f), 0.004f)
    }

    @Test
    @DisplayName("a bell is a struck body, not a waveform")
    fun bellIsInharmonic() {
        val bell = PartialSet.BELL
        assertTrue(
            bell.ratios.any { abs(it - it.toInt()) > 0.05f },
            "a bell whose partials are whole multiples is a flute",
        )
        assertTrue(
            bell.decays.toList().zipWithNext().all { (a, b) -> b > a },
            "the top of a struck thing dies first",
        )
        assertEquals(bell.amps.sum(), bell.ampSum, 0.0001f)
        assertSame(bell, PartialSet.forTimbre(Timbre.BELL))
        assertNull(PartialSet.forTimbre(Timbre.LEAD), "the lead is a table, it has no partial set")
    }

    @Test
    @DisplayName("every instrument in the palette decays like itself")
    fun envelopesDiffer() {
        val shapes = Timbre.entries.map { it to timbreEnvelope(it) }
        assertEquals(
            shapes.size, shapes.map { it.second }.distinct().size,
            "two timbres sharing an envelope are the same note in different clothes",
        )
        for ((_, pair) in shapes) {
            val (sustain, decay) = pair
            assertTrue(sustain in 0f..1f, "a sustain of $sustain is not a level")
            assertTrue(decay > 0f, "a note that does not decay is a tone generator")
        }
        val pluck = timbreEnvelope(Timbre.PLUCK)
        val pad = timbreEnvelope(Timbre.PAD)
        val lead = timbreEnvelope(Timbre.LEAD)
        assertTrue(pluck.second > pad.second, "a plucked string must die while the bed holds")
        assertTrue(pluck.first < pad.first, "and it must be nearly gone by the end")
        assertTrue(lead.first > pluck.first, "a sung note is still sounding when it is let go")
    }

    @Test
    @DisplayName("no timbre is left without a spectrum")
    fun paletteIsComplete() {
        for (timbre in tableTimbres) {
            val table = buildWaveTable(timbre, 220f, rate)
            assertTrue(partial(table, 1) > 0.5, "$timbre built an empty cycle")
            assertNotEquals(0f, harmonicAmplitude(timbre, 1))
        }
        assertEquals(0f, harmonicAmplitude(Timbre.BELL, 1), "a bell never goes through the table")
    }
}
