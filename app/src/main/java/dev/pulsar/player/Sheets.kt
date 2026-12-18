package dev.pulsar.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionSheet(
    app: PulsarApp,
    track: Track,
    favorite: Boolean,
    onDismiss: () -> Unit,
    onPlaylist: (Track) -> Unit,
    onRename: (Track) -> Unit,
    onArtist: (Track) -> Unit,
    onMove: (Track) -> Unit,
    onDelete: (Track) -> Unit,
    onDetails: (Track) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        contentColor = Ice
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TrackCover(track, Modifier.size(54.dp).clip(RoundedCornerShape(15.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.stem, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist.ifBlank { codecLabel(track) }, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(7.dp))
        ActionRow(
            if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            text(if (favorite) R.string.favorite_remove else R.string.favorite_add)
        ) {
            app.library.favorite(track.id)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onDismiss()
        }
        ActionRow(Icons.Rounded.SkipNext, text(R.string.play_next)) {
            app.player.enqueue(track, next = true)
            onDismiss()
        }
        ActionRow(Icons.AutoMirrored.Rounded.QueueMusic, text(R.string.queue_add_end)) {
            app.player.enqueue(track)
            onDismiss()
        }
        ActionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, text(R.string.playlist_add)) {
            onDismiss()
            onPlaylist(track)
        }
        HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 6.dp))
        ActionRow(Icons.Rounded.Edit, text(R.string.rename), enabled = track.volume.isNotBlank()) {
            onDismiss()
            onRename(track)
        }
        ActionRow(Icons.Rounded.Person, text(R.string.artist_edit)) {
            onDismiss()
            onArtist(track)
        }
        ActionRow(Icons.AutoMirrored.Rounded.DriveFileMove, text(R.string.move), enabled = track.volume.isNotBlank()) {
            onDismiss()
            onMove(track)
        }
        if (track.volume.isBlank()) {
            Text(
                text(R.string.manual_file_unavailable),
                color = Muted,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
            )
        }
        ActionRow(Icons.Rounded.Info, text(R.string.details)) {
            onDismiss()
            onDetails(track)
        }
        HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 6.dp))
        ActionRow(Icons.Rounded.Delete, text(R.string.delete_track), enabled = track.volume.isNotBlank(), destructive = true) {
            onDismiss()
            onDelete(track)
        }
        Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = when {
            !enabled -> Muted.copy(alpha = 0.45f)
            destructive -> ErrorRed
            else -> Peach
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint.copy(alpha = if (enabled) 1f else 0.45f), fontSize = 16.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(app: PulsarApp, track: Track, onDismiss: () -> Unit) {
    val state by app.library.state.collectAsStateWithLifecycle()
    var newName by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        contentColor = Ice
    ) {
        Text(text(R.string.playlist_picker_title), fontFamily = Display, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(state.playlists, key = { it.id }) { playlist ->
                val included = track.id in playlist.ids
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { app.library.membership(playlist.id, track.id, !included) }
                        .padding(horizontal = 19.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        included,
                        { checked -> app.library.membership(playlist.id, track.id, checked) },
                        colors = CheckboxDefaults.colors(checkedColor = Coral, uncheckedColor = Muted)
                    )
                    Text(playlist.name, color = Ice, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${playlist.ids.size}", color = Muted, fontSize = 12.sp)
                }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                newName,
                {
                    newName = it
                    error = null
                },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                label = { Text(text(R.string.new_playlist)) },
                isError = error != null,
                colors = OutlinedTextFieldDefaults.colors(cursorColor = Coral, focusedBorderColor = Coral)
            )
            Spacer(Modifier.width(9.dp))
            RoundIconButton(Icons.Rounded.Add, text(R.string.create_and_add), {
                val result = app.library.createPlaylist(newName, track.id)
                if (result == null) {
                    newName = ""
                    error = null
                } else error = result
            }, enabled = newName.isNotBlank())
        }
        error?.let { Text(text(it), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 22.dp)) }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun ArtistDialog(
    track: Track,
    busy: Boolean,
    error: String?,
    onErrorClear: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, Boolean) -> Unit,
    onReset: () -> Unit
) {
    var input by rememberSaveable(track.id) { mutableStateOf(track.artist) }
    var writeTag by rememberSaveable(track.id) { mutableStateOf(false) }
    val validation = if (normalizedArtist(input) == null) R.string.artist_validation_error else null
    val overridden = track.artist != track.sourceArtist
    val writable = track.canWriteArtist()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Panel,
        title = { Text(text(R.string.artist_edit), fontFamily = Display) },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                if (!writable || !writeTag) {
                    Text(
                        if (writable) text(R.string.artist_local_only) else text(R.string.artist_local_only_unsupported),
                        color = Muted,
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(13.dp))
                OutlinedTextField(
                    input,
                    {
                        input = it
                        onErrorClear()
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    label = { Text(text(R.string.artist_label)) },
                    isError = validation != null,
                    enabled = !busy,
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = Coral, focusedBorderColor = Coral)
                )
                validation?.let {
                    Spacer(Modifier.height(5.dp))
                    Text(text(it), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                if (track.sourceArtist.isNotBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(text(R.string.artist_in_file, track.sourceArtist), color = Muted, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (writable) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .toggleable(
                                value = writeTag,
                                enabled = !busy,
                                role = Role.Switch,
                                onValueChange = {
                                    writeTag = it
                                    onErrorClear()
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(text(R.string.artist_write_file_tag), color = Ice, fontSize = 14.sp)
                            Text(text(R.string.artist_copy_notice), color = Muted, fontSize = 11.5.sp)
                        }
                        Switch(
                            checked = writeTag,
                            onCheckedChange = null,
                            enabled = !busy,
                            colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ice)
                        )
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                }
                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Coral, strokeWidth = 2.dp)
                        Spacer(Modifier.width(9.dp))
                        Text(text(R.string.artist_writing), color = Muted, fontSize = 12.5.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                { onSave(input, writeTag && writable) },
                enabled = !busy && validation == null && input.trim() != (if (writeTag && writable) track.sourceArtist else track.artist)
            ) { Text(text(if (writeTag && writable) R.string.write else R.string.save), color = Coral) }
        },
        dismissButton = {
            Row {
                if (overridden) {
                    TextButton({ onReset() }, enabled = !busy) { Text(text(R.string.reset)) }
                    Spacer(Modifier.width(4.dp))
                }
                TextButton({ if (!busy) onDismiss() }, enabled = !busy) { Text(text(R.string.cancel)) }
            }
        }
    )
}

@Composable
fun RenameDialog(track: Track, existing: List<Track>, onDismiss: () -> Unit, performEdit: (Track, String, String) -> Unit) {
    var stem by rememberSaveable(track.id) { mutableStateOf(track.stem) }
    val suffix = if (track.extension.isBlank()) "" else ".${track.extension}"
    val fullName = stem + suffix
    val validation = validateEdit(track, fullName, track.folder, existing)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.rename_title), fontFamily = Display) },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                Text(text(R.string.rename_changes_real_file), color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(13.dp))
                OutlinedTextField(
                    stem,
                    { stem = it },
                    singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    label = { Text(text(R.string.name_without_extension)) },
                    suffix = { if (track.extension.isNotBlank()) Text(suffix, color = Muted) },
                    isError = validation != null,
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = Coral, focusedBorderColor = Coral)
                )
                Spacer(Modifier.height(8.dp))
                Text(fullName, color = if (validation == null) Peach else androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.5.sp, maxLines = 2)
                validation?.let { Text(text(it), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    performEdit(track, fullName, track.folder)
                    onDismiss()
                },
                enabled = validation == null && fullName != track.name
            ) { Text(text(R.string.save), color = Coral) }
        },
        dismissButton = { TextButton(onDismiss) { Text(text(R.string.cancel)) } }
    )
}

