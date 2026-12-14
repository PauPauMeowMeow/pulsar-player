package dev.pulsar.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min

@Composable
fun MiniPlayer(now: Now, onOpen: () -> Unit, app: PulsarApp, modifier: Modifier = Modifier) {
    val track = now.current ?: return
    val duration = (now.durationMs.takeIf { it > 0 } ?: track.durationMs).coerceAtLeast(1L)
    val motion = LocalMotion.current
    var pull by remember(track.id, now.index, now.queue.size, motion) { mutableFloatStateOf(0f) }
    val slide by animateFloatAsState(if (motion) pull else 0f, spring(stiffness = 850f), label = "miniSwipe")
    val previousDescription = text(R.string.previous_track)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(24.dp, RoundedCornerShape(24.dp), ambientColor = Coral, spotColor = Coral)
            .clip(RoundedCornerShape(24.dp))
            .semantics {
                if (now.queue.size > 1) {
                    customActions = listOf(
                        CustomAccessibilityAction(previousDescription) {
                            app.player.swipe(false)
                            true
                        }
                    )
                }
            }
            .pointerInput(track.id, now.index, now.queue.size, motion) {
                val threshold = 44.dp.toPx()
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        distance = 0f
                        pull = 0f
                    },
                    onDragCancel = {
                        distance = 0f
                        pull = 0f
                    },
                    onDragEnd = {
                        val commit = abs(distance) >= threshold && now.queue.size > 1
                        pull = 0f
                        if (commit) app.player.swipe(forward = distance < 0f)
                        distance = 0f
                    }
                ) { _, dx ->
                    distance += dx
                    if (motion && now.queue.size > 1) pull = distance.coerceIn(-threshold, threshold) * 0.36f
                }
            }
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(24.dp),
        color = Panel.copy(alpha = 0.94f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Coral.copy(alpha = 0.22f))
    ) {
        Column {
            MiniProgress(app.player, duration)
            Row(
                Modifier.padding(start = 9.dp, end = 5.dp, top = 7.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .graphicsLayer { translationX = slide },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TrackCover(track, Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.stem, color = Ice, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist.ifBlank { codecLabel(track) }, color = Muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton({ app.player.toggle() }, Modifier.size(48.dp)) {
                    Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, text(if (now.playing) R.string.pause else R.string.play), tint = Ice, modifier = Modifier.size(29.dp))
                }
                IconButton({ app.player.next() }, Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, text(R.string.next_track), tint = Ice)
                }
            }
        }
    }
}

@Composable
private fun MiniProgress(deck: Deck, duration: Long) {
    val positionState = deck.positionState.collectAsStateWithLifecycle()
    val brush = remember { Brush.horizontalGradient(listOf(Peach, Coral, Rose)) }
    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
        val progress = (positionState.value.toFloat() / duration).coerceIn(0f, 1f)
        drawRect(brush, size = androidx.compose.ui.geometry.Size(size.width * progress, size.height))
    }
}

