package dev.pulsar.player

import android.app.Activity
import android.app.Application
import android.content.IntentSender
import android.os.Bundle
import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

data class Track(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val folder: String,
    val durationMs: Long,
    val size: Long,
    val added: Long,
    val volume: String,
    val title: String = "",
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val bits: Int = 0,
    val sourceArtist: String = artist
) {
    val stem: String get() = name.substringBeforeLast('.', name)
    val extension: String get() = if ('.' in name) name.substringAfterLast('.') else ""
}

data class Playlist(val id: String, val name: String, val ids: List<String>)

data class LibraryState(
    val tracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val loading: Boolean = false,
    val granted: Boolean = false,
    val reducedMotion: Boolean = false
)

sealed interface EditResult {
    data object Done : EditResult
    data class Consent(val sender: IntentSender) : EditResult
    data class Error(val reason: String) : EditResult
}

enum class Loop { OFF, ALL, ONE }

data class Now(
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val loop: Loop = Loop.OFF,
    val sleepUntil: Long = 0L
) {
    val current: Track? get() = queue.getOrNull(index)
}

internal fun placeholderTrack(id: String): Track {
    val segment = runCatching {
        android.net.Uri.decode(android.net.Uri.parse(id).lastPathSegment.orEmpty().substringAfterLast('/'))
    }.getOrDefault("")
    return Track(
        id = id,
        name = segment.ifBlank { "Audio" },
        artist = "",
        album = "",
        folder = "",
        durationMs = 0L,
        size = 0L,
        added = 0L,
        volume = ""
    )
}

class PulsarApp : Application() {
    lateinit var languages: Languages
    lateinit var library: Library
    lateinit var player: Deck
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val foregroundActivities = AtomicInteger(0)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                foregroundActivities.incrementAndGet()
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                foregroundActivities.updateAndGet { (it - 1).coerceAtLeast(0) }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        languages = Languages(this)
        library = Library(this)
        player = Deck(this)
        library.refresh()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::languages.isInitialized) languages.refresh()
    }
}

@StringRes
fun validateEdit(track: Track, newName: String, folder: String, existing: List<Track>): Int? {
    if (track.volume.isBlank()) return R.string.error_saf_rename
    if (newName.isBlank()) return R.string.error_file_name_required
    if (newName.length != newName.trim().length) return R.string.error_name_edge_space
    if (newName.startsWith('.') || newName.endsWith('.')) return R.string.error_name_edge_dot
    if (newName.toByteArray(Charsets.UTF_8).size > 255) return R.string.error_name_too_long
    val stem = newName.substringBeforeLast('.', newName)
    if (stem.isBlank()) return R.string.error_file_name_required
    if (stem.endsWith(' ')) return R.string.error_stem_trailing_space
    if (newName.contains(Regex("[\\\\/:*?\"<>|]")) || newName.any { it < ' ' }) {
        return R.string.error_name_invalid_chars
    }
    val oldExt = track.extension
    val newExt = if ('.' in newName) newName.substringAfterLast('.') else ""
    if (!newExt.equals(oldExt, ignoreCase = true)) return R.string.error_keep_extension
    val folderError = validateFolder(folder)
    if (folderError != null) return folderError
    if (!folder.equals(track.folder, ignoreCase = true) && !folder.startsWith("Music/")) {
        return R.string.error_choose_music_folder
    }
    if (newName == track.name && folder == track.folder) return null
    val collision = existing.any {
        it.id != track.id && it.volume == track.volume && it.folder.equals(folder, ignoreCase = true) &&
            it.name.equals(newName, ignoreCase = true)
    }
    if (collision) return R.string.error_file_collision
    return null
}

@StringRes
fun validateFolder(folder: String): Int? {
    if (folder.isBlank()) return R.string.error_folder_required
    if (!folder.endsWith('/')) return R.string.error_folder_trailing_slash
    if (folder.toByteArray(Charsets.UTF_8).size > 1024) return R.string.error_folder_too_long
    val parts = folder.removeSuffix("/").split('/')
    if (parts.any { it.isBlank() || it.startsWith('.') }) return R.string.error_folder_invalid_component
    if (parts.any { it.toByteArray(Charsets.UTF_8).size > 255 }) return R.string.error_folder_component_too_long
    if (parts.any { part -> part.contains(Regex("[\\\\:*?\"<>|]")) || part.any { it < ' ' } }) {
        return R.string.error_folder_invalid_chars
    }
    if (parts.any { it.length != it.trim().length || it.endsWith('.') }) {
        return R.string.error_folder_edges
    }
    return null
}

