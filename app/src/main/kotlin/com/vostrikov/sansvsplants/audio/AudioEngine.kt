package com.vostrikov.sansvsplants.audio

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.AudioDevice
import com.badlogic.gdx.math.MathUtils
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin

/**
 * A small software synthesiser that streams the entire soundtrack and every
 * sound effect. The project ships no audio files: music comes from the patterns
 * in [MusicLibrary] (Megalovania plus the original cues around it) and effects
 * are shaped from oscillators and noise. Streaming gives two things a game like
 * this needs — the "last breath" theme can cut in on the exact frame the hit
 * lands, and there is zero loading time.
 *
 * Threading: one dedicated audio thread owns the sequencer and the voice pool.
 * The render thread only appends commands to a concurrent queue, so nothing is
 * ever locked while samples are produced.
 *
 * Signal chain, in the order a block is built:
 *   1. [renderMusic] schedules the notes of the cue, scaled by its level;
 *   2. [renderVoices] mixes every voice, band-limited at the oscillator (see
 *      [bandLimitedPulse]) and filtered per voice;
 *   3. [applyEcho] folds in the delay bus, damped on each repeat;
 *   4. [applyDuck] pulls the whole block down for a beat after a hit;
 *   5. [shapeBlock] trims the bus, blocks its DC and saturates the peaks, so a
 *      busy frame gets compressed rather than chopped into clicks.
 */
class AudioEngine {

    enum class Track { NONE, TITLE, BATTLE, LAST_BREATH, GAME_OVER, VICTORY }

    /** One-shot sounds; each is expanded into voices in [playEffect]. */
    enum class Sfx {
        BONE_SWING, BONE_THROW, BONE_CATCH, BONE_HIT, BONE_HIT_CRIT, BLASTER_SUMMON, BLASTER_FIRE,
        MODE_ENTER, MODE_EXIT, ENEMY_HURT, ENEMY_DIE, BULLET_DESTROY, PLAYER_HURT,
        LAST_BREATH_STING, DEATH, WAVE_CLEAR, UI_ARPEGGIO, UI_MOVE, UI_SELECT, UI_BACK,
        HEARTBEAT, HEARTBEAT_ECHO, VINE_SWEEP,
    }

    private val sampleRate = 44100
    private val blockSize = 512
    private val secondsPerBlock = blockSize.toFloat() / sampleRate

    private var device: AudioDevice? = null
    private var thread: Thread? = null

    @Volatile
    var musicVolume = 1f

    @Volatile
    var sfxVolume = 1f

    @Volatile
    private var running = false

    @Volatile
    private var requestedTrack = Track.NONE

    private val pendingEffects = java.util.concurrent.ConcurrentLinkedQueue<DeferredEffect>()

    /** Time-ordered one-shots so arpeggios and heartbeats can be staggered. */
    private class DeferredEffect(val sfx: Sfx, val variation: Float, var delay: Float)

    /**
     * 48 rather than 32: every voice the pool cannot give away has to be stolen, and a
     * stolen voice is a note cut off mid-cycle — one click per steal, which is what the
     * mix used to sound like.
     */
    private val voicePool = Array(48) { Voice() }
    private val block = FloatArray(blockSize * 2)

    // Echo bus: a mono delay line folded into both channels.
    private val echoBuffer = FloatArray(sampleRate)
    private var echoWrite = 0
    private val echoDelaySamples = (sampleRate * 0.215f).toInt()
    private val echoFeedback = 0.30f
    private val echoMix = 0.42f

    /** State of the one-pole that darkens the repeats (see [applyEcho]). */
    private var echoState = 0f

    // DC blocker state of the master stage (see [shapeBlock]).
    private var dcPrevIn = 0f
    private var dcPrevOut = 0f

    private var noiseState = 0x2545F491.toInt()
    private var elapsed = 0f
    private var duckAmount = 0f

    private var parsedTitle: ParsedTrack? = null
    private var parsedBattle: ParsedTrack? = null
    private var parsedLastBreath: ParsedTrack? = null
    private var parsedGameOver: ParsedTrack? = null
    private var parsedVictory: ParsedTrack? = null