@Composable
fun PlayerScreen(
    app: PulsarApp,
    now: Now,
    favorite: Boolean,
    onCollapse: () -> Unit,
    onTrackMenu: (Track) -> Unit,
    onQueue: () -> Unit,
    onTimer: () -> Unit
) {
    val track = now.current ?: return
    val context = LocalContext.current.applicationContext
    val cover by produceState<ImageBitmap?>(null, track.id) {
        value = CoverStore.load(context, track, 1024)
    }
    val haptic = LocalHapticFeedback.current
    val motion = LocalMotion.current
    val configuration = LocalConfiguration.current
    val artCap = when {
        configuration.screenHeightDp < 620 -> 225.dp
        configuration.screenHeightDp < 760 -> 275.dp
        else -> 310.dp
    }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val visualizationDescription = text(R.string.visualization_desc)
    val artScale by animateFloatAsState(if (!motion || now.playing) 1f else 0.965f, spring(stiffness = 180f), label = "artScale")

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink.copy(alpha = 0.985f))
    ) {
        Atmosphere()
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onCollapse, Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, text(R.string.collapse_player), tint = Ice)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (now.playing) LiveBars(true, Modifier.size(width = 18.dp, height = 13.dp))
                    else Box(Modifier.size(7.dp).clip(CircleShape).background(Peach))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text(if (now.playing) R.string.now_playing else R.string.paused_state),
                        color = Muted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        letterSpacing = 1.2.sp
                    )
                }
                IconButton({ onTrackMenu(track) }, Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.MoreVert, text(R.string.track_actions), tint = Ice)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .widthIn(max = 400.dp)
                    .heightIn(max = artCap)
                    .aspectRatio(1f)
                    .fillMaxWidth()
                    .pointerInput(track.id) {
                        detectDragGestures(
                            onDragEnd = {
                                if (abs(dragY) > abs(dragX) && dragY > 120f) onCollapse()
                                else if (dragX < -90f) app.player.next()
                                else if (dragX > 90f) app.player.previous()
                                dragX = 0f
                                dragY = 0f
                            },
                            onDragCancel = {
                                dragX = 0f
                                dragY = 0f
                            }
                        ) { _, amount ->
                            dragX += amount.x
                            dragY += amount.y
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                PulsarArt(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = artScale
                            scaleY = artScale
                        }
                        .semantics { contentDescription = visualizationDescription },
                    active = now.playing,
                    seed = track.id.hashCode(),
                    cover = cover
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodecChip(track)
                qualityLabel(track, text(R.string.unit_khz), text(R.string.unit_hz), text(R.string.unit_bits), text(R.string.unit_kbps))?.let {
                    Spacer(Modifier.width(7.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(Panel.copy(alpha = 0.72f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(it, color = Muted, fontSize = 11.5.sp)
                    }
                }
            }
            Spacer(Modifier.height(13.dp))
            key(track.id, track.stem) {
                Text(
                    track.stem.replace('\r', ' ').replace('\n', ' '),
                    modifier = Modifier.fillMaxWidth().then(
                        if (motion) Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 1200,
                            repeatDelayMillis = 1200,
                            spacing = MarqueeSpacing(36.dp),
                            velocity = 34.dp
                        ) else Modifier
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = if (motion) TextOverflow.Clip else TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    color = Ice,
                    fontFamily = Display,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    lineHeight = 29.sp,
                    letterSpacing = (-0.4).sp
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                track.artist.ifBlank { track.album }.ifBlank { text(R.string.unknown_artist) },
                color = Muted,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(14.dp))
            SeekStrip(now, app.player)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(
                    Icons.Rounded.Shuffle,
                    text(if (now.shuffle) R.string.shuffle_off else R.string.shuffle_on),
                    { app.player.shuffle() },
                    selected = now.shuffle
                )
                Spacer(Modifier.weight(1f))
                IconButton({ app.player.previous() }, Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, text(R.string.previous_track), tint = Ice, modifier = Modifier.size(38.dp))
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    onClick = { app.player.toggle() },
                    shape = CircleShape,
                    color = Color.Transparent,
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(28.dp, CircleShape, ambientColor = Coral, spotColor = Coral)
                ) {
                    Box(
                        Modifier.background(Brush.radialGradient(listOf(Peach, Coral, Rose))),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = now.playing,
                            transitionSpec = {
                                if (motion) fadeIn() togetherWith fadeOut() else EnterTransition.None togetherWith ExitTransition.None
                            },
                            label = "playPause"
                        ) { playing ->
                            Icon(
                                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                text(if (playing) R.string.pause else R.string.play),
                                tint = Ink,
                                modifier = Modifier.size(37.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                IconButton({ app.player.next() }, Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, text(R.string.next_track), tint = Ice, modifier = Modifier.size(38.dp))
                }
                Spacer(Modifier.weight(1f))
                RepeatControl(now.loop) { app.player.repeatMode() }
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TimerShortcut(now.sleepUntil, onTimer)
                Spacer(Modifier.width(15.dp))
                PlayerShortcut(Icons.AutoMirrored.Rounded.QueueMusic, text(R.string.queue_count, now.queue.size), onQueue)
                Spacer(Modifier.width(15.dp))
                IconButton({
                    app.library.favorite(track.id)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }, Modifier.size(48.dp)) {
                    AnimatedContent(
                        targetState = favorite,
                        transitionSpec = {
                            if (motion) (scaleIn(initialScale = 0.55f) + fadeIn()) togetherWith (scaleOut(targetScale = 1.35f) + fadeOut())
                            else EnterTransition.None togetherWith ExitTransition.None
                        },
                        label = "favoritePop"
                    ) { checked ->
                        Icon(
                            if (checked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            text(if (checked) R.string.favorite_remove else R.string.favorite_add),
                            tint = if (checked) Rose else Muted,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun RepeatControl(loop: Loop, onClick: () -> Unit) {
    val description = when (loop) {
        Loop.OFF -> text(R.string.repeat_off)
        Loop.ALL -> text(R.string.repeat_all)
        Loop.ONE -> text(R.string.repeat_one)
    }
    RoundIconButton(
        if (loop == Loop.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
        description,
        onClick,
        modifier = Modifier.semantics { stateDescription = description },
        selected = loop != Loop.OFF
    )
}

@Composable
private fun TimerShortcut(sleepUntil: Long, onClick: () -> Unit) {
    val remaining by produceState(initialValue = 0, sleepUntil) {
        while (sleepUntil > 0L) {
            val left = sleepUntil - SystemClock.elapsedRealtime()
            if (left <= 0L) {
                value = 0
                break
            }
            value = ((left + 59_999L) / 60_000L).toInt()
            delay(1_000L)
        }
        if (sleepUntil <= 0L) value = 0
    }
    PlayerShortcut(
        Icons.Rounded.Bedtime,
        if (remaining > 0) text(R.string.timer_active, text(R.string.minutes_short, remaining)) else text(R.string.timer_label),
        onClick
    )
}

@Composable
private fun PlayerShortcut(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = Panel.copy(alpha = 0.7f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Row(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Peach, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, color = Ice, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekStrip(now: Now, deck: Deck) {
    val track = now.current ?: return
    val positionDescription = text(R.string.playback_position)
    val duration = (now.durationMs.takeIf { it > 0 } ?: track.durationMs).coerceAtLeast(1L)
    var preview by remember(track.id) { mutableStateOf<Float?>(null) }
    val positionState = deck.positionState.collectAsStateWithLifecycle()
    val actual = (positionState.value.toFloat() / duration).coerceIn(0f, 1f)
    val value = preview ?: actual
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = value,
            onValueChange = { preview = it },
            onValueChangeFinished = {
                preview?.let { deck.seek((it * duration).toLong()) }
                preview = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(45.dp)
                .semantics { contentDescription = positionDescription },
            colors = SliderDefaults.colors(
                thumbColor = Color.Transparent,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent
            ),
            thumb = {
                Box(Modifier.size(DpSize(2.dp, 28.dp)).background(Ice, RoundedCornerShape(2.dp)))
            },
            track = {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val bars = 42
                    val gap = size.width / bars * 0.32f
                    val width = (size.width - gap * (bars - 1)) / bars
                    val activeBrush = Brush.horizontalGradient(listOf(Peach, Coral, Rose), startX = 0f, endX = size.width)
                    val mutedBrush = Brush.horizontalGradient(listOf(Color(0xFF4A414E), Color(0xFF4A414E)))
                    for (i in 0 until bars) {
                        val center = i + 0.5f
                        val shaped = 0.34f + 0.66f * kotlin.math.sin(center / bars * Math.PI).toFloat()
                        val jitter = 0.74f + 0.26f * kotlin.math.sin(i * 1.91f).toFloat()
                        val h = size.height * 0.36f + size.height * 0.48f * shaped * jitter
                        val x = i * (width + gap)
                        val activePart = (i + 1f) / bars <= value
                        drawRoundRect(
                            brush = if (activePart) activeBrush else mutedBrush,
                            topLeft = Offset(x, (size.height - h) / 2f),
                            size = androidx.compose.ui.geometry.Size(width, h),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(width / 2f, width / 2f)
                        )
                    }
                }
            }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp)) {
            Text(formatDuration((value * duration).toLong()), color = Ice, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(formatDuration(duration), color = Muted, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(app: PulsarApp, now: Now, onDismiss: () -> Unit) {
    val rows = remember(now.queue) {
        val occurrences = mutableMapOf<String, Int>()
        now.queue.map { track ->
            val occurrence = occurrences.getOrDefault(track.id, 0)
            occurrences[track.id] = occurrence + 1
            Triple(track, occurrence, "${track.id}#$occurrence")
        }
    }
    val state = rememberLazyListState()
    LaunchedEffect(now.queue.size) {
        if (now.queue.isNotEmpty()) state.scrollToItem(now.index.coerceIn(0, now.queue.lastIndex))
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel,
        contentColor = Ice
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text(R.string.queue_label), fontFamily = Display, fontSize = 21.sp, modifier = Modifier.weight(1f))
            Text("${now.queue.size}", color = Muted)
        }
        LazyColumn(state = state, contentPadding = PaddingValues(bottom = 34.dp)) {
            itemsIndexed(rows, key = { _, row -> row.third }) { index, row ->
                val track = row.first
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (index == now.index) Coral.copy(alpha = 0.11f) else Color.Transparent)
                        .clickable { app.player.select(index) }
                        .padding(start = 16.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (index == now.index) LiveBars(now.playing) else Text("${index + 1}", color = Muted, fontSize = 12.sp, modifier = Modifier.width(21.dp), textAlign = TextAlign.Center)
                    Spacer(Modifier.width(11.dp))
                    TrackCover(track, Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(track.stem, color = if (index == now.index) Peach else Ice, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist.ifBlank { codecLabel(track) }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ app.player.remove(index) }, Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, text(R.string.remove_queue), tint = Muted)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerSheet(app: PulsarApp, now: Now, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Ice) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Text(text(R.string.sleep_timer), fontFamily = Display, fontSize = 21.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
        val options = listOf(1, 5, 15, 30, 45, 60, 90)
        options.forEach { minutes ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        app.player.sleep(minutes)
                        onDismiss()
                    }
                    .padding(horizontal = 22.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Bedtime, null, tint = Peach, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(countText(R.plurals.minutes_count, minutes), color = Ice, fontSize = 16.sp)
            }
        }
        if (now.sleepUntil > 0L) {
            TextButton(
                {
                    app.player.sleep(0)
                    onDismiss()
                },
                Modifier.padding(horizontal = 18.dp, vertical = 7.dp)
            ) { Text(text(R.string.cancel_timer), color = Coral) }
        }
        Spacer(Modifier.height(28.dp))
        }
    }
}
