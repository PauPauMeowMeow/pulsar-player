package dev.pulsar.player

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext((newBase.applicationContext as PulsarApp).languages.wrapActivityContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { PulsarRoot(application as PulsarApp, this) }
    }

    override fun onResume() {
        super.onResume()
        (application as PulsarApp).languages.refresh()
        (application as PulsarApp).library.refreshIfAccessChanged()
    }
}

private enum class MainTab(@StringRes val label: Int) { LIBRARY(R.string.tab_library), FOLDERS(R.string.tab_folders), PLAYLISTS(R.string.tab_playlists) }

@Composable
fun PulsarRoot(app: PulsarApp, activity: ComponentActivity) {
    val language by app.languages.effective.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val localizedResources = remember(app, language, configuration) { app.languages.localizedContext().resources }
    CompositionLocalProvider(LocalLocalizedResources provides localizedResources) {
        PulsarRootContent(app, activity)
    }
}

@Composable
private fun PulsarRootContent(app: PulsarApp, activity: ComponentActivity) {
    val lib by app.library.state.collectAsStateWithLifecycle()
    val artistWriting by app.library.artistWriting.collectAsStateWithLifecycle()
    val now by app.player.structuralState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val navigationStateHolder = rememberSaveableStateHolder()

    var tabName by rememberSaveable { mutableStateOf(MainTab.LIBRARY.name) }
    val tab = MainTab.entries.firstOrNull { it.name == tabName } ?: MainTab.LIBRARY
    var folderDetail by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistDetail by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(false) }

    var actionTrack by remember { mutableStateOf<Track?>(null) }
    var playlistTrack by remember { mutableStateOf<Track?>(null) }
    var renameTrack by remember { mutableStateOf<Track?>(null) }
    var artistTrackId by rememberSaveable { mutableStateOf<String?>(null) }
    var artistError by remember { mutableStateOf<String?>(null) }
    var artistBusy by remember { mutableStateOf(false) }
    var moveTrack by remember { mutableStateOf<Track?>(null) }
    var deleteTrack by remember { mutableStateOf<Track?>(null) }
    var detailsTrack by remember { mutableStateOf<Track?>(null) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var languageOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var timerOpen by rememberSaveable { mutableStateOf(false) }
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    var pendingEdit by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    val artistTrack = artistTrackId?.let { id ->
        lib.tracks.firstOrNull { it.id == id } ?: now.queue.firstOrNull { it.id == id }
    }
    LaunchedEffect(artistTrackId, artistTrack, lib.loading) {
        if (artistTrackId != null && artistTrack == null && !lib.loading) {
            artistTrackId = null
            artistError = null
        }
    }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) app.library.refreshIfAccessChanged()
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) app.library.importFiles(uris)
    }
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pending = pendingEdit
        pendingEdit = null
        if (pending == null || (pending.size != 3 && !(pending.size == 4 && (pending[3] == "artist" || pending[3] == "delete")))) return@rememberLauncherForActivityResult
        scope.launch {
            if (result.resultCode != Activity.RESULT_OK) {
                if (pending.size == 4 && pending[3] == "artist") {
                    artistTrackId = null
                    artistError = null
                }
                snackbar.showSnackbar(app.languages.string(R.string.file_change_cancelled))
                return@launch
            }
            if (pending.size == 4 && pending[3] == "delete") {
                when (val result = app.library.deleteTrackById(pending[0], approved = true)) {
                    EditResult.Done -> snackbar.showSnackbar(app.languages.string(R.string.delete_track_done))
                    is EditResult.Error -> snackbar.showSnackbar(result.reason)
                    is EditResult.Consent -> snackbar.showSnackbar(app.languages.string(R.string.consent_requested_again))
                }
                return@launch
            }
            val library = app.library.state.first { !it.loading }
            val original = library.tracks.firstOrNull { it.id == pending[0] }
            if (original == null) {
                if (pending.size == 4) {
                    artistTrackId = null
                    artistError = null
                }
                snackbar.showSnackbar(app.languages.string(R.string.file_not_found_after_refresh))
                return@launch
            }
            val edit = if (pending.size == 4) {
                artistBusy = true
                try {
                    app.library.writeArtist(original, pending[1], approved = true)
                } finally {
                    artistBusy = false
                }
            } else {
                app.library.edit(original, pending[1], pending[2], approved = true)
            }
            when (edit) {
                is EditResult.Error -> {
                    if (pending.size == 4 && pending[3] == "artist" && artistTrackId == pending[0]) artistError = edit.reason else snackbar.showSnackbar(edit.reason)
                }
                EditResult.Done -> {
                    if (pending.size == 4 && pending[3] == "artist") {
                        artistTrackId = null
                        artistError = null
                    }
                    val message = when {
                        pending.size == 4 && pending[3] == "delete" -> R.string.delete_track_done
                        pending.size == 4 -> R.string.artist_written_file
                        else -> R.string.file_updated
                    }
                    snackbar.showSnackbar(app.languages.string(message))
                }
                is EditResult.Consent -> snackbar.showSnackbar(app.languages.string(R.string.consent_requested_again))
            }
        }
    }

    fun performEdit(track: Track, newName: String, folder: String) {
        scope.launch {
            when (val result = app.library.edit(track, newName, folder)) {
                EditResult.Done -> snackbar.showSnackbar(app.languages.string(R.string.file_updated))
                is EditResult.Error -> snackbar.showSnackbar(result.reason)
                is EditResult.Consent -> {
                    pendingEdit = arrayListOf(track.id, newName, folder)
                    try {
                        consentLauncher.launch(IntentSenderRequest.Builder(result.sender).build())
                    } catch (_: Exception) {
                        pendingEdit = null
                        snackbar.showSnackbar(app.languages.string(R.string.consent_dialog_failed))
                    }
                }
            }
        }
    }

    fun performDelete(track: Track) {
        scope.launch {
            when (val result = app.library.deleteTrackFile(track)) {
                EditResult.Done -> snackbar.showSnackbar(app.languages.string(R.string.delete_track_done))
                is EditResult.Error -> {
                    snackbar.showSnackbar(result.reason)
                }
                is EditResult.Consent -> {
                    pendingEdit = arrayListOf(track.id, "", "", "delete")
                    try {
                        consentLauncher.launch(IntentSenderRequest.Builder(result.sender).build())
                    } catch (_: Exception) {
                        pendingEdit = null
                        snackbar.showSnackbar(app.languages.string(R.string.consent_dialog_failed))
                    }
                }
            }
        }
    }

    fun performArtist(track: Track, artist: String, writeTag: Boolean) {
        scope.launch {
            artistBusy = true
            artistError = null
            try {
                if (!writeTag) {
                    val error = app.library.setArtist(track, artist)
                    if (error == null) {
                        artistTrackId = null
                        snackbar.showSnackbar(app.languages.string(R.string.artist_saved_local))
                    } else if (artistTrackId == track.id) {
                        artistError = app.languages.string(error)
                    } else {
                        snackbar.showSnackbar(app.languages.string(error))
                    }
                } else {
                    when (val result = app.library.writeArtist(track, artist)) {
                        EditResult.Done -> {
                            artistTrackId = null
                            artistError = null
                            snackbar.showSnackbar(app.languages.string(R.string.artist_written_file))
                        }
                        is EditResult.Error -> {
                            if (artistTrackId == track.id) artistError = result.reason else snackbar.showSnackbar(result.reason)
                        }
                        is EditResult.Consent -> {
                            pendingEdit = arrayListOf(track.id, artist, "", "artist")
                            try {
                                consentLauncher.launch(IntentSenderRequest.Builder(result.sender).build())
                            } catch (_: Exception) {
                                pendingEdit = null
                                if (artistTrackId == track.id) {
                                    artistError = app.languages.string(R.string.consent_dialog_failed)
                                } else {
                                    snackbar.showSnackbar(app.languages.string(R.string.consent_dialog_failed))
                                }
                            }
                        }
                    }
                }
            } finally {
                artistBusy = false
            }
        }
    }

    LaunchedEffect(app) {
        app.messages.collect { message -> snackbar.showSnackbar(message) }
    }
    LaunchedEffect(now.queue.isEmpty()) {
        if (now.queue.isEmpty()) {
            expanded = false
            queueOpen = false
        }
    }

    val motion = !lib.reducedMotion && ValueAnimator.areAnimatorsEnabled()
    PulsarTheme {
        CompositionLocalProvider(
            LocalMotion provides motion,
            LocalContentColor provides Ice
        ) {
            DisplayPreference(activity, motion)
            Box(Modifier.fillMaxSize()) {
                Atmosphere()
                val showWelcome = lib.tracks.isEmpty()
                if (showWelcome) {
                    FirstRunScreen(
                        granted = lib.granted,
                        loading = lib.loading,
                        denied = permissionDenied,
                        onGrant = { permissionLauncher.launch(permission) },
                        onImport = { importLauncher.launch(arrayOf("*/*")) },
                        onScan = { app.library.refresh() },
                        onLanguage = { languageOpen = true },
                        onSettings = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            })
                        }
                    )
                } else {
                    if (!expanded || now.current == null) {
                        navigationStateHolder.SaveableStateProvider("main-navigation") {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                            ) {
                                Box(Modifier.weight(1f)) {
                                    AnimatedContent(
                                        targetState = tab,
                                        transitionSpec = {
                                            if (motion) fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                                            else EnterTransition.None togetherWith ExitTransition.None
                                        },
                                        label = "mainTabs"
                                    ) { currentTab ->
                                        when (currentTab) {
                                            MainTab.LIBRARY -> LibraryScreen(
                                                app, lib, now, query, { query = it }, searchOpen, { searchOpen = it },
                                                { actionTrack = it }, { settingsOpen = true }, PaddingValues(0.dp)
                                            )
                                            MainTab.FOLDERS -> FoldersScreen(
                                                app, lib, now, folderDetail, {
                                                    folderDetail = it
                                                    query = ""
                                                }, query, { query = it },
                                                { actionTrack = it }, PaddingValues(0.dp)
                                            )
                                            MainTab.PLAYLISTS -> PlaylistsScreen(
                                                app, lib, now, playlistDetail, {
                                                    playlistDetail = it
                                                    query = ""
                                                }, query, { query = it },
                                                { actionTrack = it }, PaddingValues(0.dp)
                                            )
                                        }
                                    }
                                }
                                Column(Modifier.navigationBarsPadding()) {
                                    if (now.queue.isNotEmpty()) {
                                        MiniPlayer(now, { expanded = true }, app)
                                        Spacer(Modifier.height(9.dp))
                                    }
                                    BottomNavigation(tab, {
                                        tabName = it.name
                                        query = ""
                                        searchOpen = false
                                        folderDetail = null
                                        playlistDetail = null
                                    })
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = expanded && now.queue.isNotEmpty(),
                    enter = if (motion) slideInVertically(initialOffsetY = { it }) + fadeIn() else EnterTransition.None,
                    exit = if (motion) slideOutVertically(targetOffsetY = { it }) + fadeOut() else ExitTransition.None
                ) {
                    PlayerScreen(
                        app = app,
                        now = now,
                        favorite = now.current?.id in lib.favorites,
                        onCollapse = { expanded = false },
                        onTrackMenu = { actionTrack = it },
                        onQueue = { queueOpen = true },
                        onTimer = { timerOpen = true }
                    )
                }

                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (expanded) 16.dp else 104.dp)
                )
            }

            actionTrack?.let { track ->
                TrackActionSheet(
                    app = app,
                    track = track,
                    favorite = track.id in lib.favorites,
                    onDismiss = { actionTrack = null },
                    onPlaylist = { playlistTrack = it },
                    onRename = { renameTrack = it },
                    onArtist = {
                        artistTrackId = it.id
                        artistError = null
                    },
                    onMove = { moveTrack = it },
                    onDetails = { detailsTrack = it },
                    onDelete = { deleteTrack = it }
                )
            }
            playlistTrack?.let { PlaylistPickerSheet(app, it) { playlistTrack = null } }
            renameTrack?.let { RenameDialog(it, lib.tracks, { renameTrack = null }) { track, name, folder -> performEdit(track, name, folder) } }
            artistTrack?.let { track ->
                ArtistDialog(
                    track = track,
                    busy = artistBusy || artistWriting,
                    error = artistError,
                    onErrorClear = { artistError = null },
                    onDismiss = {
                        artistTrackId = null
                        artistError = null
                    },
                    onSave = { artist, writeTag -> performArtist(track, artist, writeTag) },
                    onReset = {
                        artistError = null
                        val error = app.library.setArtist(track, null)
                        if (error == null) {
                            artistTrackId = null
                            app.messages.tryEmit(app.languages.string(R.string.artist_reset_done))
                        } else artistError = app.languages.string(error)
                    }
                )
            }
            moveTrack?.let { MoveDialog(app, it, { moveTrack = null }) { track, name, folder -> performEdit(track, name, folder) } }
            detailsTrack?.let { TrackDetailsDialog(it) { detailsTrack = null } }
            deleteTrack?.let { track ->
                DeleteTrackDialog(
                    track = track,
                    onDismiss = { deleteTrack = null },
                    onConfirm = { performDelete(track) }
                )
            }

            if (settingsOpen) {
                SettingsSheet(
                    app = app,
                    lib = lib,
                    onDismiss = { settingsOpen = false },
                    onScan = {
                        settingsOpen = false
                        app.library.refresh()
                    },
                    onImport = {
                        settingsOpen = false
                        importLauncher.launch(arrayOf("*/*"))
                    },
                    onGrant = {
                        settingsOpen = false
                        permissionLauncher.launch(permission)
                    },
                    onAppSettings = {
                        settingsOpen = false
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        })
                    },
                    onLanguage = { languageOpen = true }
                )
            }
            if (languageOpen) {
                LanguageDialog(app, activity) { languageOpen = false }
            }
            if (queueOpen) QueueSheet(app, now) { queueOpen = false }
            if (timerOpen) TimerSheet(app, now) { timerOpen = false }
        }
    }

    BackHandler(enabled = tab != MainTab.LIBRARY) {
        tabName = MainTab.LIBRARY.name
    }
    BackHandler(enabled = folderDetail != null || playlistDetail != null) {
        query = ""
        folderDetail = null
        playlistDetail = null
    }
    BackHandler(enabled = query.isNotBlank() || searchOpen) {
        query = ""
        searchOpen = false
    }
    BackHandler(enabled = expanded) { expanded = false }
}