    // Sequencer state, touched by the audio thread only.
    private var sequence: ParsedTrack? = null
    private var pendingSequence: ParsedTrack? = null
    private var stepFloat = 0f
    private var lastStep = -1
    private var musicGain = 0f
    private var musicTarget = 0f

    /**
     * Creates the audio device. Call it from the GL thread (libGDX requirement);
     * any failure degrades to silence instead of crashing the game.
     */
    fun start() {
        try {
            parsedTitle = MusicLibrary.TITLE.parse()
            parsedBattle = MusicLibrary.MEGALOVANIA.parse()
            parsedLastBreath = MusicLibrary.LAST_BREATH.parse()
            parsedGameOver = MusicLibrary.GAME_OVER.parse()
            parsedVictory = MusicLibrary.VICTORY.parse()
            // Stereo is not decoration: the whole mixer writes interleaved pairs
            // (block[i * 2], block[i * 2 + 1]) and the block clock assumes 512 frames.
            // A mono device would play every buffer twice as fast and smear the pan.
            device = Gdx.audio.newAudioDevice(sampleRate, true)
            running = true
            thread = Thread(::audioLoop, "sans-audio").apply {
                isDaemon = true
                // An audio thread that loses the CPU starves the device, and an underrun
                // sounds exactly like the crackle the mix was blamed for.
                priority = Thread.MAX_PRIORITY
                start()
            }
        } catch (t: Throwable) {
            Gdx.app?.log(TAG, "audio unavailable: ${t.message}")
            running = false
        }
    }

