package com.vostrikov.sansvsplants.platform

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.Preferences
import com.vostrikov.sansvsplants.core.ProgressStore

/**
 * Persists [com.vostrikov.sansvsplants.core.Progress] through libGDX, which maps
 * to SharedPreferences on Android and to a properties file on the desktop.
 *
 * Writes are explicit (flush on demand) because a phone can kill a suspended app
 * at any moment; the battle screen flushes when a run ends and when settings
 * change, never per frame.
 */
class GdxProgressStore(private val preferences: Preferences) : ProgressStore {

    override fun getLong(key: String): Long = preferences.getLong(key, 0L)
    override fun getInt(key: String): Int = preferences.getInteger(key, 0)
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        preferences.getBoolean(key, defaultValue)

    override fun put(key: String, value: Long) {
        preferences.putLong(key, value)
    }

    override fun put(key: String, value: Int) {
        preferences.putInteger(key, value)
    }

    override fun put(key: String, value: Boolean) {
        preferences.putBoolean(key, value)
    }

    override fun remove(key: String) {
        preferences.remove(key)
    }

    override fun flush() {
        try {
            preferences.flush()
        } catch (t: Throwable) {
            Gdx.app?.log(TAG, "could not persist progress: ${t.message}")
        }
    }

    companion object {
        const val FILE_NAME = "sans-vs-plants"
        private const val TAG = "ProgressStore"

        fun create(): GdxProgressStore = GdxProgressStore(Gdx.app.getPreferences(FILE_NAME))
    }
}
