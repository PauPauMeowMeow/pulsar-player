package dev.pulsar.player

import android.content.Context
import android.content.SharedPreferences

internal object ProgressStore {
    private const val FILE = "pulsar_progress"
    private const val KEY_ACTIVE_ID = "active_id"
    private const val KEY_ACTIVE_INDEX = "active_index"
    private const val KEY_POSITION = "position"
    private const val LEGACY_POSITION = "position"

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read(queuePrefs: SharedPreferences, progressPrefs: SharedPreferences, queue: List<Track>, index: Int): Long {
        val track = queue.getOrNull(index) ?: return 0L
        val valid = progressPrefs.getInt(KEY_ACTIVE_INDEX, -1) == index &&
            progressPrefs.getString(KEY_ACTIVE_ID, null) == track.id
        if (valid) return progressPrefs.getLong(KEY_POSITION, 0L).coerceAtLeast(0L)
        return queuePrefs.getLong(LEGACY_POSITION, 0L).coerceAtLeast(0L)
    }

    fun write(progressPrefs: SharedPreferences, track: Track?, index: Int, position: Long) {
        if (track == null) {
            progressPrefs.edit().clear().commit()
        } else {
            progressPrefs.edit()
                .putString(KEY_ACTIVE_ID, track.id)
                .putInt(KEY_ACTIVE_INDEX, index)
                .putLong(KEY_POSITION, position.coerceAtLeast(0L))
                .commit()
        }
    }
}