    fun stop() {
        running = false
        try {
            thread?.join(500)
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        thread = null
        device?.runCatching { dispose() }
        device = null
    }

    fun isAvailable(): Boolean = device != null && running

    fun currentTrack(): Track = requestedTrack

    fun playTrack(track: Track) {
        if (track == requestedTrack) return
        requestedTrack = track
        pendingSequence = when (track) {
            Track.TITLE -> parsedTitle
            Track.BATTLE -> parsedBattle
            Track.LAST_BREATH -> parsedLastBreath
            Track.GAME_OVER -> parsedGameOver
            Track.VICTORY -> parsedVictory
            Track.NONE -> null
        }
        pendingSwitch = true
    }

    fun stopMusic() = playTrack(Track.NONE)

    @Volatile
    private var pendingSwitch = false

    fun playSfx(sfx: Sfx, variation: Float = 1f) {
        if (!running) return
        pendingEffects.add(DeferredEffect(sfx, variation.coerceIn(0.6f, 1.7f), 0f))
    }

    /** Lowers the music for a moment; used on death and on the last breath. */
    fun duckMusic(amount: Float) {
        duckAmount = amount.coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------------
    // Audio thread
    // ---------------------------------------------------------------------

    private fun audioLoop() {
        val output = device ?: return
        while (running) {
            drainCommands()
            java.util.Arrays.fill(block, 0f)
            elapsed += secondsPerBlock
            renderMusic()
            renderVoices()
            applyEcho()
            applyDuck()
            shapeBlock()
            try {
                output.writeSamples(block, 0, block.size)
            } catch (t: Throwable) {
                Gdx.app?.log(TAG, "write failed: ${t.message}")
                running = false
            }
        }
    }

    private fun drainCommands() {
        if (pendingSwitch) {
            pendingSwitch = false
            sequence = pendingSequence
            stepFloat = 0f
            lastStep = -1
            musicTarget = if (sequence == null) 0f else 1f
            musicGain = 0f
        }
        while (true) {
            val effect = pendingEffects.poll() ?: break
            if (effect.delay > 0f) {
                // Re-queue the same object with a shortened delay; the loop runs ~85
                // times/s so this is precise enough for musical staggering, and it keeps
                // the audio thread free of the garbage a fresh object per block would add.
                effect.delay -= secondsPerBlock
                pendingEffects.add(effect)
            } else {
                playEffect(effect.sfx, effect.variation)
            }
        }
    }

    private fun renderMusic() {
        val track = sequence ?: run {
            musicGain += (0f - musicGain) * FADE_RATE
            return
        }
        musicGain += (musicTarget - musicGain) * FADE_RATE
        // The per-track level is what makes the last breath land harder than the fight:
        // without it every cue would play at the same loudness whatever it declares.
        val level = track.level
        stepFloat += secondsPerBlock / track.stepSeconds
        if (stepFloat >= track.steps) {
            stepFloat -= track.steps
            lastStep = -1
        }
        val step = floor(stepFloat).toInt()
        if (step == lastStep) return
        lastStep = step

        for (part in track.parts) {
            for (event in part.events) {
                if (event.step != step) continue
                spawnVoice(
                    music = true,
                    wave = part.wave,
                    freqStart = event.freq,
                    freqEnd = event.freq,
                    duration = event.duration.toDouble(),
                    gain = event.gain * musicGain * level,
                    pan = MathUtils.random(-0.22f, 0.22f),
                    echo = part.echo,
                    attack = part.attack.toDouble(),
                    release = part.release.toDouble(),
                    noiseMix = 0f,
                    vibrato = 0f,
                    bend = 1f,
                    filter = 0.55f,
                )
            }
        }
        if (containsStep(track.kicks, step)) drumKick(1f, 0.42f * musicGain * level)
        if (containsStep(track.snares, step)) drumSnare(0.22f * musicGain * level)
        if (containsStep(track.hats, step)) drumHat(0.085f * musicGain * level)
    }

    private fun containsStep(steps: IntArray, step: Int): Boolean {
        for (value in steps) if (value == step) return true
        return false
    }

    private fun renderVoices() {
        val dt = 1f / sampleRate
        for (v in voicePool) {
            if (!v.active) continue
            renderVoice(v, dt)
        }
    }

    private fun renderVoice(v: Voice, dt: Float) {
        val total = v.dur + v.release
        var index = 0
        while (index < blockSize) {
            v.age += dt
            if (v.age >= total) {
                v.active = false
                return
            }
            val t = (v.age / total).coerceIn(0f, 1f)
            val bend = if (v.bendExponent == 1f) t else t.pow(v.bendExponent)
            val freq = (v.freq + (v.freqEnd - v.freq) * bend).coerceAtLeast(1f)
            val modulated = if (v.vibrato > 0f) freq * (1f + v.vibrato * sin(6.2832f * 6.5f * v.age)) else freq
            v.phase += modulated * dt
            if (v.phase >= 1f) v.phase -= floor(v.phase)

            val mixed = oscillate(v, modulated / sampleRate) * (1f - v.noiseMix) + whiteNoise() * v.noiseMix
            // One-pole lowpass: takes the worst of the aliasing off the edges.
            v.state += (mixed - v.state) * v.filter
            val sample = v.state * envelope(v) * v.gain * if (v.isMusic) musicVolume else sfxVolume

            val left = if (v.pan <= 0f) sample else sample * (1f - v.pan)
            val right = if (v.pan >= 0f) sample else sample * (1f - v.pan)
            block[index * 2] += left
            block[index * 2 + 1] += right
            if (v.echo > 0f) {
                // One slot per sample. Every sample of the block used to land in the same
                // bin, so the echo bus fired a single sum-of-512 impulse each block: a
                // hard-clipped click on top of everything else.
                var slot = echoWrite + index
                if (slot >= echoBuffer.size) slot -= echoBuffer.size
                echoBuffer[slot] += sample * v.echo
            }
            index++
        }
    }

    private fun envelope(v: Voice): Float {
        val attack = v.attack
        if (v.age < attack) return if (attack <= 0f) 1f else v.age / attack
        if (v.age <= v.dur) {
            // Body decay: 65% of the peak by the end of the held portion.
            val within = (v.age - attack) / (v.dur - attack).coerceAtLeast(0.0001f)
            return 1f - 0.35f * within.coerceIn(0f, 1f)
        }
        return ((v.dur + v.release - v.age) / v.release).coerceIn(0f, 1f)
    }

    /**
     * The wave of a voice, band-limited where it matters. [step] is the phase advance per
     * sample (freq / sampleRate), which is exactly the width of the correction window.
     */
    private fun oscillate(v: Voice, step: Float): Float {
        val p = v.phase
        return when (v.wave) {
            Wave.SQUARE -> bandLimitedPulse(p, step, duty = 0.5f, high = 0.85f, low = -0.85f)
            Wave.PULSE25 -> bandLimitedPulse(p, step, duty = 0.25f, high = 0.92f, low = -0.42f)
            Wave.TRI -> 4f * abs(p - 0.5f) - 1f
            Wave.SAW -> bandLimitedSaw(p, step)
            Wave.SINE -> sin(6.2832f * p)
            Wave.NOISE -> whiteNoise()
        }
    }

    private fun whiteNoise(): Float {
        var x = noiseState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        noiseState = x
        return (x / 2147483648.0f)
    }

    private fun applyEcho() {
        var read = echoWrite - echoDelaySamples
        if (read < 0) read += echoBuffer.size
        for (i in 0 until blockSize) {
            val raw = echoBuffer[read]
            echoBuffer[read] = 0f
            // A one-pole inside the feedback loop: each repeat loses its top end, so the
            // tail reads as a room instead of as hiss on top of the note.
            echoState += (raw - echoState) * ECHO_DAMP
            val echoed = echoState
            if (echoed != 0f) {
                block[i * 2] += echoed * echoMix
                block[i * 2 + 1] += echoed * echoMix * 0.72f
                echoBuffer[echoWrite] += echoed * echoFeedback
            }
            echoWrite = if (echoWrite + 1 >= echoBuffer.size) 0 else echoWrite + 1
            read = if (read + 1 >= echoBuffer.size) 0 else read + 1
        }
    }

    private fun applyDuck() {
        if (duckAmount <= 0f) return
        duckAmount = (duckAmount - 0.012f).coerceAtLeast(0f)
        val factor = 1f - duckAmount * 0.6f
        for (i in block.indices) block[i] *= factor
    }

    /**
     * Master stage. A hard clamp turns any overloaded frame into a square edge — broadband
     * crackle exactly on the beats — so the block is saturated instead: linear below the
     * knee, and above it a curve that approaches ±1 without ever reaching it.
     */
    private fun shapeBlock() {
        for (i in block.indices) {
            val raw = block[i] * MASTER_GAIN
            // The 25% pulse carries a constant offset; a DC blocker keeps it from eating
            // the headroom the transients need.
            val ac = raw - dcPrevIn + DC_POLE * dcPrevOut
            dcPrevIn = raw
            dcPrevOut = ac
            val magnitude = abs(ac)
            block[i] = if (magnitude <= CLIP_KNEE) {
                ac
            } else {
                val over = magnitude - CLIP_KNEE
                val span = 1f - CLIP_KNEE
                val shaped = CLIP_KNEE + span * over / (over + span)
                if (ac < 0f) -shaped else shaped
            }
        }
    }

    // ---------------------------------------------------------------------
    // Voice allocation
    // ---------------------------------------------------------------------

    private fun freeVoice(): Voice {
        for (v in voicePool) if (!v.active) return v
        // Nothing is free. A stolen voice is restarted instantly, so it stops without a
        // fade and clicks: take whichever is quietest at this very moment, not whichever
        // is oldest, because the click is proportional to the level being cut.
        var victim = voicePool[0]
        var quietest = Float.MAX_VALUE
        for (v in voicePool) {
            val level = envelope(v) * v.gain
            if (level < quietest) {
                quietest = level
                victim = v
            }
        }
        return victim
    }

    private fun spawnVoice(
        music: Boolean,
        wave: Wave,
        freqStart: Float,
        freqEnd: Float,
        duration: Double,
        gain: Float,
        pan: Float,
        echo: Float,
        attack: Double,
        release: Double,
        noiseMix: Float,
        vibrato: Float,
        bend: Float,
        filter: Float,
    ) {
        if (gain <= 0.0005f) return
        val v = freeVoice()
        v.isMusic = music
        v.active = true
        v.wave = wave
        v.freq = freqStart
        v.freqEnd = freqEnd
        v.phase = MathUtils.random(0f, 1f)
        v.age = 0f
        v.dur = duration.toFloat().coerceAtLeast(0.02f)
        v.gain = gain
        v.pan = pan
        v.echo = echo
        // A note starts at a random phase, so its first sample is not zero: an attack
        // measured in samples would turn that jump into a click. Eight milliseconds is
        // too short to hear as softness and long enough to hide the step.
        v.attack = attack.toFloat().coerceAtLeast(if (music) MUSIC_MIN_ATTACK else 0.001f)
        v.release = release.toFloat().coerceAtLeast(0.01f)
        v.noiseMix = noiseMix
        v.vibrato = vibrato
        v.bendExponent = bend
        v.filter = filter
        v.state = 0f
    }

    /** Convenience wrapper for effects: kilohertz-style friendly arguments. */
    private fun tone(
        freqKhz: Float,
        endKhz: Float,
        wave: Wave,
        gain: Float,
        duration: Float = 0.16f,
        release: Float = 0.07f,
        pan: Float = 0f,
        echo: Float = 0f,
        noiseMix: Float = 0f,
        vibrato: Float = 0f,
        bend: Float = 1f,
        filter: Float = 0.55f,
        music: Boolean = false,
    ) = spawnVoice(
        music = music,
        wave = wave,
        freqStart = freqKhz * 1000f,
        freqEnd = endKhz * 1000f,
        duration = duration.toDouble(),
        gain = gain,
        pan = pan,
        echo = echo,
        attack = 0.004,
        release = release.toDouble(),
        noiseMix = noiseMix,
        vibrato = vibrato,
        bend = bend,
        filter = filter,
    )

    private fun burst(
        level: Float,
        cutoffKhz: Float,
        duration: Float = 0.09f,
        release: Float = 0.05f,
        music: Boolean = false,
    ) = tone(
        freqKhz = cutoffKhz, endKhz = cutoffKhz * 0.25f, wave = Wave.NOISE, gain = level,
        duration = duration, release = release, noiseMix = 1f, bend = 1.4f, filter = 0.22f,
        pan = MathUtils.random(-0.25f, 0.25f), music = music,
    )

    // The sequenced drums belong to the music: they follow the music volume, so muting the
    // soundtrack does not leave a beat behind.
    private fun drumKick(pitch: Float, level: Float) =
        tone(0.15f * pitch, 0.042f, Wave.SINE, level, duration = 0.15f, release = 0.06f, bend = 2.3f, music = true)

    private fun drumSnare(level: Float) {
        burst(level, 1.5f, duration = 0.1f, release = 0.06f, music = true)
        tone(0.24f, 0.17f, Wave.TRI, level * 0.6f, duration = 0.08f, music = true)
    }

    private fun drumHat(level: Float) =
        burst(level, 4.2f, duration = 0.04f, release = 0.02f, music = true)

    // ---------------------------------------------------------------------
    // Sound effects
    // ---------------------------------------------------------------------

    private fun playEffect(sfx: Sfx, v: Float) {
        when (sfx) {
            Sfx.BONE_SWING -> {
                // The whoosh of a swing: filtered air rising through the arc, plus a
                // low body so the finisher (higher [v]) reads as heavier.
                tone(0.45f * v, 1.85f * v, Wave.NOISE, 0.11f, duration = 0.1f, release = 0.05f, noiseMix = 1f, bend = 0.7f, filter = 0.14f)
                tone(0.26f * v, 0.52f * v, Wave.TRI, 0.06f, duration = 0.09f, release = 0.05f, echo = 0.1f)
            }
            Sfx.BONE_THROW -> {
                tone(0.42f * v, 1.1f * v, Wave.TRI, 0.16f, duration = 0.14f, bend = 0.6f, echo = 0.15f)
                burst(0.09f, 2.4f, duration = 0.11f)
            }
            Sfx.BONE_CATCH -> {
                tone(0.62f * v, 0.28f * v, Wave.SQUARE, 0.26f, duration = 0.06f, release = 0.04f)
                burst(0.12f, 2.8f, duration = 0.035f, release = 0.02f)
            }
            Sfx.BONE_HIT -> {
                tone(0.34f * v, 0.11f * v, Wave.SAW, 0.24f, duration = 0.1f, noiseMix = 0.3f, echo = 0.12f)
            }
            Sfx.BONE_HIT_CRIT -> {
                tone(0.95f * v, 1.4f * v, Wave.SQUARE, 0.22f, duration = 0.14f, echo = 0.35f, vibrato = 0.02f, bend = 0.5f)
                tone(1.42f * v, 1.9f * v, Wave.TRI, 0.13f, duration = 0.16f, echo = 0.3f)
            }
            Sfx.BLASTER_SUMMON -> {
                tone(0.16f * v, 0.95f * v, Wave.PULSE25, 0.2f, duration = 0.42f, echo = 0.25f, bend = 2.4f, filter = 0.3f)
            }
            Sfx.BLASTER_FIRE -> {
                tone(0.8f * v, 0.09f * v, Wave.SAW, 0.3f, duration = 0.4f, release = 0.18f, noiseMix = 0.35f, echo = 0.25f, bend = 0.4f)
                tone(0.22f * v, 0.055f * v, Wave.SQUARE, 0.22f, duration = 0.4f, release = 0.16f, bend = 0.45f)
                burst(0.16f, 3f, duration = 0.22f, release = 0.14f)
            }
            Sfx.MODE_ENTER -> {
                tone(0.15f * v, 1.2f * v, Wave.SQUARE, 0.24f, duration = 0.34f, echo = 0.3f, bend = 2.6f)
                tone(0.3f * v, 1.6f * v, Wave.TRI, 0.14f, duration = 0.4f, echo = 0.35f, bend = 2.2f)
            }
            Sfx.MODE_EXIT -> tone(0.95f * v, 0.18f * v, Wave.SQUARE, 0.18f, duration = 0.26f, echo = 0.2f, bend = 0.5f)
            Sfx.ENEMY_HURT -> tone(0.52f * v, 0.22f * v, Wave.SAW, 0.22f, duration = 0.1f, noiseMix = 0.25f)
            Sfx.ENEMY_DIE -> {
                tone(0.66f * v, 0.08f * v, Wave.SQUARE, 0.24f, duration = 0.3f, echo = 0.3f, bend = 0.4f)
                burst(0.2f, 1.6f, duration = 0.24f, release = 0.18f)
            }
            Sfx.BULLET_DESTROY -> tone(0.7f * v, 1.15f * v, Wave.TRI, 0.14f, duration = 0.06f, bend = 1.8f)
            Sfx.PLAYER_HURT -> {
                tone(0.3f * v, 0.06f * v, Wave.SQUARE, 0.32f, duration = 0.3f, noiseMix = 0.4f, bend = 0.35f, release = 0.18f)
                tone(0.13f * v, 0.05f * v, Wave.SAW, 0.28f, duration = 0.34f, pan = -0.2f, bend = 0.4f)
            }
            Sfx.LAST_BREATH_STING -> {
                // A minor triad stab over a sub drop: the moment the eye ignites.
                val ratios = floatArrayOf(1f, 1.1892f, 1.4983f)
                ratios.forEachIndexed { index, ratio ->
                    tone(
                        0.44f * ratio * v, 0.42f * ratio * v, Wave.SQUARE, 0.15f,
                        duration = 0.85f, release = 0.6f, pan = (index - 1) * 0.3f, echo = 0.4f,
                    )
                }
                tone(0.09f, 0.045f, Wave.SINE, 0.4f, duration = 1.1f, release = 0.7f)
                burst(0.14f, 1.2f, duration = 0.5f, release = 0.4f)
            }
            Sfx.DEATH -> {
                burst(0.4f, 3.4f, duration = 1.2f, release = 0.9f)
                tone(0.5f * v, 0.07f * v, Wave.SAW, 0.26f, duration = 1.1f, bend = 0.45f, echo = 0.4f)
                duckMusic(1f)
            }
            Sfx.WAVE_CLEAR -> {
                val ratios = floatArrayOf(1f, 1.2599f, 1.4983f, 2f)
                ratios.forEachIndexed { index, ratio ->
                    pendingEffects.add(
                        DeferredEffect(Sfx.UI_ARPEGGIO, ratio * v, index * 0.09f)
                    )
                }
            }
            Sfx.UI_ARPEGGIO -> {
                tone(0.55f * v, 0.55f * v, Wave.TRI, 0.17f, duration = 0.22f, echo = 0.3f)
                if (v > 1.9f) tone(1.1f, 1.1f, Wave.SQUARE, 0.12f, duration = 0.4f, echo = 0.4f)
            }
            Sfx.UI_MOVE -> tone(0.5f, 0.62f, Wave.SQUARE, 0.14f, duration = 0.05f)
            Sfx.UI_SELECT -> tone(0.5f * v, 1.05f * v, Wave.SQUARE, 0.2f, duration = 0.16f, echo = 0.25f, bend = 1.6f)
            Sfx.UI_BACK -> tone(0.7f * v, 0.35f * v, Wave.SQUARE, 0.17f, duration = 0.14f, bend = 0.6f)
            Sfx.HEARTBEAT -> {
                drumKick(1.1f, 0.4f)
                pendingEffects.add(DeferredEffect(Sfx.HEARTBEAT_ECHO, 1f, 0.19f))
            }
            Sfx.HEARTBEAT_ECHO -> drumKick(0.95f, 0.24f)
            Sfx.VINE_SWEEP -> burst(0.18f, 1.1f, duration = 0.38f, release = 0.2f)
        }
    }

    companion object {
        private const val TAG = "SansAudio"

        /** Exponential approach per block: ~0.1 s to cover most of a change. */
        private const val FADE_RATE = 0.14f

        /** Shortest attack of a sequenced note, in seconds. */
        private const val MUSIC_MIN_ATTACK = 0.008f

        /** Trim of the master bus; the soft knee below is what makes it safe. */
        private const val MASTER_GAIN = 1.15f

        /** Level up to which the output stays linear. */
        private const val CLIP_KNEE = 0.72f

        /** One-pole of the DC blocker: ~26 Hz at 44.1 kHz. */
        private const val DC_POLE = 0.997f

        /** Damping of the echo feedback: the repeats lose their top end as they fade. */
        private const val ECHO_DAMP = 0.42f
    }
}

// ---------------------------------------------------------------------------
// Band-limited oscillators
// ---------------------------------------------------------------------------

/**
 * PolyBLEP: the correction that turns a naive waveform's discontinuity into something a
 * digital signal can carry.
 *
 * A raw square or saw jumps an entire amplitude in a single sample. That step is infinite
 * harmonic content folded back over Nyquist, which is the metallic fizz every naive
 * chiptune synth has been blamed for. The fix is to add a copy of this curve at every edge:
 * it carries the same jump in the opposite direction, smoothed over the one sample that
 * straddles the edge, so the two cancel and the wave passes through its midpoint there
 * instead of leaping - exactly what an analogue output would do.
 *
 * [t] is the phase since the edge, in [0, 1); [step] is how far one sample moves that
 * phase. The curve drops from +1 to -1 across the wrap, so a jump of [jump] needs a
 * coefficient of `jump / 2` in front of it.
 */
internal fun polyBlep(t: Float, step: Float): Float {
    if (step <= 0f) return 0f
    // Past 0.4 of a period the two windows of one edge overlap and the correction starts
    // adding energy instead of removing it; that pitch is at Nyquist anyway.
    val w = step.coerceAtMost(0.4f)
    if (t < w) {
        val x = t / w
        return x + x - x * x - 1f
    }
    if (t > 1f - w) {
        val x = (t - 1f) / w
        return x + x + x * x + 1f
    }
    return 0f
}

/** Sawtooth: the ramp minus the jump of two it takes at the wrap. */
internal fun bandLimitedSaw(phase: Float, step: Float): Float =
    (2f * phase - 1f) - polyBlep(phase, step)

/**
 * Pulse of width [duty]: [high] until [duty], [low] after it, with both edges corrected.
 * A square is the same call with [duty] = 0.5.
 */
internal fun bandLimitedPulse(
    phase: Float,
    step: Float,
    duty: Float,
    high: Float,
    low: Float,
): Float {
    val halfJump = (high - low) * 0.5f
    var sinceFallingEdge = phase - duty
    if (sinceFallingEdge < 0f) sinceFallingEdge += 1f
    val naive = if (phase < duty) high else low
    return naive + halfJump * polyBlep(phase, step) - halfJump * polyBlep(sinceFallingEdge, step)
}

/** One oscillator + envelope instance in the mixing pool. */
private class Voice {
    var active = false
    var isMusic = true
    var wave = Wave.SQUARE
    var freq = 440f
    var freqEnd = 440f
    var phase = 0f
    var age = 0f
    var dur = 0.2f
    var gain = 0.2f
    var pan = 0f
    var echo = 0f
    var attack = 0.005f
    var release = 0.07f
    var noiseMix = 0f
    var vibrato = 0f
    var bendExponent = 1f
    var filter = 0.6f
    var state = 0f
}
