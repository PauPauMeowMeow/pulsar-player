package dev.pulsar.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun BrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(Color(0xFF211724), radius = r, center = c)
        drawOval(
            color = Coral,
            topLeft = Offset(r * 0.16f, r * 0.62f),
            size = androidx.compose.ui.geometry.Size(r * 1.68f, r * 0.78f),
            style = Stroke(width = r * 0.13f)
        )
        val star = Path()
        val sr = r * 0.34f
        star.moveTo(c.x, c.y - sr)
        star.lineTo(c.x + sr * 0.22f, c.y - sr * 0.22f)
        star.lineTo(c.x + sr, c.y)
        star.lineTo(c.x + sr * 0.22f, c.y + sr * 0.22f)
        star.lineTo(c.x, c.y + sr)
        star.lineTo(c.x - sr * 0.22f, c.y + sr * 0.22f)
        star.lineTo(c.x - sr, c.y)
        star.lineTo(c.x - sr * 0.22f, c.y - sr * 0.22f)
        star.close()
        drawPath(star, Ice)
    }
}

@Composable
fun SectionHeader(title: String, actions: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            text = title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge.copy(
                fontFamily = Display,
                fontWeight = FontWeight.Bold,
                color = Ice,
                letterSpacing = (-0.5).sp,
                lineHeight = TextUnit.Unspecified
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 19.sp, maxFontSize = 30.sp, stepSize = 1.sp)
        )
        if (actions != null) {
            Spacer(Modifier.width(10.dp))
            actions()
        }
    }
    Spacer(Modifier.height(3.dp))
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        modifier = modifier.height(56.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        if (enabled) listOf(Peach, Coral, Rose) else listOf(Color(0xFF584D55), Color(0xFF443B43))
                    )
                )
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(text, color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (icon != null) {
                    Spacer(Modifier.width(9.dp))
                    Icon(icon, contentDescription = null, tint = Ink, modifier = Modifier.size(21.dp))
                }
            }
        }
    }
}

@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (selected) Coral.copy(alpha = 0.24f) else Panel.copy(alpha = 0.78f),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Coral.copy(alpha = 0.7f) else Line),
        modifier = modifier.size(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, tint = if (selected) Coral else Ice, modifier = Modifier.size(23.dp))
        }
    }
}

@Composable
fun LiveBars(active: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val phase = remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(active, motion, lifecycleOwner) {
        if (!active || !motion) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) {
                androidx.compose.runtime.withFrameNanos { now ->
                    if (last == 0L) last = now
                    phase.floatValue += (now - last) / 1_000_000_000f * 5.4f
                    last = now
                }
            }
        }
    }
    Canvas(modifier.width(21.dp).height(18.dp)) {
        val width = size.width / 7f
        for (i in 0 until 4) {
            val wave = if (active && motion) 0.5f + 0.5f * sin(phase.floatValue + i * PI.toFloat() / 2.4f) else 0.45f
            val h = size.height * (0.28f + wave * 0.68f)
            drawLine(
                color = Coral,
                start = Offset(width * (i * 1.8f + 0.5f), size.height),
                end = Offset(width * (i * 1.8f + 0.5f), size.height - h),
                strokeWidth = width * 0.72f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    active: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (active) Coral.copy(alpha = 0.105f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackCover(
            track,
            Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(15.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track.stem,
                    color = if (active) Peach else Ice,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(7.dp))
                CodecChip(track)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                subtitle ?: listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank {
                    if (track.folder.isBlank()) text(R.string.selected_file) else track.folder.removeSuffix("/").substringAfterLast('/')
                },
                color = Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (active) {
            Spacer(Modifier.width(8.dp))
            LiveBars(playing, Modifier.align(Alignment.CenterVertically))
        }
        Spacer(Modifier.width(7.dp))
        Text(formatDuration(track.durationMs), color = Muted, fontSize = 12.5.sp)
        IconButton(onClick = onMenu, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = text(R.string.track_actions_for, track.stem), tint = Muted)
        }
    }
}

@Composable
fun CodecChip(track: Track) {
    Box(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Coral.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(codecLabel(track), color = Peach, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
fun EmptyGlyph(modifier: Modifier = Modifier) {
    Box(modifier.size(58.dp), contentAlignment = Alignment.Center) {
        BrandMark(Modifier.size(58.dp))
        Icon(Icons.Rounded.GraphicEq, null, tint = Ice.copy(alpha = 0.25f), modifier = Modifier.size(20.dp))
    }
}

@Composable
fun LoadingLine(loading: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = loading, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(), modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(color = Coral, strokeWidth = 2.dp, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(text(R.string.scanning_library), color = Muted, fontSize = 12.5.sp)
        }
    }
}
