package dev.pulsar.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.view.HapticFeedbackConstants

enum class SortMode(@StringRes val label: Int) { NAME(R.string.sort_name), ARTIST(R.string.sort_artist), RECENT(R.string.sort_recent), DURATION(R.string.sort_duration) }

fun matchesQuery(track: Track, query: String): Boolean {
    if (query.isBlank()) return true
    val q = query.trim().lowercase()
    return listOf(track.name, track.title, track.artist, track.album, track.folder).any { it.lowercase().contains(q) }
}

fun sortedTracks(tracks: List<Track>, mode: SortMode, ascending: Boolean): List<Track> {
    val sorted = when (mode) {
        SortMode.NAME -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.stem })
        SortMode.ARTIST -> tracks.sortedWith { first, second ->
            val artist = String.CASE_INSENSITIVE_ORDER.compare(first.artist.ifBlank { "￿" }, second.artist.ifBlank { "￿" })
            if (artist != 0) artist else String.CASE_INSENSITIVE_ORDER.compare(first.stem, second.stem)
        }
        SortMode.RECENT -> tracks.sortedBy { it.added }
        SortMode.DURATION -> tracks.sortedBy { it.durationMs }
    }
    return if (ascending) sorted else sorted.reversed()
}

@Composable
fun LibraryScreen(
    app: PulsarApp,
    lib: LibraryState,
    now: Now,
    query: String,
    onQuery: (String) -> Unit,
    searchOpen: Boolean,
    onSearchOpen: (Boolean) -> Unit,
    onTrackMenu: (Track) -> Unit,
    onSettings: () -> Unit,
    bottomPadding: PaddingValues
) {
    var sortMode by rememberSaveable { mutableStateOf(SortMode.RECENT.name) }
    var ascending by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val mode = SortMode.entries.firstOrNull { it.name == sortMode } ?: SortMode.RECENT
    val visible = remember(lib.tracks, query, sortMode, ascending) {
        sortedTracks(lib.tracks.filter { matchesQuery(it, query) }, mode, ascending)
    }
    val visibleDuration = remember(visible) { totalDuration(visible) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 18.dp)
    ) {
        item {
            SectionHeader(text(R.string.tab_library)) {
                RoundIconButton(Icons.Rounded.Search, text(R.string.search), {
                    onSearchOpen(!searchOpen)
                    if (searchOpen) onQuery("")
                }, selected = searchOpen || query.isNotBlank())
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Rounded.Tune, text(R.string.settings), onSettings)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(countText(R.plurals.tracks_count, visible.size) + " · " + visibleDuration, color = Muted, fontSize = 14.sp)
                Spacer(Modifier.width(12.dp))
                LoadingLine(lib.loading)
            }
            if (searchOpen) {
                Spacer(Modifier.height(10.dp))
                SearchField(query, onQuery)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GradientButton(
                    text(R.string.listen),
                    {
                        if (visible.isNotEmpty()) {
                            app.player.play(visible, 0)
                        }
                    },
                    Modifier.weight(1f),
                    Icons.Rounded.PlayArrow,
                    enabled = visible.isNotEmpty()
                )
                Spacer(Modifier.width(10.dp))
                RoundIconButton(Icons.Rounded.Shuffle, text(R.string.shuffle_library), {
                    if (visible.isNotEmpty()) {
                        app.player.play(visible, Random.nextInt(visible.size), true)
                    }
                }, enabled = visible.isNotEmpty())
                Spacer(Modifier.width(10.dp))
                Box {
                    RoundIconButton(Icons.AutoMirrored.Rounded.Sort, text(R.string.sort_label, text(mode.label)), { sortMenu = true }, selected = mode != SortMode.RECENT)
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        SortMode.entries.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(text(item.label), color = if (item == mode) Peach else Ice)
                                        Spacer(Modifier.weight(1f))
                                        if (item == mode) Text(if (ascending) "↑" else "↓", color = Coral)
                                    }
                                },
                                onClick = {
                                    if (item == mode) ascending = !ascending
                                    else {
                                        sortMode = item.name
                                        ascending = item != SortMode.RECENT
                                    }
                                    sortMenu = false
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text(mode.label) + " · " + text(if (ascending) R.string.ascending else R.string.descending),
                color = Muted.copy(alpha = 0.75f),
                fontSize = 12.sp
            )
            Spacer(Modifier.height(9.dp))
        }
        itemsIndexed(visible, key = { _, track -> track.id }) { index, track ->
            TrackRow(
                track = track,
                active = now.current?.id == track.id,
                playing = now.playing,
                onClick = {
                    app.player.play(visible, index)
                },
                onMenu = { onTrackMenu(track) }
            )
        }
        if (visible.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyGlyph()
                    Spacer(Modifier.height(12.dp))
                    Text(text(if (query.isBlank()) R.string.empty_no_music else R.string.empty_no_results), color = Ice, fontWeight = FontWeight.Bold)
                    Text(
                        text(if (query.isBlank()) R.string.empty_scan_hint else R.string.empty_search_hint),
                        color = Muted,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(text(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
        trailingIcon = {
            if (query.isNotBlank()) IconButton(onClick = { onQuery("") }) {
                Icon(Icons.Rounded.Close, text(R.string.clear_search), tint = Muted)
            }
        },
        shape = RoundedCornerShape(21.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Panel.copy(alpha = 0.62f),
            unfocusedContainerColor = Panel.copy(alpha = 0.45f),
            focusedBorderColor = Coral.copy(alpha = 0.65f),
            unfocusedBorderColor = Line,
            cursorColor = Coral
        )
    )
}

data class FolderGroup(val volume: String, val folder: String, val tracks: List<Track>) {
    val key: String get() = volume + "\u001F" + folder
}

fun folderGroups(tracks: List<Track>): List<FolderGroup> = tracks
    .groupBy { it.volume to it.folder }
    .map { (key, items) -> FolderGroup(key.first, key.second, items.sortedBy { it.stem.lowercase() }) }
    .sortedWith(compareBy({ it.folder.isBlank() && it.volume.isBlank() }, { it.volume }, { it.folder }))

@Composable
fun volumeLabel(volume: String): String = when {
    volume.isBlank() -> text(R.string.volume_manual)
    volume == "external_primary" -> text(R.string.volume_internal)
    else -> volume.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun folderTitle(group: FolderGroup): String {
    if (group.volume.isBlank() && group.folder.isBlank()) return text(R.string.selected_files)
    val clean = group.folder.trim('/')
    return clean.substringAfterLast('/').ifBlank { volumeLabel(group.volume) }
}

@Composable
fun FoldersScreen(
    app: PulsarApp,
    lib: LibraryState,
    now: Now,
    detailKey: String?,
    onOpenFolder: (String?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onTrackMenu: (Track) -> Unit,
    bottomPadding: PaddingValues
) {
    val groups = remember(lib.tracks) { folderGroups(lib.tracks) }
    val selected = groups.firstOrNull { it.key == detailKey }
    if (selected == null) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 18.dp)
        ) {
            item {
                SectionHeader(text(R.string.tab_folders))
                Text(text(R.string.folders_subtitle), color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(18.dp))
            }
            items(groups, key = { it.key }) { group ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(Panel.copy(alpha = 0.52f))
                        .clickable { onOpenFolder(group.key) }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Coral.copy(alpha = 0.13f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Folder, null, tint = Peach)
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folderTitle(group), color = Ice, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            countText(R.plurals.tracks_count, group.tracks.size) + " · " + if (group.folder.isBlank()) volumeLabel(group.volume) else group.folder + " · " + volumeLabel(group.volume),
                            color = Muted,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(24.dp))
                }
            }
        }
    } else {
        val visible = remember(selected.tracks, query) { selected.tracks.filter { matchesQuery(it, query) } }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 18.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, text(R.string.back_to_folders), { onOpenFolder(null) })
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(folderTitle(selected), fontFamily = Display, fontSize = 24.sp, color = Ice, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(countText(R.plurals.tracks_count, visible.size) + " · " + selected.folder.ifBlank { volumeLabel(selected.volume) }, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(16.dp))
                SearchField(query, onQuery)
                Spacer(Modifier.height(14.dp))
                Row {
                    GradientButton(text(R.string.listen), {
                        if (visible.isNotEmpty()) {
                            app.player.play(visible, 0)
                        }
                    }, Modifier.weight(1f), Icons.Rounded.PlayArrow, visible.isNotEmpty())
                    Spacer(Modifier.width(10.dp))
                    RoundIconButton(Icons.Rounded.Shuffle, text(R.string.shuffle_folder), {
                        if (visible.isNotEmpty()) {
                            app.player.play(visible, Random.nextInt(visible.size), true)
                        }
                    }, enabled = visible.isNotEmpty())
                }
                Spacer(Modifier.height(12.dp))
            }
            itemsIndexed(visible, key = { _, track -> track.id }) { index, track ->
                TrackRow(
                    track,
                    now.current?.id == track.id,
                    now.playing,
                    {
                        app.player.play(visible, index)
                    },
                    { onTrackMenu(track) }
                )
            }
            if (visible.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyGlyph()
                        Spacer(Modifier.height(12.dp))
                        Text(text(R.string.folder_empty), color = Ice, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(
    app: PulsarApp,
    lib: LibraryState,
    now: Now,
    detailId: String?,
    onOpenPlaylist: (String?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onTrackMenu: (Track) -> Unit,
    bottomPadding: PaddingValues
) {
    if (detailId == null) {
        PlaylistList(app, lib, onOpenPlaylist, bottomPadding)
    } else {
        PlaylistDetail(app, lib, now, detailId, onOpenPlaylist, query, onQuery, onTrackMenu, bottomPadding)
    }
}

@Composable
private fun PlaylistList(app: PulsarApp, lib: LibraryState, onOpenPlaylist: (String?) -> Unit, bottomPadding: PaddingValues) {
    var createOpen by remember { mutableStateOf(false) }
    val tracksById = remember(lib.tracks) { lib.tracks.associateBy { it.id } }
    val favoriteTracks = remember(lib.tracks, lib.favorites) { lib.tracks.filter { it.id in lib.favorites } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 18.dp)
    ) {
        item {
            SectionHeader(text(R.string.tab_playlists)) {
                RoundIconButton(Icons.Rounded.Add, text(R.string.new_playlist), { createOpen = true })
            }
            Text(text(R.string.playlists_subtitle), color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(18.dp))
        }
        item(key = "favorites") {
            PlaylistCard(
                title = text(R.string.favorites),
                count = lib.favorites.size,
                tracks = favoriteTracks,
                special = true,
                onClick = { onOpenPlaylist("favorites") }
            )
        }
        items(lib.playlists, key = { it.id }) { playlist ->
            val tracks = remember(playlist.ids, tracksById) { playlist.ids.mapNotNull(tracksById::get) }
            PlaylistCard(playlist.name, playlist.ids.size, tracks, false) { onOpenPlaylist(playlist.id) }
        }
        if (lib.playlists.isEmpty() && lib.favorites.isEmpty()) {
            item {
                Spacer(Modifier.height(34.dp))
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyGlyph()
                    Spacer(Modifier.height(12.dp))
                    Text(text(R.string.empty_playlists), color = Ice, fontWeight = FontWeight.Bold)
                    Text(text(R.string.empty_playlists_hint), color = Muted, fontSize = 13.sp)
                }
            }
        }
    }
    if (createOpen) {
        PlaylistNameDialog(text(R.string.new_playlist), "", { createOpen = false }) { name ->
            val error = app.library.createPlaylist(name)
            if (error == null) createOpen = false
            error
        }
    }
}

@Composable
private fun PlaylistCard(title: String, count: Int, tracks: List<Track>, special: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Panel.copy(alpha = 0.52f))
            .clickable(onClick = onClick)
            .padding(13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(56.dp)) {
            tracks.take(2).forEachIndexed { index, track ->
                TrackCover(
                    track,
                    Modifier
                        .padding(start = (index * 10).dp, top = (index * 5).dp)
                        .size((48 - index * 5).dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }
            if (tracks.isEmpty()) {
                Box(
                    Modifier
                        .size(50.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(if (special) Rose.copy(alpha = 0.16f) else Coral.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (special) Icons.Rounded.Favorite else Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = if (special) Rose else Peach)
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ice, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(countText(R.plurals.tracks_count, count), color = Muted, fontSize = 13.sp)
        }
    }
}

private class PlaylistReorder {
    var active by mutableStateOf(false)
    var trackId by mutableStateOf<String?>(null)
    var index by mutableStateOf(-1)
    var translation by mutableStateOf(0f)
    var order by mutableStateOf<List<String>?>(null)
    var heightPx = 0f
    var pointerY = 0f
    var autoJob: Job? = null

    fun reset() {
        active = false
        trackId = null
        index = -1
        translation = 0f
        order = null
        heightPx = 0f
        pointerY = 0f
        autoJob = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetail(
    app: PulsarApp,
    lib: LibraryState,
    now: Now,
    detailId: String,
    onOpenPlaylist: (String?) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onTrackMenu: (Track) -> Unit,
    bottomPadding: PaddingValues
) {
    val favorite = detailId == "favorites"
    val playlist = lib.playlists.firstOrNull { it.id == detailId }
    if (!favorite && playlist == null) {
        LaunchedEffect(detailId) { onOpenPlaylist(null) }
        return
    }
    val tracksById = remember(lib.tracks) { lib.tracks.associateBy { it.id } }
    val reorder = remember(detailId) { PlaylistReorder() }
    val workingIds = if (!favorite && playlist != null) reorder.order ?: playlist.ids else null
    val ordered = remember(tracksById, lib.favorites, workingIds, favorite) {
        if (favorite) lib.tracks.filter { it.id in lib.favorites }
        else workingIds!!.mapNotNull(tracksById::get)
    }
    val visible = remember(ordered, query) { ordered.filter { matchesQuery(it, query) } }
    val totalTime = remember(visible) { totalDuration(visible) }
    var editMembers by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    val reorderable = !favorite && query.isBlank() && playlist != null && playlist.ids.size > 1 && playlist.ids.all { it in tracksById }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current
    val currentPlaylist by rememberUpdatedState(playlist)

    fun settleReorder() {
        val h = reorder.heightPx
        val ids = reorder.order
        if (!reorder.active || h <= 0f || ids == null) return
        val target = (reorder.index + (reorder.translation / h).roundToInt()).coerceIn(0, ids.size - 1)
        if (target != reorder.index) {
            reorder.order = reorderMoved(ids, reorder.index, target)
            reorder.translation -= (target - reorder.index) * h
            reorder.index = target
        }
    }

    fun finishReorder() {
        if (reorder.active) {
            reorder.autoJob?.cancel()
            reorder.order?.let { app.library.reorderPlaylist(detailId, it) }
        }
        reorder.reset()
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!reorderable) Modifier else Modifier.pointerInput(detailId) {
                    val edge = with(density) { 64.dp.toPx() }
                    val speed = with(density) { 13.dp.toPx() }
                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        val ids = currentPlaylist?.ids.orEmpty()
                        val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                            val key = item.key as? String
                            key != null && key in ids && down.position.y >= item.offset && down.position.y < item.offset + item.size
                        } ?: return@awaitEachGesture
                        val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis + 150) {
                            var aborted = false
                            while (!aborted) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) aborted = true
                            }
                            false
                        }
                        if (outcome != null) return@awaitEachGesture
                        val key = hit.key as? String ?: return@awaitEachGesture
                        val idx = ids.indexOf(key)
                        if (idx < 0) return@awaitEachGesture
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        down.consume()
                        reorder.active = true
                        reorder.trackId = key
                        reorder.index = idx
                        reorder.translation = 0f
                        reorder.heightPx = hit.size.toFloat()
                        reorder.order = ids
                        reorder.pointerY = down.position.y
                        reorder.autoJob?.cancel()
                        reorder.autoJob = scope.launch {
                            while (true) {
                                delay(16)
                                if (!reorder.active) break
                                val vh = listState.layoutInfo.viewportSize.height.toFloat()
                                val y = reorder.pointerY
                                val delta = when {
                                    y < edge -> -speed * (1f - y / edge).coerceIn(0.25f, 1f)
                                    y > vh - edge -> speed * (1f - (vh - y) / edge).coerceIn(0.25f, 1f)
                                    else -> 0f
                                }
                                if (delta != 0f) {
                                    var consumed = 0f
                                    listState.scroll { consumed = scrollBy(delta) }
                                    if (consumed != 0f) {
                                        reorder.translation += consumed
                                        settleReorder()
                                    }
                                }
                            }
                        }
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            val dragAmount = change.positionChange().y
                            change.consume()
                            reorder.pointerY = change.position.y
                            reorder.translation += dragAmount
                            settleReorder()
                        }
                        finishReorder()
                    }
                }
            ),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 18.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, text(R.string.back_to_playlists), { onOpenPlaylist(null) })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (favorite) text(R.string.favorites) else playlist!!.name, fontFamily = Display, fontSize = 24.sp, color = Ice, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(countText(R.plurals.tracks_count, visible.size) + " · " + totalTime, color = Muted, fontSize = 13.sp)
                }
                if (!favorite) {
                    IconButton({ renameOpen = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Edit, text(R.string.rename_playlist), tint = Muted) }
                    IconButton({ deleteOpen = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Delete, text(R.string.delete_playlist), tint = Muted) }
                }
            }
            Spacer(Modifier.height(15.dp))
            SearchField(query, onQuery)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GradientButton(text(R.string.listen), {
                    if (visible.isNotEmpty()) {
                        app.player.play(visible, 0)
                    }
                }, Modifier.weight(1f), Icons.Rounded.PlayArrow, visible.isNotEmpty())
                Spacer(Modifier.width(10.dp))
                RoundIconButton(Icons.Rounded.Shuffle, text(R.string.shuffle), {
                    if (visible.isNotEmpty()) {
                        app.player.play(visible, Random.nextInt(visible.size), true)
                    }
                }, enabled = visible.isNotEmpty())
                if (!favorite) {
                    Spacer(Modifier.width(10.dp))
                    RoundIconButton(Icons.Rounded.Add, text(R.string.edit_contents), { editMembers = true })
                }
            }
            if (reorderable) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DragHandle, null, tint = Muted.copy(alpha = 0.6f), modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(text(R.string.reorder_drag), color = Muted.copy(alpha = 0.75f), fontSize = 11.5.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        itemsIndexed(visible, key = { _, track -> track.id }) { index, track ->
            val dragging = reorder.active && reorder.trackId == track.id
            TrackRow(
                    track,
                    now.current?.id == track.id,
                    now.playing,
                    {
                        app.player.play(visible, index)
                    },
                    { onTrackMenu(track) },
                    Modifier
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) reorder.translation else 0f }
                        .then(if (dragging) Modifier else Modifier.animateItem())
                )
        }
        if (visible.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyGlyph()
                    Spacer(Modifier.height(12.dp))
                    Text(text(if (ordered.isEmpty()) R.string.playlist_empty else R.string.empty_no_results), color = Ice, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (editMembers && playlist != null) {
        ModalBottomSheet(
            onDismissRequest = { editMembers = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Panel,
            contentColor = Ice
        ) {
            Text(text(R.string.playlist_contents), fontFamily = Display, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 34.dp)) {
                items(lib.tracks, key = { it.id }) { track ->
                    val included = track.id in playlist.ids
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { app.library.membership(playlist.id, track.id, !included) }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            included,
                            { checked -> app.library.membership(playlist.id, track.id, checked) },
                            colors = CheckboxDefaults.colors(checkedColor = Coral, uncheckedColor = Muted)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(track.stem, color = Ice, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist.ifBlank { track.folder }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    if (renameOpen && playlist != null) {
        PlaylistNameDialog(text(R.string.rename), playlist.name, { renameOpen = false }) { name ->
            val error = app.library.renamePlaylist(playlist.id, name)
            if (error == null) renameOpen = false
            error
        }
    }
    if (deleteOpen && playlist != null) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            containerColor = Panel,
            title = { Text(text(R.string.delete_playlist_title), fontFamily = Display) },
            text = { Text(text(R.string.delete_playlist_message, playlist.name), color = Muted) },
            confirmButton = {
                TextButton({
                    app.library.deletePlaylist(playlist.id)
                    deleteOpen = false
                    onOpenPlaylist(null)
                }) { Text(text(R.string.delete), color = Coral) }
            },
            dismissButton = { TextButton({ deleteOpen = false }) { Text(text(R.string.cancel)) } }
        )
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Int?
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    var error by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(title, fontFamily = Display) },
        text = {
            Column {
                OutlinedTextField(
                    value,
                    {
                        value = it
                        error = null
                    },
                    singleLine = true,
                    label = { Text(text(R.string.name)) },
                    isError = error != null,
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = Coral, focusedBorderColor = Coral)
                )
                error?.let {
                    Spacer(Modifier.height(7.dp))
                    Text(text(it), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton({
                val result = onConfirm(value)
                if (result != null) error = result
            }) { Text(text(R.string.done), color = Coral) }
        },
        dismissButton = { TextButton(onDismiss) { Text(text(R.string.cancel)) } }
    )
}
