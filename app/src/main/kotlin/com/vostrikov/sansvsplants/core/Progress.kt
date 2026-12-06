package com.vostrikov.sansvsplants.core

/**
 * Persisted player records. Kept free of libGDX: the game supplies a
 * [ProgressStore] (SharedPreferences on Android, an in-memory map in tests).
 */
class Progress(private val store: ProgressStore) {

    var bestScore: Long = store.getLong(KEY_BEST_SCORE)
        private set
    var bestWave: Int = store.getInt(KEY_BEST_WAVE)
        private set
    var totalRuns: Int = store.getInt(KEY_TOTAL_RUNS)
        private set
    var totalKills: Int = store.getInt(KEY_TOTAL_KILLS)
        private set
    var bestCombo: Int = store.getInt(KEY_BEST_COMBO)
        private set
    var musicEnabled: Boolean = store.getBoolean(KEY_MUSIC, true)
        set(value) {
            field = value
            store.put(KEY_MUSIC, value)
        }
    var sfxEnabled: Boolean = store.getBoolean(KEY_SFX, true)
        set(value) {
            field = value
            store.put(KEY_SFX, value)
        }
    var sawTutorial: Boolean = store.getBoolean(KEY_TUTORIAL_SEEN, false)
        set(value) {
            field = value
            store.put(KEY_TUTORIAL_SEEN, value)
        }

    /** @return true when [score] is a new record. */
    fun submitRun(score: Long, wave: Int, kills: Int, combo: Int): Boolean {
        totalRuns += 1
        totalKills += kills
        store.put(KEY_TOTAL_RUNS, totalRuns)
        store.put(KEY_TOTAL_KILLS, totalKills)
        if (combo > bestCombo) {
            bestCombo = combo
            store.put(KEY_BEST_COMBO, combo)
        }
        var record = false
        if (score > bestScore) {
            bestScore = score
            store.put(KEY_BEST_SCORE, score)
            record = true
        }
        if (wave > bestWave) {
            bestWave = wave
            store.put(KEY_BEST_WAVE, wave)
        }
        store.flush()
        return record
    }

    fun erase() {
        for (key in ALL_KEYS) store.remove(key)
        store.flush()
        bestScore = 0L
        bestWave = 0
        totalRuns = 0
        totalKills = 0
        bestCombo = 0
    }

    companion object {
        private const val KEY_BEST_SCORE = "best_score"
        private const val KEY_BEST_WAVE = "best_wave"
        private const val KEY_TOTAL_RUNS = "total_runs"
        private const val KEY_TOTAL_KILLS = "total_kills"
        private const val KEY_BEST_COMBO = "best_combo"
        private const val KEY_MUSIC = "music"
        private const val KEY_SFX = "sfx"
        private const val KEY_TUTORIAL_SEEN = "tutorial_seen"
        private val ALL_KEYS = listOf(
            KEY_BEST_SCORE, KEY_BEST_WAVE, KEY_TOTAL_RUNS, KEY_TOTAL_KILLS,
            KEY_BEST_COMBO, KEY_MUSIC, KEY_SFX, KEY_TUTORIAL_SEEN,
        )
    }
}

/** Storage abstraction so the simulation layer stays platform independent. */
interface ProgressStore {
    fun getLong(key: String): Long
    fun getInt(key: String): Int
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun put(key: String, value: Long)
    fun put(key: String, value: Int)
    fun put(key: String, value: Boolean)
    fun remove(key: String)
    fun flush()
}

/** Test/debug implementation. */
class InMemoryProgressStore(initial: Map<String, Any> = emptyMap()) : ProgressStore {
    private val values = HashMap(initial)

    override fun getLong(key: String): Long = (values[key] as? Long) ?: 0L
    override fun getInt(key: String): Int = (values[key] as? Int) ?: 0
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        (values[key] as? Boolean) ?: defaultValue

    override fun put(key: String, value: Long) { values[key] = value }
    override fun put(key: String, value: Int) { values[key] = value }
    override fun put(key: String, value: Boolean) { values[key] = value }
    override fun remove(key: String) { values.remove(key) }
    override fun flush() = Unit
}