@Composable
private fun BottomNavigation(selected: MainTab, onSelect: (MainTab) -> Unit) {
    Surface(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 9.dp),
        shape = RoundedCornerShape(26.dp),
        color = Panel.copy(alpha = 0.88f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
            BottomNavItem(selected, onSelect, MainTab.LIBRARY, Icons.Rounded.LibraryMusic)
            BottomNavItem(selected, onSelect, MainTab.FOLDERS, Icons.Rounded.Folder)
            BottomNavItem(selected, onSelect, MainTab.PLAYLISTS, Icons.AutoMirrored.Rounded.QueueMusic)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BottomNavItem(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    tab: MainTab,
    icon: ImageVector
) {
    val active = selected == tab
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(21.dp))
            .background(if (active) Coral.copy(alpha = 0.18f) else Color.Transparent)
            .clickable { onSelect(tab) }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, text(tab.label), tint = if (active) Coral else Muted, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(2.dp))
        Text(text(tab.label), color = if (active) Peach else Muted, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun FirstRunScreen(
    granted: Boolean,
    loading: Boolean,
    denied: Boolean,
    onGrant: () -> Unit,
    onImport: () -> Unit,
    onScan: () -> Unit,
    onLanguage: () -> Unit,
    onSettings: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val headlineSize = if (maxWidth < 360.dp) 29.sp else 35.sp
        val headlineLine = if (maxWidth < 360.dp) 33.sp else 39.sp
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxHeight()
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(34.dp))
            Spacer(Modifier.width(10.dp))
            Text("PULSAR", color = Ice, fontFamily = Display, fontWeight = FontWeight.Bold, letterSpacing = 1.9.sp, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            IconButton(onLanguage, Modifier.size(42.dp)) {
                Icon(Icons.Rounded.Language, text(R.string.language), tint = Peach, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(5.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Panel.copy(alpha = 0.65f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Mint))
                Spacer(Modifier.width(6.dp))
                Text(text(R.string.offline), color = Mint, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .heightIn(min = 210.dp, max = 330.dp)
                .aspectRatio(1.12f),
            contentAlignment = Alignment.Center
        ) {
            PulsarArt(Modifier.fillMaxSize(), active = true, seed = 11)
        }
        Spacer(Modifier.height(18.dp))
        Column(Modifier.fillMaxWidth()) {
            Text(text(R.string.welcome_title), fontFamily = Display, fontSize = headlineSize, lineHeight = headlineLine, color = Ice, letterSpacing = (-0.8).sp)
            Text(
                text(R.string.welcome_subtitle),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontFamily = Display,
                    fontSize = headlineSize,
                    lineHeight = headlineLine,
                    letterSpacing = (-0.8).sp,
                    brush = Brush.horizontalGradient(listOf(Peach, Coral, Rose))
                )
            )
            Spacer(Modifier.height(14.dp))
            Text(
                if (!granted) text(R.string.permission_explain)
                else if (loading) text(R.string.scanning_device)
                else text(R.string.no_audio_found),
                color = Muted,
                fontSize = 15.sp,
                lineHeight = 22.sp
            )
            Spacer(Modifier.height(24.dp))
            if (!granted) {
                GradientButton(text(R.string.find_music), onGrant, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.ArrowForward)
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onImport) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = Peach, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(text(R.string.choose_files), color = Ice)
                    }
                    if (denied) {
                        TextButton(onSettings) { Text(text(R.string.access_settings), color = Muted) }
                    }
                }
            } else {
                GradientButton(text(if (loading) R.string.scanning else R.string.scan_again), onScan, Modifier.fillMaxWidth(), Icons.Rounded.Refresh, enabled = !loading)
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    TextButton(onImport) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = Peach, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(text(R.string.choose_files), color = Ice)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(
    app: PulsarApp,
    lib: LibraryState,
    onDismiss: () -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
    onGrant: () -> Unit,
    onAppSettings: () -> Unit,
    onLanguage: () -> Unit
) {
    var licensesOpen by rememberSaveable { mutableStateOf(false) }
    val languageSelection by app.languages.selection.collectAsStateWithLifecycle()
    val effectiveLanguage by app.languages.effective.collectAsStateWithLifecycle()
    val currentLanguage = if (languageSelection.isEmpty()) {
        text(R.string.language_system_effective, languageNames[effectiveLanguage].orEmpty())
    } else {
        languageNames[languageSelection].orEmpty()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        contentColor = Ice
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(text(R.string.settings), fontFamily = Display, fontSize = 21.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        SettingsAction(text(R.string.language), currentLanguage, onLanguage)
        SettingsAction(text(R.string.refresh_library), text(R.string.refresh_library_desc), onScan)
        SettingsAction(text(R.string.choose_files), text(R.string.choose_files_desc), onImport)
        if (!lib.granted) {
            SettingsAction(text(R.string.allow_audio_access), text(R.string.allow_audio_access_desc), onGrant)
            SettingsAction(text(R.string.open_access_settings), text(R.string.open_access_settings_desc), onAppSettings)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .toggleable(
                    value = lib.reducedMotion,
                    role = Role.Switch,
                    onValueChange = { app.library.reducedMotion(it) }
                )
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(text(R.string.reduce_motion), color = Ice, fontSize = 16.sp)
                Text(text(R.string.reduce_motion_desc), color = Muted, fontSize = 12.5.sp)
            }
            Switch(
                checked = lib.reducedMotion,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ice)
            )
        }
        SettingsAction(text(R.string.licenses), text(R.string.licenses_summary), { licensesOpen = true })
        Spacer(Modifier.height(30.dp))
        }
    }
    if (licensesOpen) LicensesDialog { licensesOpen = false }
}

@Composable
private fun LanguageDialog(app: PulsarApp, activity: ComponentActivity, onDismiss: () -> Unit) {
    val selection by app.languages.selection.collectAsStateWithLifecycle()
    val systemLanguage = effectiveLanguage("", app.languages.systemPrimaryTag())
    fun choose(tag: String) {
        app.languages.select(tag)
        if (Build.VERSION.SDK_INT < 33) activity.recreate()
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.language_picker_title), fontFamily = Display) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                LanguageOption(
                    label = text(R.string.language_system_effective, languageNames[systemLanguage].orEmpty()),
                    selected = selection.isEmpty(),
                    onClick = { choose("") }
                )
                languageNames.forEach { (tag, name) ->
                    LanguageOption(name, selection == tag) { choose(tag) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(text(R.string.cancel), color = Coral) } }
    )
}

@Composable
private fun LanguageOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = Coral, unselectedColor = Muted)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, color = Ice, fontSize = 16.sp)
    }
}

@Composable
private fun SettingsAction(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(title, color = Ice, fontSize = 16.sp)
            Text(subtitle, color = Muted, fontSize = 12.5.sp)
        }
    }
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text by produceState(text(R.string.loading)) {
        value = withContext(Dispatchers.IO) {
            listOf(
                "unbounded-OFL.txt",
                "manrope-OFL.txt",
                "libvlc-LGPL-2.1.txt",
                "taglib-credits.txt",
                "kyant-taglib-Apache-2.0.txt",
                "taglib-LGPL-2.1.txt",
                "taglib-MPL-2.0.txt"
            ).joinToString("\n\n――――――――――――――――\n\n") { name ->
                runCatching { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } }.getOrDefault((context.applicationContext as PulsarApp).languages.string(R.string.license_read_error, name))
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text(text(R.string.licenses), fontFamily = Display) },
        text = {
            Box(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                Text(text, color = Muted, fontSize = 11.5.sp, lineHeight = 16.sp)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(text(R.string.close), color = Coral) } }
    )
}
