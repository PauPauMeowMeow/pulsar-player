package dev.pulsar.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray

class Deck(private val app: PulsarApp) {
    private val mutableState = MutableStateFlow(Now())
    val state: StateFlow<Now> = mutableState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val structuralState: StateFlow<Now> = mutableState
        .map { it.copy(positionMs = 0L) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, mutableState.value.copy(positionMs = 0L))
    val positionState: StateFlow<Long> = mutableState
        .map { it.positionMs }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, mutableState.value.positionMs)
    private val prefs = app.getSharedPreferences("pulsar_queue", Context.MODE_PRIVATE)
    private val progressPrefs = ProgressStore.prefs(app)
    private var binder: PlaybackService.LocalBinder? = null
    private var editingId: String? = null
    private var restored = false
    private val pending = ArrayDeque<PlaybackService.LocalBinder.() -> Unit>()

    init {
        scope.launch {
            app.library.state.map { it.tracks }.distinctUntilChanged().collect { tracks ->
                if (binder == null) {
                    if (!restored) restored = restoreSnapshot(tracks)
                    if (restored) reconcileSnapshot(tracks)
                }
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val local = service as PlaybackService.LocalBinder
            binder = local
            val snapshot = mutableState.value
            if (snapshot.queue.isNotEmpty()) {
                local.adoptRestored(snapshot, stringArray(prefs.getString(KEY_ORIGINAL_IDS, "[]")))
            }
            scope.launch {
                local.state.collect { mutableState.value = it }
            }
            editingId?.let(local::beginEdit)
            while (pending.isNotEmpty()) {
                val action = pending.removeFirst()
                local.action()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            binder = null
        }
    }

    fun play(tracks: List<Track>, index: Int, shuffle: Boolean = false) = withService(true) { playQueue(tracks, index, shuffle) }
    fun toggle() = withService(true) { togglePlayback() }
    fun next() = withService { nextTrack() }
    fun swipe(forward: Boolean) = withService { swipeTrack(forward) }
    fun previous() = withService { previousTrack() }
    fun seek(ms: Long) = withService { seekTo(ms) }
    fun shuffle() = withService { toggleShuffle() }
    fun repeatMode() = withService { cycleRepeat() }
    fun sleep(minutes: Int) = withService { sleepTimer(minutes) }
    fun select(index: Int) = withService(true) { selectTrack(index) }
    fun remove(index: Int) = withService { removeTrack(index) }
    fun removeTrackEverywhere(id: String) = withService { removeTrackInstances(id) }
    fun enqueue(track: Track, next: Boolean = false) = withService { enqueueTrack(track, next) }
    fun beginEdit(id: String) {
        editingId = id
        binder?.beginEdit(id)
    }

    fun endEdit(id: String) {
        if (editingId == id) editingId = null
        binder?.endEdit(id)
    }

    private fun restoreSnapshot(tracks: List<Track>): Boolean {
        val ids = stringArray(prefs.getString(KEY_IDS, "[]"))
        if (ids.isEmpty()) return false
        val byId = tracks.associateBy { it.id }
        val aliases = app.library.idAliases()
        val reverse = aliases.entries.associate { it.value to it.key }
        val queue = ids.map { visibleTrack(it, byId, aliases, reverse) ?: placeholderTrack(it) }
        mutableState.value = Now(
            queue = queue,
            index = prefs.getInt(KEY_INDEX, 0).coerceIn(0, queue.lastIndex),
            playing = false,
            positionMs = restorePosition(queue, prefs.getInt(KEY_INDEX, 0)),
            durationMs = queue.getOrNull(prefs.getInt(KEY_INDEX, 0))?.durationMs ?: 0L,
            shuffle = prefs.getBoolean(KEY_SHUFFLE, false),
            loop = Loop.entries.getOrElse(prefs.getInt(KEY_LOOP, 0)) { Loop.OFF },
            sleepUntil = 0L
        )
        return true
    }

    private fun reconcileSnapshot(tracks: List<Track>) {
        val now = mutableState.value
        if (now.queue.isEmpty()) return
        val byId = tracks.associateBy { it.id }
        val aliases = app.library.idAliases()
        val reverse = aliases.entries.associate { it.value to it.key }
        val queue = now.queue.map { visibleTrack(it.id, byId, aliases, reverse) ?: it }
        if (queue != now.queue) {
            mutableState.value = now.copy(
                queue = queue,
                durationMs = queue.getOrNull(now.index)?.durationMs ?: now.durationMs
            )
        }
    }

    private fun restorePosition(queue: List<Track>, index: Int): Long {
        val safeIndex = index.coerceIn(0, queue.lastIndex)
        return ProgressStore.read(prefs, progressPrefs, queue, safeIndex)
    }

    private fun visibleTrack(
        id: String,
        byId: Map<String, Track>,
        aliases: Map<String, String>,
        reverse: Map<String, String>
    ): Track? {
        byId[id]?.let { return it }
        aliases[id]?.let { alias -> byId[alias]?.let { return it } }
        return reverse[id]?.let(byId::get)
    }

    private fun stringArray(raw: String?): List<String> = try {
        val array = JSONArray(raw ?: "[]")
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i)
                if (item.isNotBlank()) add(item)
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun withService(startsPlayback: Boolean = false, action: PlaybackService.LocalBinder.() -> Unit) {
        val local = binder
        if (local != null) {
            if (startsPlayback && !mutableState.value.playing && !startPlaybackService()) return
            local.action()
            return
        }
        pending.addLast(action)
        val intent = Intent(app, PlaybackService::class.java)
        if (startsPlayback && !startPlaybackService()) {
            pending.removeLast()
            return
        }
        app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    private fun startPlaybackService(): Boolean {
        return try {
            app.startForegroundService(Intent(app, PlaybackService::class.java))
            true
        } catch (_: Exception) {
            app.messages.tryEmit(app.languages.string(R.string.background_start_failed))
            false
        }
    }

    private companion object {
        const val KEY_IDS = "ids"
        const val KEY_ORIGINAL_IDS = "original_ids"
        const val KEY_INDEX = "index"
        const val KEY_POSITION = "position"
        const val KEY_SHUFFLE = "shuffle"
        const val KEY_LOOP = "loop"
        const val KEY_SLEEP = "sleep"
    }
}
