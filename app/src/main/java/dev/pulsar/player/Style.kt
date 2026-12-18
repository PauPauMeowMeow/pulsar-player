package dev.pulsar.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.util.Locale

val Ink = Color(0xFF0C0B11)
val Panel = Color(0xFF1C1923)
val Coral = Color(0xFFFF775D)
val Ice = Color(0xFFFFF8F1)
val Muted = Color(0xFFB9B2C2)
val Peach = Color(0xFFFFB179)
val Rose = Color(0xFFE9578B)
val Gold = Color(0xFFFFC86B)
val Mint = Color(0xFF8DE9C4)
val Line = Color(0x33FFF0E5)
val ErrorRed = Color(0xFFFF5252)

@OptIn(ExperimentalTextApi::class)
val Display = FontFamily(
    Font(
        R.font.unbounded,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(670))
    )
)

@OptIn(ExperimentalTextApi::class)
val Body = FontFamily(
    Font(R.font.manrope, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(430))),
    Font(R.font.manrope, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(570))),
    Font(R.font.manrope, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(650))),
    Font(R.font.manrope, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(760)))
)

val LocalMotion = staticCompositionLocalOf { true }

private val PulsarColors = darkColorScheme(
    primary = Coral,
    onPrimary = Ink,
    primaryContainer = Color(0xFF55251F),
    onPrimaryContainer = Ice,
    secondary = Peach,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF3D2A2A),
    onSecondaryContainer = Ice,
    tertiary = Rose,
    background = Ink,
    onBackground = Ice,
    surface = Ink,
    onSurface = Ice,
    surfaceVariant = Panel,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Color(0xFFFF8A80)
)

private val PulsarTypography = Typography(
    displaySmall = Typography().displaySmall.copy(fontFamily = Display, letterSpacing = (-0.8).sp),
    headlineLarge = Typography().headlineLarge.copy(fontFamily = Display, letterSpacing = (-0.7).sp),
    headlineMedium = Typography().headlineMedium.copy(fontFamily = Display, letterSpacing = (-0.5).sp),
    headlineSmall = Typography().headlineSmall.copy(fontFamily = Display, letterSpacing = (-0.3).sp),
    titleLarge = Typography().titleLarge.copy(fontFamily = Body, letterSpacing = 0.sp),
    titleMedium = Typography().titleMedium.copy(fontFamily = Body),
    bodyLarge = Typography().bodyLarge.copy(fontFamily = Body),
    bodyMedium = Typography().bodyMedium.copy(fontFamily = Body),
    bodySmall = Typography().bodySmall.copy(fontFamily = Body),
    labelLarge = Typography().labelLarge.copy(fontFamily = Body),
    labelMedium = Typography().labelMedium.copy(fontFamily = Body),
    labelSmall = Typography().labelSmall.copy(fontFamily = Body)
)

@Composable
fun PulsarTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PulsarColors,
        typography = PulsarTypography,
        content = content
    )
}

@Composable
fun Atmosphere(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(Ink)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x33291532), Color.Transparent),
                center = Offset(size.width * 0.16f, size.height * 0.08f),
                radius = size.minDimension * 0.95f
            ),
            radius = size.minDimension * 0.95f,
            center = Offset(size.width * 0.16f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x25FF684E), Color.Transparent),
                center = Offset(size.width * 1.05f, size.height * 0.58f),
                radius = size.minDimension * 0.82f
            ),
            radius = size.minDimension * 0.82f,
            center = Offset(size.width * 1.05f, size.height * 0.58f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x1BFF9A72), Color.Transparent),
                center = Offset(size.width * 0.3f, size.height * 1.04f),
                radius = size.minDimension * 0.68f
            ),
            radius = size.minDimension * 0.68f,
            center = Offset(size.width * 0.3f, size.height * 1.04f)
        )
    }
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val total = ms / 1000L
    val hours = total / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%d:%02d", minutes, seconds)
}

fun formatBytes(bytes: Long, units: List<String>): String {
    if (bytes <= 0L) return "—"
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return String.format(Locale.US, if (value >= 10.0 || unit == 0) "%.0f %s" else "%.1f %s", value, units[unit])
}

fun codecLabel(track: Track): String = track.extension.uppercase(Locale.ROOT).ifBlank { "AUDIO" }

fun qualityLabel(track: Track, kilohertz: String, hertz: String, bits: String, kilobits: String): String? {
    val parts = mutableListOf<String>()
    if (track.sampleRate > 0) parts += if (track.sampleRate % 1000 == 0) kilohertz.format(track.sampleRate / 1000) else hertz.format(track.sampleRate)
    if (track.bits > 0) parts += bits.format(track.bits)
    if (track.bitrate > 0) parts += kilobits.format(track.bitrate / 1000)
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

fun totalDuration(tracks: List<Track>): String = formatDuration(tracks.sumOf { it.durationMs })
