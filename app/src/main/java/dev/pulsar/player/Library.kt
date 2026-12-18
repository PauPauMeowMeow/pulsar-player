package dev.pulsar.player

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class Library(private val app: PulsarApp) {
    private val prefs = app.getSharedPreferences("pulsar_library", Context.MODE_PRIVATE)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(
        LibraryState(
            playlists = loadPlaylists(),
            favorites = loadFavorites(),
            reducedMotion = prefs.getBoolean(KEY_REDUCED, false),
            granted = readGranted()
        )
    )
    val state: StateFlow<LibraryState> = mutableState.asStateFlow()
    private val mutableArtistWriting = MutableStateFlow(false)
    val artistWriting: StateFlow<Boolean> = mutableArtistWriting.asStateFlow()

    private val scanning = AtomicBoolean(false)
    private val scanAgain = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    private val scanRunnable = Runnable { scanNow() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(scanRunnable)
            handler.postDelayed(scanRunnable, 700L)
        }
    }

    init {
        app.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            observer
        )
    }

    fun refresh() {
        scanNow()
    }

    fun refreshIfAccessChanged() {
        if (readGranted() != mutableState.value.granted) refresh()
    }

    fun setArtist(track: Track, value: String?): Int? {
        val artist = value?.let { normalizedArtist(it) ?: return R.string.artist_validation_error }
        synchronized(prefs) {
            val overrides = loadArtistOverrides().toMutableMap()
            if (artist == null || artist == track.sourceArtist) overrides.remove(track.id) else overrides[track.id] = artist
            saveArtistOverrides(overrides)
        }
        applyArtistState()
        return null
    }

    internal fun applyArtistState() {
        val overrides = synchronized(prefs) { loadArtistOverrides() }
        val tagArtists = synchronized(prefs) { loadArtistTagArtists() }
        mutableState.value = mutableState.value.copy(
            tracks = mutableState.value.tracks.map { it.withArtistState(overrides, tagArtists) }
        )
    }

    suspend fun writeArtist(track: Track, artist: String, approved: Boolean = false): EditResult {
        val normalized = normalizedArtist(artist)
            ?: return EditResult.Error(app.languages.string(R.string.artist_validation_error))
        if (!track.canWriteArtist()) return EditResult.Error(app.languages.string(R.string.tag_write_unsupported))
        val uri = Uri.parse(track.id)
        val access = withContext(Dispatchers.IO) {
            try {
                val descriptor = app.contentResolver.openFileDescriptor(uri, "rw")
                if (descriptor == null) EditResult.Error(app.languages.string(R.string.file_unwritable)) else {
                    descriptor.close()
                    null
                }
            } catch (e: android.app.RecoverableSecurityException) {
                if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else consentFor(uri, e)
            } catch (e: SecurityException) {
                if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else consentFor(uri, null)
            } catch (e: Exception) {
                EditResult.Error(app.languages.string(R.string.file_unwritable))
            }
        }
        if (access != null) return access
        return io.async {
            ArtistTags.writeMutex.withLock {
                mutableArtistWriting.value = true
                var prepared: StagedArtistEdit? = null
                var commitStarted = false
                try {
                    withContext(Dispatchers.Main.immediate) {
                        app.player.beginEdit(track.id)
                    }
                    prepared = ArtistTags.prepare(app, uri, track.extension, normalized, track.size)
                    if (ArtistTags.originalHash(app, uri) != prepared.originalHash) {
                        throw ArtistEditException(app.languages.string(R.string.source_changed_preparing))
                    }
                    commitStarted = true
                    ArtistTags.commit(app, uri, prepared)
                    withContext(Dispatchers.Main.immediate) {
                        synchronized(prefs) {
                            val overrides = loadArtistOverrides().toMutableMap()
                            overrides.remove(track.id)
                            saveArtistOverrides(overrides)
                            val writes = loadArtistTagArtists().toMutableMap()
                            writes[track.id] = normalized
                            saveArtistTagArtists(writes)
                            mutableState.value = mutableState.value.copy(
                                tracks = mutableState.value.tracks.map {
                                    if (it.id == track.id) it.copy(artist = normalized, sourceArtist = normalized) else it
                                }
                            )
                        }
                    }
                    EditResult.Done
                } catch (e: CancellationException) {
                    if (!commitStarted) ArtistTags.cancelPrepared(prepared)
                    throw e
                } catch (e: ArtistEditException) {
                    if (!commitStarted) ArtistTags.cancelPrepared(prepared)
                    EditResult.Error(e.message ?: app.languages.string(R.string.artist_write_failed))
                } catch (e: LinkageError) {
                    if (!commitStarted) ArtistTags.cancelPrepared(prepared)
                    EditResult.Error(app.languages.string(R.string.taglib_unavailable))
                } catch (e: Exception) {
                    if (!commitStarted) ArtistTags.cancelPrepared(prepared)
                    EditResult.Error(app.languages.string(R.string.artist_write_failed_reason, e.message ?: "I/O"))
                } finally {
                    mutableArtistWriting.value = false
                    withContext(NonCancellable + Dispatchers.Main.immediate) {
                        app.player.endEdit(track.id)
                    }
                }
            }
        }.await()
    }

    fun importFiles(uris: List<Uri>) {
        io.launch {
            val accepted = linkedMapOf<String, Track>()
            var rejected = 0
            val aliasUpdates = mutableMapOf<String, String>()
            for (uri in uris.distinct()) {
                if (uri.scheme != "content") {
                    rejected++
                    continue
                }
                try {
                    try {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {
                    }

                    val documentId = uri.toString()
                    val mediaUri = try {
                        MediaStore.getMediaUri(app, uri)
                    } catch (_: Exception) {
                        null
                    }
                    val indexed = mediaUri?.let { candidate ->
                        findIndexedEquivalent(candidate, mutableState.value.tracks.filter { it.volume.isNotBlank() })
                    }
                    val manual = if (indexed == null) readSafTrack(uri, uri)?.copy(id = documentId, volume = "", folder = "") else null
                    val track = indexed ?: manual
                    if (track == null) {
                        rejected++
                    } else {
                        accepted[documentId] = track
                        if (indexed != null) aliasUpdates[documentId] = indexed.id
                    }
                } catch (_: SecurityException) {
                    rejected++
                } catch (_: Exception) {
                    rejected++
                }
            }
            if (accepted.isNotEmpty() || aliasUpdates.isNotEmpty()) {
                synchronized(prefs) {
                    if (accepted.isNotEmpty()) {
                        val stored = loadImportedIds().toMutableSet()
                        stored += accepted.keys
                        saveImportedIds(stored)
                    }
                    if (aliasUpdates.isNotEmpty()) {
                        val currentAliases = loadAliases().toMutableMap()
                        currentAliases.putAll(aliasUpdates)
                        saveAliases(currentAliases)
                    }
                }
            }
            if (rejected > 0) app.messages.tryEmit(app.languages.string(R.string.import_failed_count, rejected))
            if (accepted.isNotEmpty()) scanNow()
        }
    }

    suspend fun edit(track: Track, newName: String, folder: String, approved: Boolean = false): EditResult =
        withContext(Dispatchers.IO) {
            val validation = validateEdit(track, newName, folder, mutableState.value.tracks)
            if (validation != null) return@withContext EditResult.Error(app.languages.string(validation))
            if (newName == track.name && folder == track.folder) return@withContext EditResult.Done
            if (hasPhysicalCollision(track, newName, folder)) {
                return@withContext EditResult.Error(app.languages.string(R.string.error_file_collision))
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
                if (!folder.equals(track.folder, ignoreCase = true)) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                }
            }
            val uri = Uri.parse(track.id)
            try {
                val rows = app.contentResolver.update(uri, values, null, null)
                if (rows <= 0) {
                    EditResult.Error(app.languages.string(R.string.file_not_found_or_forbidden))
                } else {
                    scanNow()
                    EditResult.Done
                }
            } catch (e: android.app.RecoverableSecurityException) {
                if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else consentFor(uri, e)
            } catch (e: SecurityException) {
                if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else consentFor(uri, null)
            } catch (e: Exception) {
                EditResult.Error(app.languages.string(R.string.file_edit_failed_reason, e.message ?: "I/O"))
            }
        }

    fun favorite(id: String) {
        val updated = mutableState.value.favorites.toMutableSet()
        if (!updated.add(id)) updated.remove(id)
        saveFavorites(updated)
        mutableState.value = mutableState.value.copy(favorites = updated)
    }

    fun createPlaylist(name: String, trackId: String? = null): Int? {
        val playlists = mutableState.value.playlists
        val error = normalizedUniquePlaylistName(name, playlists)
        if (error != null) {
            app.messages.tryEmit(app.languages.string(error))
            return error
        }
        val playlist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            ids = if (trackId == null) emptyList() else listOf(trackId)
        )
        val updated = playlists + playlist
        savePlaylists(updated)
        mutableState.value = mutableState.value.copy(playlists = updated)
        return null
    }

    fun renamePlaylist(id: String, name: String): Int? {
        val playlists = mutableState.value.playlists
        val error = normalizedUniquePlaylistName(name, playlists, ignoreId = id)
        if (error != null) {
            app.messages.tryEmit(app.languages.string(error))
            return error
        }
        val updated = playlists.map { if (it.id == id) it.copy(name = name.trim()) else it }
        savePlaylists(updated)
        mutableState.value = mutableState.value.copy(playlists = updated)
        return null
    }

    fun deletePlaylist(id: String) {
        val updated = mutableState.value.playlists.filterNot { it.id == id }
        savePlaylists(updated)
        mutableState.value = mutableState.value.copy(playlists = updated)
    }

    fun membership(playlistId: String, trackId: String, include: Boolean) {
        val updated = mutableState.value.playlists.map {
            if (it.id == playlistId) it.copy(ids = membershipToggled(it.ids, trackId, include)) else it
        }
        savePlaylists(updated)
        mutableState.value = mutableState.value.copy(playlists = updated)
    }

    fun reorderPlaylist(playlistId: String, orderedIds: List<String>) {
        val updated = mutableState.value.playlists.map {
            if (it.id == playlistId && reorderMatches(it.ids, orderedIds)) it.copy(ids = orderedIds) else it
        }
        savePlaylists(updated)
        mutableState.value = mutableState.value.copy(playlists = updated)
    }

    suspend fun deleteTrackFile(track: Track, approved: Boolean = false): EditResult {
        if (track.volume.isBlank()) return EditResult.Error(app.languages.string(R.string.delete_track_unsupported))
        return deleteTrackById(track.id, approved)
    }

    suspend fun deleteTrackById(id: String, approved: Boolean = false): EditResult = withContext(Dispatchers.IO) {
        val uri = Uri.parse(id)
        withContext(Dispatchers.Main.immediate) {
            app.player.beginEdit(id)
        }
        try {
            var deleted = false
            var outcome: EditResult? = null
            try {
                val rows = app.contentResolver.delete(uri, null, null)
                deleted = rows > 0
                if (!deleted) outcome = EditResult.Error(app.languages.string(R.string.file_not_found_or_forbidden))
            } catch (e: android.app.RecoverableSecurityException) {
                outcome = if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else deleteConsentFor(uri, e)
            } catch (e: SecurityException) {
                outcome = if (approved) EditResult.Error(app.languages.string(R.string.file_change_denied)) else deleteConsentFor(uri, null)
            } catch (e: Exception) {
                outcome = EditResult.Error(app.languages.string(R.string.delete_track_failed_reason, e.message ?: "I/O"))
            }
            if (!deleted && approved && outcome is EditResult.Error && !mediaRowExists(uri)) {
                deleted = true
                outcome = null
            }
            if (deleted) {
                purgeTrackReferences(id)
                withContext(Dispatchers.Main.immediate) {
                    app.player.removeTrackEverywhere(id)
                }
                scanNow()
                EditResult.Done
            } else {
                outcome ?: EditResult.Error(app.languages.string(R.string.file_not_found_or_forbidden))
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                app.player.endEdit(id)
            }
        }
    }

    private fun mediaRowExists(uri: Uri): Boolean = try {
        app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
    } catch (_: Exception) {
        true
    }

    private fun purgeTrackReferences(id: String) {
        synchronized(prefs) {
            val favorites = loadFavorites().filterNot { it == id }.toSet()
            saveFavorites(favorites)
            val playlists = loadPlaylists().map { it.copy(ids = it.ids.filterNot { entry -> entry == id }) }
            savePlaylists(playlists)
            saveArtistOverrides(loadArtistOverrides().filterKeys { it != id })
            saveArtistTagArtists(loadArtistTagArtists().filterKeys { it != id })
            saveImportedIds(loadImportedIds().filterNot { it == id }.toSet())
            mutableState.value = mutableState.value.copy(favorites = favorites, playlists = playlists)
        }
    }

    private fun deleteConsentFor(uri: Uri, recoverable: android.app.RecoverableSecurityException?): EditResult {
        if (Build.VERSION.SDK_INT >= 30) {
            return try {
                val pending = MediaStore.createDeleteRequest(app.contentResolver, listOf(uri))
                EditResult.Consent(pending.intentSender)
            } catch (_: Exception) {
                EditResult.Error(app.languages.string(R.string.consent_request_failed))
            }
        }
        val sender = recoverable?.userAction?.actionIntent?.intentSender
        return if (sender != null) EditResult.Consent(sender) else EditResult.Error(app.languages.string(R.string.consent_required))
    }

    fun reducedMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCED, enabled).apply()
        mutableState.value = mutableState.value.copy(reducedMotion = enabled)
    }

    internal fun idAliases(): Map<String, String> = synchronized(prefs) { loadAliases() }

    private fun scanNow() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { scanNow() }
            return
        }
        if (!scanning.compareAndSet(false, true)) {
            scanAgain.set(true)
            return
        }
        val grantedAtStart = readGranted()
        mutableState.value = mutableState.value.copy(loading = true, granted = grantedAtStart)
        io.launch {
            var granted = grantedAtStart
            var scan: ImportScan? = null
            var tracks: List<Track>? = null
            try {
                granted = readGranted()
                val indexed = if (granted) queryIndexedAudio() else emptyList()
                reconcileArtistTagWrites(indexed)
                val completed = readImportedTracks(indexed)
                scan = completed
                tracks = (indexed + completed.tracks).distinctBy { it.id }.sortedWith(
                    compareBy(String.CASE_INSENSITIVE_ORDER, Track::name).thenBy { it.id }
                )
            } catch (e: Exception) {
                app.messages.tryEmit(app.languages.string(R.string.library_update_failed_reason, e.message ?: "I/O"))
            } finally {
                val completedScan = scan
                val completedTracks = tracks
                withContext(Dispatchers.Main) {
                    if (completedScan != null && completedTracks != null) {
                        applyIdResolution(completedScan.idResolution)
                        val overrides = synchronized(prefs) { loadArtistOverrides() }
                        val tagArtists = synchronized(prefs) { loadArtistTagArtists() }
                        mutableState.value = mutableState.value.copy(
                            tracks = completedTracks.map { it.withArtistState(overrides, tagArtists) }
                        )
                    }
                    mutableState.value = mutableState.value.copy(loading = false, granted = granted)
                    scanning.set(false)
                    if (scanAgain.compareAndSet(true, false)) scanNow()
                }
            }
        }
    }

    private fun queryIndexedAudio(): List<Track> {
        val result = linkedMapOf<String, Track>()
        val volumes = MediaStore.getExternalVolumeNames(app)
        for (volume in volumes) {
            val collection = MediaStore.Audio.Media.getContentUri(volume)
            val includeSampleColumns = hasAudioSampleColumns()
            try {
                queryVolume(collection, volume, includeSampleColumns).forEach { result[it.id] = it }
            } catch (e: IllegalArgumentException) {
                if (includeSampleColumns) {
                    try {
                        queryVolume(collection, volume, includeSampleColumns = false).forEach { result[it.id] = it }
                    } catch (retry: Exception) {
                        surfaceScanError(volume, retry)
                    }
                } else {
                    surfaceScanError(volume, e)
                }
            } catch (e: Exception) {
                surfaceScanError(volume, e)
            }
        }
        return result.values.toList()
    }

    private fun queryVolume(collection: Uri, volume: String, includeSampleColumns: Boolean): List<Track> {
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.TITLE,
            MediaStore.Audio.AudioColumns.ARTIST,
            MediaStore.Audio.AudioColumns.ALBUM,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= 30) projection += MediaStore.MediaColumns.BITRATE
        if (includeSampleColumns) {
            projection += MediaStore.Audio.AudioColumns.SAMPLERATE
            projection += MediaStore.Audio.AudioColumns.BITS_PER_SAMPLE
        }
        val tracks = mutableListOf<Track>()
        app.contentResolver.query(
            collection,
            projection.toTypedArray(),
            null,
            null,
            MediaStore.MediaColumns.DATE_ADDED + " DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val folderCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val bitrateCol = cursor.getColumnIndex(MediaStore.MediaColumns.BITRATE)
            val sampleCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.SAMPLERATE)
            val bitsCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.BITS_PER_SAMPLE)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                val id = ContentUris.withAppendedId(collection, cursor.getLong(idCol)).toString()
                tracks += Track(
                    id = id,
                    name = name,
                    artist = cursor.getString(artistCol).orEmpty().takeUnless { it == "<unknown>" }.orEmpty(),
                    album = cursor.getString(albumCol).orEmpty(),
                    folder = cursor.getString(folderCol).orEmpty().let { if (it.isBlank() || it.endsWith('/')) it else "$it/" },
                    durationMs = cursor.getLong(durationCol),
                    size = cursor.getLong(sizeCol),
                    added = cursor.getLong(addedCol),
                    volume = volume,
                    title = cursor.getString(titleCol).orEmpty(),
                    bitrate = if (bitrateCol >= 0 && !cursor.isNull(bitrateCol)) cursor.getInt(bitrateCol) else 0,
                    sampleRate = if (sampleCol >= 0 && !cursor.isNull(sampleCol)) cursor.getInt(sampleCol) else 0,
                    bits = if (bitsCol >= 0 && !cursor.isNull(bitsCol)) cursor.getInt(bitsCol) else 0
                )
            }
        }
        return tracks
    }

    private fun surfaceScanError(volume: String, error: Exception) {
        app.messages.tryEmit(app.languages.string(R.string.storage_scan_failed_reason, volume, error.message ?: "I/O"))
    }

    private data class ImportScan(
        val tracks: List<Track>,
        val idResolution: Map<String, String>
    )

    private fun readImportedTracks(indexed: List<Track>): ImportScan {
        val ids = synchronized(prefs) { loadImportedIds() }
        val aliases = synchronized(prefs) { loadAliases() }
        val aliasUpdates = mutableMapOf<String, String>()
        val resolution = mutableMapOf<String, String>()
        val tracks = mutableListOf<Track>()
        for (documentId in ids) {
            val uri = Uri.parse(documentId)
            if (uri.scheme != "content") continue
            val mediaUri = try {
                MediaStore.getMediaUri(app, uri)
            } catch (_: Exception) {
                null
            }
            val indexedMatch = mediaUri?.let { findIndexedEquivalent(it, indexed) }
            if (indexedMatch != null) {
                if (aliases[documentId] != indexedMatch.id) aliasUpdates[documentId] = indexedMatch.id
                resolution[documentId] = indexedMatch.id
            } else {
                val manual = try {
                    readSafTrack(uri, uri)?.copy(id = documentId, volume = "", folder = "")
                } catch (_: Exception) {
                    null
                }
                if (manual != null) {
                    tracks += manual
                    aliases[documentId]?.let { mediaId -> resolution[mediaId] = documentId }
                }
            }
        }
        if (aliasUpdates.isNotEmpty()) {
            synchronized(prefs) {
                val currentAliases = loadAliases().toMutableMap()
                currentAliases.putAll(aliasUpdates)
                saveAliases(currentAliases)
            }
        }
        return ImportScan(tracks, resolution)
    }

    private fun findIndexedEquivalent(mediaUri: Uri, indexed: List<Track>): Track? {
        val mediaId = runCatching { ContentUris.parseId(mediaUri) }.getOrNull() ?: return null
        val volume = mediaVolumeSelector(mediaUri)
        return indexed.firstOrNull { track ->
            val trackId = runCatching { ContentUris.parseId(Uri.parse(track.id)) }.getOrNull()
            trackId == mediaId && (volume == null || track.volume == volume)
        }
    }

    private fun mediaVolumeSelector(uri: Uri): String? {
        val first = uri.pathSegments.firstOrNull() ?: return null
        return if (first == MediaStore.VOLUME_EXTERNAL) null else first
    }

    private fun reconcileArtistTagWrites(indexed: List<Track>) {
        synchronized(prefs) {
            val writes = loadArtistTagArtists().toMutableMap()
            if (writes.isEmpty()) return
            var changed = false
            indexed.forEach { track ->
                if (writes[track.id] != null && track.artist == writes[track.id]) {
                    writes.remove(track.id)
                    changed = true
                }
            }
            if (changed) saveArtistTagArtists(writes)
        }
    }

    private fun applyIdResolution(resolution: Map<String, String>) {
        if (resolution.isEmpty()) return
        synchronized(prefs) {
            val overrides = remappedArtistKeys(loadArtistOverrides(), resolution)
            if (overrides != loadArtistOverrides()) saveArtistOverrides(overrides)
            val tagArtists = remappedArtistKeys(loadArtistTagArtists(), resolution)
            if (tagArtists != loadArtistTagArtists()) saveArtistTagArtists(tagArtists)
        }
        val current = mutableState.value
        val favorites = current.favorites.map { resolution[it] ?: it }.toSet()
        var playlistsChanged = false
        val playlists = current.playlists.map { playlist ->
            val ids = playlist.ids.map { resolution[it] ?: it }.distinct()
            if (ids != playlist.ids) playlistsChanged = true
            playlist.copy(ids = ids)
        }
        if (favorites != current.favorites) saveFavorites(favorites)
        if (playlistsChanged) savePlaylists(playlists)
        mutableState.value = current.copy(favorites = favorites, playlists = playlists)
    }

    private fun readSafTrack(effective: Uri, metadataSource: Uri): Track? {
        try {
            app.contentResolver.openFileDescriptor(metadataSource, "r")?.close() ?: return null
        } catch (_: Exception) {
            return null
        }
        var name = ""
        var size = 0L
        app.contentResolver.query(metadataSource, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameCol = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameCol >= 0) name = cursor.getString(nameCol).orEmpty()
                if (sizeCol >= 0 && !cursor.isNull(sizeCol)) size = cursor.getLong(sizeCol)
            }
        }
        if (name.isBlank()) name = effective.lastPathSegment?.substringAfterLast('/').orEmpty()
        if (!looksAudio(metadataSource, name)) return null

        val retriever = MediaMetadataRetriever()
        var title = ""
        var artist = ""
        var album = ""
        var duration = 0L
        var bitrate = 0
        var sampleRate = 0
        var bits = 0
        try {
            retriever.setDataSource(app, metadataSource)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            if (Build.VERSION.SDK_INT >= 31) {
                sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                bits = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0
            }
        } catch (_: Exception) {
            if (!looksAudio(metadataSource, name)) return null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
        return Track(
            id = effective.toString(),
            name = name,
            artist = artist,
            album = album,
            folder = "",
            durationMs = duration,
            size = size,
            added = System.currentTimeMillis() / 1000L,
            volume = if (effective.authority == "media") volumeFromMediaUri(effective) else "",
            title = title,
            bitrate = bitrate,
            sampleRate = sampleRate,
            bits = bits
        )
    }

    private fun looksAudio(uri: Uri, name: String): Boolean {
        val type = try {
            app.contentResolver.getType(uri).orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (type.startsWith("audio/")) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    private fun volumeFromMediaUri(uri: Uri): String {
        val parts = uri.pathSegments
        return if (parts.size > 1 && parts[0] != "external") parts[0] else MediaStore.VOLUME_EXTERNAL
    }

    private fun hasPhysicalCollision(track: Track, newName: String, folder: String): Boolean {
        val collection = MediaStore.Files.getContentUri(track.volume)
        val ownId = runCatching { ContentUris.parseId(Uri.parse(track.id)) }.getOrDefault(-1L)
        return try {
            app.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                MediaStore.MediaColumns.DISPLAY_NAME + " = ? COLLATE NOCASE AND " +
                    MediaStore.MediaColumns.RELATIVE_PATH + " = ? COLLATE NOCASE",
                arrayOf(newName, folder),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getLong(0) != ownId) return@use true
                }
                false
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun consentFor(uri: Uri, recoverable: android.app.RecoverableSecurityException?): EditResult {
        if (Build.VERSION.SDK_INT >= 30) {
            return try {
                val pending = MediaStore.createWriteRequest(app.contentResolver, listOf(uri))
                EditResult.Consent(pending.intentSender)
            } catch (_: Exception) {
                EditResult.Error(app.languages.string(R.string.consent_request_failed))
            }
        }
        val sender = recoverable?.userAction?.actionIntent?.intentSender
        return if (sender != null) EditResult.Consent(sender) else EditResult.Error(app.languages.string(R.string.consent_required))
    }

    private fun hasAudioSampleColumns(): Boolean =
        Build.VERSION.SDK_INT >= 36 ||
            (Build.VERSION.SDK_INT >= 33 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 15)

    private fun readGranted(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadFavorites(): Set<String> = synchronized(prefs) {
        prefs.getString(KEY_FAVORITES, "[]").toStringArraySet()
    }

    private fun saveFavorites(values: Set<String>) {
        synchronized(prefs) {
            prefs.edit().putString(KEY_FAVORITES, JSONArray(values.toList()).toString()).apply()
        }
    }

    private fun loadImportedIds(): Set<String> =
        prefs.getString(KEY_IMPORTED, "[]").toStringArraySet()

    private fun saveImportedIds(values: Set<String>) {
        prefs.edit().putString(KEY_IMPORTED, JSONArray(values.toList()).toString()).apply()
    }

    private fun loadArtistOverrides(): Map<String, String> = loadStringMap(KEY_ARTIST_OVERRIDES)

    private fun saveArtistOverrides(values: Map<String, String>) {
        saveStringMap(KEY_ARTIST_OVERRIDES, values)
    }

    private fun loadArtistTagArtists(): Map<String, String> = loadStringMap(KEY_ARTIST_TAGS)

    private fun saveArtistTagArtists(values: Map<String, String>) {
        saveStringMap(KEY_ARTIST_TAGS, values)
    }

    private fun loadStringMap(key: String): Map<String, String> = try {
        val json = JSONObject(prefs.getString(key, "{}") ?: "{}")
        buildMap {
            for (itemKey in json.keys()) {
                val value = json.optString(itemKey)
                if (itemKey.isNotBlank() && value.isNotBlank()) put(itemKey, value)
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }

    private fun saveStringMap(key: String, values: Map<String, String>) {
        val json = JSONObject()
        values.forEach { (itemKey, value) -> json.put(itemKey, value) }
        prefs.edit().putString(key, json.toString()).apply()
    }

    private fun loadAliases(): Map<String, String> = try {
        val json = JSONObject(prefs.getString(KEY_ALIASES, "{}") ?: "{}")
        buildMap {
            for (key in json.keys()) {
                val value = json.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) put(key, value)
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }

    private fun saveAliases(values: Map<String, String>) {
        val json = JSONObject()
        values.forEach { (key, value) -> json.put(key, value) }
        prefs.edit().putString(KEY_ALIASES, json.toString()).apply()
    }

    private fun loadPlaylists(): List<Playlist> {
        return try {
            val array = JSONArray(prefs.getString(KEY_PLAYLISTS, "[]"))
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val idsArray = item.optJSONArray("ids") ?: JSONArray()
                    val ids = buildList {
                        for (j in 0 until idsArray.length()) add(idsArray.optString(j))
                    }.filter { it.isNotBlank() }
                    add(Playlist(item.optString("id"), item.optString("name"), ids))
                }
            }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun savePlaylists(values: List<Playlist>) {
        val array = JSONArray()
        values.forEach { playlist ->
            array.put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("ids", JSONArray(playlist.ids)))
        }
        synchronized(prefs) {
            prefs.edit().putString(KEY_PLAYLISTS, array.toString()).apply()
        }
    }

    private fun String?.toStringArraySet(): Set<String> = try {
        val array = JSONArray(this ?: "[]")
        buildSet {
            for (i in 0 until array.length()) {
                val item = array.optString(i)
                if (item.isNotBlank()) add(item)
            }
        }
    } catch (_: Exception) {
        emptySet()
    }

    private companion object {
        const val KEY_FAVORITES = "favorites"
        const val KEY_PLAYLISTS = "playlists"
        const val KEY_IMPORTED = "imported"
        const val KEY_ALIASES = "import_aliases"
        const val KEY_ARTIST_OVERRIDES = "artist_overrides"
        const val KEY_ARTIST_TAGS = "artist_tag_writes"
        const val KEY_REDUCED = "reduced_motion"
        val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "wave", "aif", "aiff", "aifc",
            "wma", "ape", "wv", "mka", "mpc", "mp+", "mpp", "dsf", "dff", "mid", "midi", "amr",
            "awb", "mod", "xm", "it", "s3m", "ra", "ram", "tta", "ac3", "eac3", "dts", "mlp"
        )
    }
}