@StringRes
fun normalizedUniquePlaylistName(name: String, playlists: List<Playlist>, ignoreId: String? = null): Int? {
    val clean = name.trim()
    if (clean.isEmpty()) return R.string.error_playlist_name_required
    if (clean.length > 80) return R.string.error_playlist_name_too_long
    if (playlists.any { it.id != ignoreId && it.name.equals(clean, ignoreCase = true) }) {
        return R.string.error_playlist_name_exists
    }
    return null
}

fun membershipToggled(ids: List<String>, trackId: String, include: Boolean): List<String> =
    if (include) if (trackId in ids) ids else ids + trackId else ids.filterNot { it == trackId }

fun <T> reorderMoved(items: List<T>, from: Int, to: Int): List<T> {
    if (from == to || from !in items.indices || to !in items.indices) return items
    val result = items.toMutableList()
    val item = result.removeAt(from)
    result.add(to, item)
    return result
}

fun reorderMatches(original: List<String>, reordered: List<String>): Boolean =
    original.size == reordered.size && original.toSet() == reordered.toSet()

object QueueRules {
    fun autoAdvance(size: Int, index: Int, loop: Loop): Int? = when {
        size <= 0 -> null
        loop == Loop.ONE -> index
        index + 1 < size -> index + 1
        loop == Loop.ALL -> 0
        else -> null
    }

    fun manualNext(size: Int, index: Int): Int? = if (size == 0) null else (index + 1).mod(size)

    fun swipeTarget(size: Int, index: Int, forward: Boolean): Int? =
        if (size < 2 || index !in 0 until size) null else if (forward) (index + 1).mod(size) else (index - 1).mod(size)

    fun manualPrevious(size: Int, index: Int, positionMs: Long): Pair<Int, Boolean> =
        if (positionMs >= 3000L || index == 0) index to true else (index - 1).coerceAtLeast(0) to false

    fun removeIndex(size: Int, index: Int, removed: Int): Pair<Int, Boolean> {
        if (size <= 1) return 0 to true
        val nextSize = size - 1
        val nextIndex = when {
            removed < index -> index - 1
            removed == index && index >= nextSize -> nextSize - 1
            else -> index
        }
        return nextIndex.coerceIn(0, nextSize - 1) to (removed == index)
    }

    fun insertedIndex(currentIndex: Int, insertAt: Int): Int =
        if (insertAt <= currentIndex) currentIndex + 1 else currentIndex

    fun removeOccurrence(items: List<Track>, id: String, occurrence: Int): List<Track> {
        val result = mutableListOf<Track>()
        var seen = 0
        var removed = false
        for (item in items) {
            val matches = item.id == id && seen++ == occurrence && !removed
            if (matches) {
                removed = true
            } else {
                result += item
            }
        }
        return result
    }

    fun nextLoop(loop: Loop): Loop = when (loop) {
        Loop.OFF -> Loop.ALL
        Loop.ALL -> Loop.ONE
        Loop.ONE -> Loop.OFF
    }

    fun shuffled(queue: List<Track>, currentIndex: Int, random: Random = Random.Default): Pair<List<Track>, Int> {
        if (queue.size < 2) return queue to currentIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        val current = queue.getOrNull(currentIndex) ?: return queue to 0
        val rest = queue.filterIndexed { index, _ -> index != currentIndex }.shuffled(random)
        return listOf(current) + rest to 0
    }

    fun restoreOrder(original: List<Track>, currentQueue: List<Track>, currentIndex: Int): Pair<List<Track>, Int> {
        if (original.isEmpty() || currentQueue.isEmpty()) return original to 0
        val current = currentQueue.getOrNull(currentIndex)
        val remainingById = currentQueue.groupingBy { it.id }.eachCount().toMutableMap()
        val restored = mutableListOf<Track>()
        for (item in original) {
            val remaining = remainingById[item.id] ?: 0
            if (remaining > 0) {
                restored += item
                remainingById[item.id] = remaining - 1
            }
        }
        val originalCounts = original.groupingBy { it.id }.eachCount()
        val seenCurrent = mutableMapOf<String, Int>()
        for (item in currentQueue) {
            val seen = (seenCurrent[item.id] ?: 0) + 1
            seenCurrent[item.id] = seen
            if (seen > (originalCounts[item.id] ?: 0)) restored += item
        }
        val index = current?.let { selected ->
            val occurrence = currentQueue.take(currentIndex).count { it.id == selected.id }
            var seen = 0
            restored.indexOfFirst { item ->
                if (item.id != selected.id) {
                    false
                } else {
                    val matches = seen == occurrence
                    seen++
                    matches
                }
            }
        } ?: 0
        return restored to index.coerceAtLeast(0)
    }
}