@Composable
fun MoveDialog(app: PulsarApp, track: Track, onDismiss: () -> Unit, performEdit: (Track, String, String) -> Unit) {
    val library by app.library.state.collectAsStateWithLifecycle()
    val existing = remember(library.tracks, track.volume) {
        library.tracks
            .filter { it.volume == track.volume && it.folder.startsWith("Music/") }
            .map { it.folder }
            .distinct()
            .sorted()
    }
    val currentSub = if (track.folder.startsWith("Music/")) track.folder.removePrefix("Music/").removeSuffix("/") else ""
    var subfolder by rememberSaveable(track.id) { mutableStateOf(currentSub) }
    val normalized = subfolder.trim().trim('/')
    val folder = "Music/" + if (normalized.isBlank()) "" else "$normalized/"
    val validation = validateEdit(track, track.name, folder, library.tracks)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.move_title), fontFamily = Display) },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                Text(text(R.string.move_instructions), color = Muted, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items((listOf("Music/") + existing).distinct(), key = { it }) { path ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Panel.copy(alpha = 0.8f))
                                .clickable { subfolder = path.removePrefix("Music/").removeSuffix("/") }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) { Text(path.removePrefix("Music/").removeSuffix("/").ifBlank { "Music" }, color = Peach, fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    subfolder,
                    { subfolder = it },
                    singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    prefix = { Text("Music/", color = Muted) },
                    label = { Text(text(R.string.subfolder_label)) },
                    placeholder = { Text(text(R.string.subfolder_hint)) },
                    isError = validation != null,
                    colors = OutlinedTextFieldDefaults.colors(cursorColor = Coral, focusedBorderColor = Coral)
                )
                Spacer(Modifier.height(8.dp))
                Text(text(R.string.move_destination, folder, track.name), color = if (validation == null) Peach else androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                validation?.let { Text(text(it), color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    performEdit(track, track.name, folder)
                    onDismiss()
                },
                enabled = validation == null && !folder.equals(track.folder, ignoreCase = true)
            ) { Text(text(R.string.move), color = Coral) }
        },
        dismissButton = { TextButton(onDismiss) { Text(text(R.string.cancel)) } }
    )
}

