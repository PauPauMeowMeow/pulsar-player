package dev.pulsar.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.io.FileNotFoundException
import java.util.concurrent.Executors
import kotlin.random.Random

class PlaybackService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val persistExecutor = Executors.newSingleThreadExecutor()
    private val mutableState = kotlinx.coroutines.flow.MutableStateFlow(Now())
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSession
    private lateinit var notificationManager: NotificationManager
    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var progressPrefs: android.content.SharedPreferences
    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var media: Media? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var originalQueue: List<Track> = emptyList()
    private var restoreDone = false
    private var failures = 0
    private var focusResume = false
    private var focusGranted = false
    private var ducked = false
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var positionJob: Job? = null
    private var foreground = false
    private var openGeneration = 0L
    private var playerStarted = false
    private var editGuardId: String? = null

    private data class OpenedFile(val fd: ParcelFileDescriptor?, val error: Exception?)

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pausePlayback()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        serviceScope.launch {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    focusResume = false
                    pausePlayback(abandonAudioFocus = false)
                    abandonFocus()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (mutableState.value.playing) {
                        focusResume = true
                        pausePlayback(abandonAudioFocus = false)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    ducked = true
                    mediaPlayer?.volume = 30
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (ducked) {
                        ducked = false
                        mediaPlayer?.volume = 100
                    }
                    if (focusResume) {
                        focusResume = false
                        resumePlayback()
                    }
                }
            }
        }
    }

    private val sleepRunnable = Runnable {
        serviceScope.launch { fireSleepTimer() }
    }

    inner class LocalBinder : Binder() {
        val state: kotlinx.coroutines.flow.StateFlow<Now> = mutableState
        fun playQueue(tracks: List<Track>, index: Int, shuffle: Boolean) = main { playQueueInternal(tracks, index, shuffle) }
        fun togglePlayback() = main { toggleInternal() }
        fun nextTrack() = main { nextInternal() }
        fun swipeTrack(forward: Boolean) = main {
            val now = mutableState.value
            val target = QueueRules.swipeTarget(now.queue.size, now.index, forward) ?: return@main
            failures = 0
            switchTrack(target, now.playing)
        }
        fun previousTrack() = main { previousInternal() }
        fun seekTo(ms: Long) = main { seekInternal(ms) }
        fun toggleShuffle() = main { shuffleInternal() }
        fun cycleRepeat() = main { repeatInternal() }
        fun sleepTimer(minutes: Int) = main { sleepInternal(minutes) }
        fun selectTrack(index: Int) = main { selectInternal(index) }
        fun removeTrack(index: Int) = main { removeInternal(index) }
        fun removeTrackInstances(id: String) = main {
            var position = mutableState.value.queue.size - 1
            while (position >= 0) {
                if (mutableState.value.queue.getOrNull(position)?.id == id) removeInternal(position)
                position--
            }
        }
        fun enqueueTrack(track: Track, next: Boolean) = main { enqueueInternal(track, next) }
        fun adoptRestored(now: Now, originalIds: List<String>) = main { adoptRestoredInternal(now, originalIds) }
        fun beginEdit(id: String) = main {
            editGuardId = id
            detachForEditInternal(id)
        }
        fun endEdit(id: String) = main {
            if (editGuardId == id) editGuardId = null
        }
    }

    private val localBinder = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        prefs = getSharedPreferences("pulsar_queue", Context.MODE_PRIVATE)
        progressPrefs = ProgressStore.prefs(this)
        createChannel()
        mediaSession = MediaSession(this, "PULSAR")
        mediaSession.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { serviceScope.launch { resumePlayback() } }
            override fun onPause() { serviceScope.launch { pausePlayback() } }
            override fun onSkipToNext() { serviceScope.launch { nextInternal() } }
            override fun onSkipToPrevious() { serviceScope.launch { previousInternal() } }
            override fun onSeekTo(pos: Long) { serviceScope.launch { seekInternal(pos) } }
            override fun onStop() { serviceScope.launch { stopPlayback(clearPosition = false) } }
        })
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        serviceScope.launch {
            val app = application as PulsarApp
            var lastLanguage = app.languages.effective.value
            app.languages.effective.collect { language ->
                if (language != lastLanguage) {
                    lastLanguage = language
                    createChannel()
                    if (mutableState.value.queue.isNotEmpty()) updateSessionAndNotification()
                }
            }
        }
        serviceScope.launch {
            (application as PulsarApp).library.state.map { it.tracks }.distinctUntilChanged().collect { tracks ->
                reconcileLibrary(tracks)
                if (!restoreDone) restoreDone = restoreQueue(tracks)
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = localBinder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        if (!mutableState.value.playing) {
            handler.postDelayed({
                if (!mutableState.value.playing && foreground) {
                    val empty = mutableState.value.queue.isEmpty()
                    stopForeground(if (empty) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
                    foreground = false
                    if (empty) notificationManager.cancel(NOTIFICATION_ID)
                }
            }, 2_000L)
        }
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> serviceScope.launch { toggleInternal() }
            ACTION_NEXT -> serviceScope.launch { nextInternal() }
            ACTION_PREVIOUS -> serviceScope.launch { previousInternal() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        cancelPendingOpen()
        handler.removeCallbacksAndMessages(null)
        positionJob?.cancel()
        releasePlayer()
        try {
            libVLC?.release()
        } catch (_: Exception) {
        }
        libVLC = null
        abandonFocus()
        releaseWakeLock()
        mediaSession.isActive = false
        mediaSession.release()
        try {
            unregisterReceiver(noisyReceiver)
        } catch (_: Exception) {
        }
        persistExecutor.shutdown()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun main(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    private fun detachForEditInternal(id: String) {
        if (mutableState.value.current?.id != id) return
        pausePlayback()
        cancelPendingOpen()
        releasePlayer()
        updateSessionAndNotification()
    }

    private fun adoptRestoredInternal(now: Now, originalIds: List<String>) {
        if (mutableState.value.queue.isNotEmpty() || now.queue.isEmpty() || mediaPlayer != null) return
        val byId = now.queue.associateBy { it.id }
        val aliases = (application as PulsarApp).library.idAliases()
        val reverse = aliases.entries.associate { it.value to it.key }
        originalQueue = originalIds.mapNotNull { savedId ->
            byId[savedId]
                ?: aliases[savedId]?.let(byId::get)
                ?: reverse[savedId]?.let(byId::get)
        }.ifEmpty { now.queue }
        restoreDone = true
        mutableState.value = now.copy(playing = false, sleepUntil = 0L)
        updateSessionAndNotification()
    }

    private fun playQueueInternal(tracks: List<Track>, index: Int, shuffle: Boolean) {
        if (tracks.isEmpty()) return
        originalQueue = tracks.toList()
        val initial = if (shuffle) {
            QueueRules.shuffled(tracks, index.coerceIn(0, tracks.lastIndex), Random.Default)
        } else {
            tracks to index.coerceIn(0, tracks.lastIndex)
        }
        failures = 0
        mutableState.value = mutableState.value.copy(
            queue = initial.first,
            index = initial.second,
            positionMs = 0L,
            durationMs = initial.first.getOrNull(initial.second)?.durationMs ?: 0L,
            shuffle = shuffle,
            playing = false
        )
        persistStructure()
        startCurrent(0L, true)
    }

    private fun toggleInternal() {
        if (mutableState.value.playing) pausePlayback() else resumePlayback()
    }

    private fun resumePlayback() {
        val current = mutableState.value.current ?: return
        if (current.id == editGuardId) return
        if (mediaPlayer == null) {
            startCurrent(mutableState.value.positionMs, true)
            return
        }
        if (!prepareOutput()) return
        try {
            mediaPlayer?.play()
            mutableState.value = mutableState.value.copy(playing = true)
            acquireWakeLock()
            startPositionUpdates()
            updateSessionAndNotification()
            persistPosition()
        } catch (_: Exception) {
            mutableState.value.current?.let(::broken)
        }
    }

    private fun pausePlayback(abandonAudioFocus: Boolean = true) {
        cancelPendingOpen()
        val player = mediaPlayer
        if (!mutableState.value.playing && player?.isPlaying != true) {
            if (abandonAudioFocus) abandonFocus()
            return
        }
        val position = try {
            player?.time ?: mutableState.value.positionMs
        } catch (_: Exception) {
            mutableState.value.positionMs
        }
        try {
            if (player != null && !playerStarted) releasePlayer()
            else if (player?.isPlaying == true) player.pause()
        } catch (_: Exception) {
        }
        mutableState.value = mutableState.value.copy(playing = false, positionMs = position)
        positionJob?.cancel()
        releaseWakeLock()
        if (abandonAudioFocus) abandonFocus()
        if (foreground) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
        }
        updateSessionAndNotification()
        persistPosition()
    }

    private fun nextInternal() {
        val now = mutableState.value
        val target = QueueRules.manualNext(now.queue.size, now.index) ?: return
        failures = 0
        switchTrack(target, now.playing)
    }

    private fun previousInternal() {
        val now = mutableState.value
        val (target, restart) = QueueRules.manualPrevious(now.queue.size, now.index, now.positionMs)
        failures = 0
        if (restart) {
            seekInternal(0L)
        } else {
            switchTrack(target, now.playing)
        }
    }

    private fun switchTrack(index: Int, play: Boolean) {
        val track = mutableState.value.queue.getOrNull(index) ?: return
        cancelPendingOpen()
        if (!play) releasePlayer()
        mutableState.value = mutableState.value.copy(
            index = index,
            positionMs = 0L,
            durationMs = track.durationMs,
            playing = false
        )
        persistStructure()
        if (play) startCurrent(0L, true) else updateSessionAndNotification()
    }

    private fun seekInternal(ms: Long) {
        val position = ms.coerceAtLeast(0L)
        try {
            mediaPlayer?.time = position
        } catch (_: Exception) {
        }
        mutableState.value = mutableState.value.copy(positionMs = position)
        updateSessionAndNotification()
        persistPosition()
    }

    private fun shuffleInternal() {
        val now = mutableState.value
        if (now.queue.isEmpty()) return
        if (!now.shuffle) {
            if (originalQueue.isEmpty()) originalQueue = now.queue
            val (queue, index) = QueueRules.shuffled(now.queue, now.index, Random.Default)
            mutableState.value = now.copy(queue = queue, index = index, shuffle = true)
        } else {
            val (queue, index) = QueueRules.restoreOrder(originalQueue, now.queue, now.index)
            mutableState.value = now.copy(queue = queue, index = index, shuffle = false)
        }
        persistStructure()
        updateSessionAndNotification()
    }

    private fun repeatInternal() {
        mutableState.value = mutableState.value.copy(loop = QueueRules.nextLoop(mutableState.value.loop))
        persistStructure()
        updateSessionAndNotification()
    }

    private fun sleepInternal(minutes: Int) {
        handler.removeCallbacks(sleepRunnable)
        if (minutes <= 0) {
            mutableState.value = mutableState.value.copy(sleepUntil = 0L)
        } else {
            val delayMs = minutes.toLong() * 60_000L
            val deadline = SystemClock.elapsedRealtime() + delayMs
            mutableState.value = mutableState.value.copy(sleepUntil = deadline)
            handler.postAtTime(sleepRunnable, SystemClock.uptimeMillis() + delayMs)
        }
        persistStructure()
    }

    private fun fireSleepTimer() {
        if (mutableState.value.sleepUntil == 0L) return
        mutableState.value = mutableState.value.copy(sleepUntil = 0L)
        persistStructure()
        pausePlayback()
        (application as? PulsarApp)?.let { app -> app.messages.tryEmit(app.languages.string(R.string.notification_sleep_stopped)) }
    }

    private fun selectInternal(index: Int) {
        if (index !in mutableState.value.queue.indices) return
        failures = 0
        mutableState.value = mutableState.value.copy(index = index, positionMs = 0L)
        persistStructure()
        startCurrent(0L, true)
    }

    private fun removeInternal(index: Int) {
        val now = mutableState.value
        val removed = now.queue.getOrNull(index) ?: return
        val occurrence = now.queue.take(index).count { it.id == removed.id }
        val newQueue = now.queue.toMutableList().apply { removeAt(index) }
        originalQueue = if (!now.shuffle) {
            newQueue.toList()
        } else {
            QueueRules.removeOccurrence(originalQueue, removed.id, occurrence)
        }
        if (newQueue.isEmpty()) {
            mutableState.value = now.copy(queue = emptyList(), index = 0, playing = false, positionMs = 0L)
            persistStructure()
            stopPlayback(clearPosition = true)
            return
        }
        val (nextIndex, currentRemoved) = QueueRules.removeIndex(now.queue.size, now.index, index)
        val wasPlaying = now.playing
        val nextTrack = newQueue.getOrNull(nextIndex)
        mutableState.value = now.copy(
            queue = newQueue,
            index = nextIndex,
            positionMs = if (currentRemoved) 0L else now.positionMs,
            durationMs = nextTrack?.durationMs ?: 0L
        )
        persistStructure()
        if (currentRemoved) {
            cancelPendingOpen()
            releasePlayer()
            mutableState.value = mutableState.value.copy(playing = false)
            if (wasPlaying) startCurrent(0L, true) else updateSessionAndNotification()
        } else {
            updateSessionAndNotification()
        }
    }

    private fun enqueueInternal(track: Track, next: Boolean) {
        val now = mutableState.value
        if (now.queue.isEmpty()) {
            playQueueInternal(listOf(track), 0, false)
            return
        }
        val insertAt = if (next) now.index + 1 else now.queue.size
        val queue = now.queue.toMutableList().apply { add(insertAt, track) }
        originalQueue = if (now.shuffle) originalQueue + track else queue.toList()
        mutableState.value = now.copy(
            queue = queue,
            index = QueueRules.insertedIndex(now.index, insertAt)
        )
        persistStructure()
    }

    private fun startCurrent(positionMs: Long, play: Boolean) {
        val track = mutableState.value.current ?: return
        if (track.id == editGuardId) {
            stopPlayback(clearPosition = false)
            return
        }
        cancelPendingOpen()
        if (!play) {
            releasePlayer()
            mutableState.value = mutableState.value.copy(playing = false, durationMs = track.durationMs)
            updateSessionAndNotification()
            return
        }
        if (!prepareOutput()) return
        releasePlayer()
        mutableState.value = mutableState.value.copy(playing = true, positionMs = positionMs, durationMs = track.durationMs)
        updateSessionAndNotification()
        val token = openGeneration
        serviceScope.launch(Dispatchers.IO) {
            val opened = try {
                val fd = contentResolver.openFileDescriptor(Uri.parse(track.id), "r")
                if (fd == null) {
                    OpenedFile(null, FileNotFoundException((application as PulsarApp).languages.string(R.string.notification_file_unavailable)))
                } else {
                    OpenedFile(fd, null)
                }
            } catch (e: FileNotFoundException) {
                OpenedFile(null, e)
            } catch (e: SecurityException) {
                OpenedFile(null, e)
            } catch (e: Exception) {
                OpenedFile(null, e)
            }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (token != openGeneration || mutableState.value.current?.id != track.id) {
                    try {
                        opened.fd?.close()
                    } catch (_: Exception) {
                    }
                    return@withContext
                }
                if (opened.error != null || opened.fd == null) {
                    broken(track)
                } else {
                    attachPlayer(track, opened.fd, positionMs)
                }
            }
        }
    }

    private fun attachPlayer(track: Track, fd: ParcelFileDescriptor, positionMs: Long) {
        descriptor = fd
        playerStarted = false
        try {
            val vlc = libVLC ?: LibVLC(this, arrayListOf("--no-video", "--no-video-title-show")).also { libVLC = it }
            val item = Media(vlc, fd.fileDescriptor)
            item.addOption(":no-video")
            if (positionMs > 0L) item.addOption(":start-time=${positionMs / 1000.0}")
            media = item
            val player = MediaPlayer(vlc)
            player.setEventListener { event ->
                if (mediaPlayer !== player) return@setEventListener
                val type = event.type
                if (type == MediaPlayer.Event.Playing) playerStarted = true
                if (type == MediaPlayer.Event.EndReached || type == MediaPlayer.Event.EncounteredError) {
                    handler.post {
                        if (mediaPlayer !== player) return@post
                        when (type) {
                            MediaPlayer.Event.EndReached -> endedInternal(player)
                            MediaPlayer.Event.EncounteredError -> mutableState.value.current?.let(::broken)
                        }
                    }
                }
            }
            mediaPlayer = player
            player.media = item
            player.play()
            acquireWakeLock()
            mutableState.value = mutableState.value.copy(
                playing = true,
                positionMs = positionMs,
                durationMs = track.durationMs
            )
            startPositionUpdates()
            updateSessionAndNotification()
            persistPosition()
        } catch (_: Exception) {
            releasePlayer()
            broken(track)
        }
    }

    private fun endedInternal(player: MediaPlayer) {
        val now = mutableState.value
        val noProgress = try {
            player.length <= 0L && player.time <= 0L && mutableState.value.positionMs <= 0L
        } catch (_: Exception) {
            false
        }
        if (noProgress) {
            now.current?.let(::broken)
            return
        }
        failures = 0
        val target = QueueRules.autoAdvance(now.queue.size, now.index, now.loop)
        if (target == null) {
            stopPlayback(clearPosition = true)
        } else {
            switchTrack(target, true)
        }
    }

    private fun broken(track: Track) {
        failures++
        (application as? PulsarApp)?.let { app -> app.messages.tryEmit(app.languages.string(R.string.playback_failed_track, track.stem)) }
        cancelPendingOpen()
        releasePlayer()
        val now = mutableState.value
        if (now.queue.isEmpty() || failures >= now.queue.size) {
            (application as? PulsarApp)?.let { app -> app.messages.tryEmit(app.languages.string(R.string.playback_failed_queue)) }
            stopPlayback(clearPosition = false)
            return
        }
        val target = QueueRules.manualNext(now.queue.size, now.index) ?: run {
            stopPlayback(clearPosition = false)
            return
        }
        mutableState.value = now.copy(
            index = target,
            positionMs = 0L,
            durationMs = now.queue.getOrNull(target)?.durationMs ?: 0L,
            playing = false
        )
        persistStructure()
        startCurrent(0L, true)
    }

    private fun stopPlayback(clearPosition: Boolean) {
        cancelPendingOpen()
        releasePlayer()
        abandonFocus()
        releaseWakeLock()
        positionJob?.cancel()
        handler.removeCallbacks(sleepRunnable)
        mutableState.value = mutableState.value.copy(
            playing = false,
            positionMs = if (clearPosition) 0L else mutableState.value.positionMs,
            sleepUntil = 0L
        )
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        updateSessionAndNotification()
        if (clearPosition) notificationManager.cancel(NOTIFICATION_ID)
        persistPosition()
        stopSelf()
    }

    private fun prepareOutput(): Boolean {
        ensureForeground()
        if (requestFocus()) return true
        focusDeniedCleanup()
        return false
    }

    private fun focusDeniedCleanup() {
        focusRequest = null
        focusGranted = false
        cancelPendingOpen()
        releasePlayer()
        mutableState.value = mutableState.value.copy(playing = false)
        if (foreground) {
            stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
        }
        (application as? PulsarApp)?.let { app -> app.messages.tryEmit(app.languages.string(R.string.audio_focus_busy)) }
        updateSessionAndNotification()
        persistPosition()
    }

    private fun ensureForeground() {
        if (!foreground) {
            startForeground(NOTIFICATION_ID, buildNotification())
            foreground = true
        } else {
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun requestFocus(): Boolean {
        if (focusGranted && focusRequest != null) return true
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener, handler)
            .setAcceptsDelayedFocusGain(false)
            .build()
        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusRequest = if (granted) request else null
        focusGranted = granted
        return granted
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        focusGranted = false
        focusResume = false
        ducked = false
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pulsar:playback").apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun startPositionUpdates() {
        positionJob?.cancel()
        positionJob = serviceScope.launch {
            var lastPersist = SystemClock.elapsedRealtime()
            var lastSessionPublish = 0L
            while (isActive) {
                val visible = ((application as? PulsarApp)?.foregroundActivities?.get() ?: 0) > 0
                val deadline = mutableState.value.sleepUntil
                if (deadline > 0L && SystemClock.elapsedRealtime() >= deadline) fireSleepTimer()
                val player = mediaPlayer
                if (player != null && mutableState.value.playing) {
                    try {
                        val streamPosition = player.time.coerceAtLeast(0L)
                        val requestedPosition = mutableState.value.positionMs
                        if (requestedPosition == 0L || streamPosition > 0L || player.position > 0f) {
                            val length = player.length
                            mutableState.value = mutableState.value.copy(
                                positionMs = streamPosition,
                                durationMs = if (length > 0) length else mutableState.value.current?.durationMs ?: 0L
                            )
                        }
                        if (streamPosition > 1_000L) failures = 0
                        val tick = SystemClock.elapsedRealtime()
                        if (tick - lastPersist >= 10_000L) {
                            lastPersist = tick
                            persistPosition()
                        }
                        if (tick - lastSessionPublish >= 1_000L) {
                            lastSessionPublish = tick
                            updatePlaybackState()
                        }
                    } catch (_: Exception) {
                    }
                }
                delay(if (visible) 250L else 1_000L)
            }
        }
    }

    private fun releasePlayer() {
        val player = mediaPlayer
        if (player != null) {
            try {
                player.setEventListener(null)
            } catch (_: Exception) {
            }
            try {
                player.stop()
            } catch (_: Exception) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null
        playerStarted = false
        try {
            media?.release()
        } catch (_: Exception) {
        }
        media = null
        try {
            descriptor?.close()
        } catch (_: Exception) {
        }
        descriptor = null
    }

    private fun cancelPendingOpen() {
        openGeneration++
    }

    private fun updateSessionAndNotification() {
        val now = mutableState.value
        val track = now.current
        if (now.queue.isEmpty() || track == null) {
            mediaSession.isActive = false
            notificationManager.cancel(NOTIFICATION_ID)
            if (foreground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                foreground = false
            }
            return
        }
        mediaSession.isActive = true
        mediaSession.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.stem)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, now.durationMs)
                .build()
        )
        updatePlaybackState()
        if (now.playing) {
            ensureForeground()
        } else {
            notificationManager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun updatePlaybackState() {
        if (mutableState.value.queue.isEmpty()) return
        val state = if (mutableState.value.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        mediaSession.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .setState(state, mutableState.value.positionMs, 1f, SystemClock.elapsedRealtime())
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val track = mutableState.value.current
        val playPauseIcon = if (mutableState.value.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pulsar)
            .setContentTitle(track?.stem ?: "PULSAR")
            .setContentText(track?.artist?.ifBlank { (application as PulsarApp).languages.string(R.string.local_file) } ?: (application as PulsarApp).languages.string(R.string.notification_channel_playback))
            .setContentIntent(launch)
            .setOnlyAlertOnce(true)
            .setOngoing(mutableState.value.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    (application as PulsarApp).languages.string(R.string.previous),
                    serviceAction(ACTION_PREVIOUS, 1)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, playPauseIcon),
                    (application as PulsarApp).languages.string(if (mutableState.value.playing) R.string.pause else R.string.play),
                    serviceAction(ACTION_PLAY_PAUSE, 2)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    (application as PulsarApp).languages.string(R.string.forward),
                    serviceAction(ACTION_NEXT, 3)
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun serviceAction(action: String, request: Int): PendingIntent =
        PendingIntent.getService(
            this,
            request,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun createChannel() {
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, (application as PulsarApp).languages.string(R.string.notification_channel_playback), NotificationManager.IMPORTANCE_LOW).apply {
                description = (application as PulsarApp).languages.string(R.string.notification_channel_desc)
                setShowBadge(false)
            }
        )
    }

    private fun reconcileLibrary(tracks: List<Track>) {
        val now = mutableState.value
        if (now.queue.isEmpty()) return
        val byId = tracks.associateBy { it.id }
        val aliases = (application as PulsarApp).library.idAliases()
        val reverse = aliases.entries.associate { it.value to it.key }
        val queue = now.queue.map { visibleTrack(it.id, byId, aliases, reverse) ?: it }
        val originals = originalQueue.map { visibleTrack(it.id, byId, aliases, reverse) ?: it }
        if (queue != now.queue || originals != originalQueue) {
            originalQueue = originals
            mutableState.value = now.copy(
                queue = queue,
                durationMs = queue.getOrNull(now.index)?.durationMs ?: now.durationMs
            )
            persistStructure()
            updateSessionAndNotification()
        }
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

    private fun restoreQueue(tracks: List<Track>): Boolean {
        val ids = prefs.getString(KEY_IDS, "[]").jsonStrings()
        if (ids.isEmpty()) return true
        val byId = tracks.associateBy { it.id }
        val aliases = (application as PulsarApp).library.idAliases()
        val reverse = aliases.entries.associate { it.value to it.key }
        val originalIds = prefs.getString(KEY_ORIGINAL_IDS, "[]").jsonStrings()
        val queue = ids.map { visibleTrack(it, byId, aliases, reverse) ?: placeholderTrack(it) }
        originalQueue = originalIds.map { visibleTrack(it, byId, aliases, reverse) ?: placeholderTrack(it) }.ifEmpty { queue }
        val index = prefs.getInt(KEY_INDEX, 0).coerceIn(0, queue.lastIndex)
        mutableState.value = Now(
            queue = queue,
            index = index,
            playing = false,
            positionMs = ProgressStore.read(prefs, progressPrefs, queue, index),
            durationMs = queue.getOrNull(index)?.durationMs ?: 0L,
            shuffle = prefs.getBoolean(KEY_SHUFFLE, false),
            loop = Loop.entries.getOrElse(prefs.getInt(KEY_LOOP, 0)) { Loop.OFF },
            sleepUntil = 0L
        )
        persistExecutor.execute {
            prefs.edit().remove(KEY_SLEEP).commit()
        }
        updateSessionAndNotification()
        return true
    }

    private fun persistStructure() {
        val now = mutableState.value
        val originals = originalQueue
        persistExecutor.execute {
            val ids = JSONArray(now.queue.map { it.id }).toString()
            val originalIds = JSONArray(originals.map { it.id }).toString()
            prefs.edit()
                .putString(KEY_IDS, ids)
                .putString(KEY_ORIGINAL_IDS, originalIds)
                .putInt(KEY_INDEX, now.index)
                .remove(KEY_POSITION)
                .putBoolean(KEY_SHUFFLE, now.shuffle)
                .putInt(KEY_LOOP, now.loop.ordinal)
                .putLong(KEY_SLEEP, now.sleepUntil)
                .commit()
            ProgressStore.write(progressPrefs, now.current, now.index, now.positionMs)
        }
    }

    private fun persistPosition() {
        val now = mutableState.value
        persistExecutor.execute {
            ProgressStore.write(progressPrefs, now.current, now.index, now.positionMs)
        }
    }

    private fun String?.jsonStrings(): List<String> = try {
        val array = JSONArray(this ?: "[]")
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i)
                if (item.isNotBlank()) add(item)
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    companion object {
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_PLAY_PAUSE = "dev.pulsar.player.action.PLAY_PAUSE"
        private const val ACTION_NEXT = "dev.pulsar.player.action.NEXT"
        private const val ACTION_PREVIOUS = "dev.pulsar.player.action.PREVIOUS"
        private const val KEY_IDS = "ids"
        private const val KEY_ORIGINAL_IDS = "original_ids"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_LOOP = "loop"
        private const val KEY_SLEEP = "sleep"
    }
}