@Composable
fun DeleteTrackDialog(track: Track, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.delete_track_title), fontFamily = Display) },
        text = {
            Column {
                Text(text(R.string.delete_track_message, track.stem), color = Ice, fontSize = 14.5.sp)
                Spacer(Modifier.height(9.dp))
                Text(text(R.string.delete_track_references), color = Muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) {
                Text(text(R.string.delete_track_confirm), color = ErrorRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(text(R.string.cancel)) } }
    )
}

@Composable
fun TrackDetailsDialog(track: Track, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.details), fontFamily = Display) },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                DetailRow(text(R.string.details_file), track.name)
                if (track.title.isNotBlank()) DetailRow(text(R.string.details_title), track.title)
                if (track.artist.isNotBlank()) DetailRow(text(R.string.artist_label), track.artist)
                if (track.album.isNotBlank()) DetailRow(text(R.string.details_album), track.album)
                DetailRow(text(R.string.details_duration), formatDuration(track.durationMs))
                DetailRow(text(R.string.details_size), formatBytes(track.size, listOf(text(R.string.unit_byte), text(R.string.unit_kb), text(R.string.unit_mb), text(R.string.unit_gb))))
                DetailRow(text(R.string.details_folder), if (track.volume.isBlank()) text(R.string.selected_manually) else "${volumeLabel(track.volume)} · ${track.folder}")
                DetailRow(text(R.string.details_format), codecLabel(track))
                if (track.bitrate > 0) DetailRow(text(R.string.details_bitrate), text(R.string.unit_kbps, track.bitrate / 1000))
                if (track.sampleRate > 0) DetailRow(text(R.string.details_sample_rate), if (track.sampleRate % 1000 == 0) text(R.string.unit_khz, track.sampleRate / 1000) else text(R.string.unit_hz, track.sampleRate))
                if (track.bits > 0) DetailRow(text(R.string.details_bits), text(R.string.unit_bits, track.bits))
                if (track.volume.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(text(R.string.manual_file_note), color = Muted, fontSize = 12.5.sp)
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(text(R.string.close), color = Coral) } }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label.uppercase(), color = Muted, fontSize = 10.5.sp, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(2.dp))
        Text(value, color = Ice, fontSize = 14.sp)
    }
}
