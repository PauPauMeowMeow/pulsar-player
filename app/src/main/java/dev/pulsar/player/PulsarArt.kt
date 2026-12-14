package dev.pulsar.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

internal object CoverStore {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val missing = object : LruCache<String, Boolean>(80) {}
    private val coverIo = Dispatchers.IO.limitedParallelism(3)

    suspend fun load(context: Context, track: Track, maxDimension: Int): ImageBitmap? = withContext(coverIo) {
        val key = "${track.id}:$maxDimension"
        cache.get(key)?.let { return@withContext it.asImageBitmap() }
        if (missing.get(key) == true) return@withContext null
        val bitmap = decode(context, track, maxDimension)
        if (bitmap != null) {
            cache.put(key, bitmap)
            bitmap.asImageBitmap()
        } else {
            missing.put(key, true)
            null
        }
    }

    private fun decode(context: Context, track: Track, maxDimension: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(track.id))
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.size > 12 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            if (bounds.outWidth.toLong() * bounds.outHeight.toLong() > 80_000_000L) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDimension) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}

private class PhaseState(initial: Float) {
    var value by mutableFloatStateOf(initial)
}

@Composable
private fun rememberPulsarPhase(active: Boolean, motion: Boolean): PhaseState {
    val state = remember { PhaseState(1.7f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(active, motion, lifecycleOwner) {
        if (!active || !motion) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) {
                androidx.compose.runtime.withFrameNanos { now ->
                    if (last == 0L) last = now
                    val elapsed = now - last
                    last = now
                    state.value = (state.value + elapsed / 24_000_000_000f * (2f * PI.toFloat())) % (2f * PI.toFloat())
                }
            }
        }
    }
    return state
}

private data class Star(val x: Float, val y: Float, val size: Float, val alpha: Float, val cross: Boolean)

@Composable
fun PulsarArt(modifier: Modifier, active: Boolean, seed: Int = 0, cover: ImageBitmap? = null) {
    val motion = LocalMotion.current
    val phaseState = rememberPulsarPhase(active, motion)
    val stars = remember(seed) {
        val random = Random(seed * 977 + 41)
        List(34) {
            Star(
                random.nextFloat(),
                random.nextFloat(),
                0.8f + random.nextFloat() * 1.8f,
                0.18f + random.nextFloat() * 0.45f,
                random.nextInt(5) == 0
            )
        }
    }

    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val dimension = size.minDimension
            if (dimension <= 0f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = dimension * 0.455f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x5C641220), Color(0x2BDA493E), Color.Transparent),
                    center = center,
                    radius = radius * 1.55f
                ),
                radius = radius * 1.55f,
                center = center
            )
            stars.forEach { star ->
                val p = Offset(star.x * size.width, star.y * size.height)
                val color = Color(0xFFFFF0DC).copy(alpha = star.alpha)
                if (star.cross) {
                    val s = star.size * 2.1f
                    drawLine(color, Offset(p.x - s, p.y), Offset(p.x + s, p.y), strokeWidth = 1f)
                    drawLine(color, Offset(p.x, p.y - s), Offset(p.x, p.y + s), strokeWidth = 1f)
                } else {
                    drawCircle(color, star.size, p)
                }
            }
        }

        Spacer(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    val p = phaseState.value
                    rotationZ = -17f + p * 180f / PI.toFloat()
                    scaleX = 0.987f + 0.012f * sin(2f * p)
                    scaleY = 0.975f + 0.022f * cos(3f * p)
                }
                .drawWithCache {
                    val dimension = size.minDimension
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = dimension * 0.455f
                    val fixedPhase = 1.7f
                    val filamentCount = 42
                    val steps = 96
                    val strokeWidth = (dimension / 555f).coerceIn(0.85f, 2.2f)
                    val paths = List(filamentCount) { j ->
                        val path = Path()
                        val v = j * 2f * PI.toFloat() / filamentCount
                        for (i in 0..steps) {
                            val t = i * 2f * PI.toFloat() / steps
                            val twist = v + 2f * t + fixedPhase + 0.36f * sin(3f * t - fixedPhase)
                            val wave = 0.055f * sin(3f * t + fixedPhase) + 0.03f * cos(5f * t - fixedPhase)
                            val a = 0.755f + wave + (0.197f + 0.034f * sin(t * 3f + fixedPhase)) * cos(twist)
                            val x = radius * a * cos(t)
                            val y = radius * (a * sin(t) * 0.89f + 0.158f * sin(twist))
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        path.close()
                        path
                    }
                    val brushes = List(filamentCount) { index ->
                        val depth = 0.35f + 0.65f * (index + 1f) / filamentCount
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFFFD298).copy(alpha = 0.37f + depth * 0.46f),
                                Color(0xFFFF6840).copy(alpha = 0.29f + depth * 0.45f),
                                Color(0xFFFF2983).copy(alpha = 0.24f + depth * 0.42f)
                            ),
                            start = Offset(-radius * 0.72f, -radius * 0.84f),
                            end = Offset(radius * 0.74f, radius * 0.86f)
                        )
                    }
                    val dash = PathEffect.dashPathEffect(floatArrayOf(1.5f, 12f), fixedPhase * radius * 0.08f)
                    val sparks = List(5) { k ->
                        val a = fixedPhase * (0.55f + k * 0.04f) + k * 2f * PI.toFloat() / 5f
                        val orbit = radius * (0.84f + 0.08f * sin(k * 1.7f))
                        Offset(orbit * cos(a), orbit * 0.88f * sin(a))
                    }
                    onDrawBehind {
                        if (dimension <= 0f) return@onDrawBehind
                        withTransform({ translate(center.x, center.y) }) {
                            for (j in 0 until filamentCount) {
                                drawPath(paths[j], brushes[j], style = Stroke(width = strokeWidth))
                            }
                            drawCircle(
                                color = Color(0xFFFFC88E).copy(alpha = 0.46f),
                                radius = radius * 1.01f,
                                center = Offset.Zero,
                                style = Stroke(width = 1.1f, pathEffect = dash)
                            )
                            sparks.forEachIndexed { k, p ->
                                drawCircle(Color(0xFFFFD3A5).copy(alpha = 0.72f), dimension * 0.006f + k % 2, p)
                                drawCircle(Color(0xFFFF755D).copy(alpha = 0.18f), dimension * 0.016f, p)
                            }
                        }
                    }
                }
        )

        Canvas(Modifier.matchParentSize()) {
            val dimension = size.minDimension
            if (dimension <= 0f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = dimension * 0.455f
            val coreRadius = radius * if (cover != null) 0.49f else 0.315f
            drawCircle(Color(0xE60D0B12), coreRadius * 1.04f, center)
            if (cover != null) {
                val corePath = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, coreRadius)) }
                drawContext.canvas.save()
                drawContext.canvas.clipPath(corePath)
                val source = min(cover.width, cover.height)
                val dst = (coreRadius * 2f).toInt().coerceAtLeast(1)
                drawImage(
                    image = cover,
                    srcOffset = IntOffset((cover.width - source) / 2, (cover.height - source) / 2),
                    srcSize = IntSize(source, source),
                    dstOffset = IntOffset((center.x - coreRadius).toInt(), (center.y - coreRadius).toInt()),
                    dstSize = IntSize(dst, dst)
                )
                drawContext.canvas.restore()
            } else {
                val sparkle = Path()
                val long = coreRadius * 0.92f
                val thin = coreRadius * 0.105f
                sparkle.moveTo(center.x, center.y - long)
                sparkle.lineTo(center.x + thin, center.y - thin)
                sparkle.lineTo(center.x + long, center.y)
                sparkle.lineTo(center.x + thin, center.y + thin)
                sparkle.lineTo(center.x, center.y + long)
                sparkle.lineTo(center.x - thin, center.y + thin)
                sparkle.lineTo(center.x - long, center.y)
                sparkle.lineTo(center.x - thin, center.y - thin)
                sparkle.close()
                drawPath(
                    sparkle,
                    brush = Brush.radialGradient(
                        colors = listOf(Ice, Peach.copy(alpha = 0.85f), Coral.copy(alpha = 0.35f)),
                        center = center,
                        radius = long
                    )
                )
                drawCircle(Ice, coreRadius * 0.095f, center)
            }
            drawCircle(Color(0xFFFFD9A8).copy(alpha = 0.88f), coreRadius * 1.04f, center, style = Stroke(1.5f))
            drawCircle(Color(0xFFFF755D).copy(alpha = 0.35f), coreRadius * 1.16f, center, style = Stroke(0.9f))
        }
    }
}

@Composable
fun TrackCover(track: Track, modifier: Modifier, fullSize: Boolean = false) {
    val context = LocalContext.current.applicationContext
    val cover by produceState<ImageBitmap?>(initialValue = null, track.id, fullSize) {
        value = CoverStore.load(context, track, if (fullSize) 1024 else 256)
    }
    Box(modifier) {
        val image = cover
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            FallbackCover(track, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun FallbackCover(track: Track, modifier: Modifier) {
    val palette = remember(track.id) {
        val palettes = listOf(
            listOf(Color(0xFF4E183D), Color(0xFFE9578B), Color(0xFFFFB179)),
            listOf(Color(0xFF142B3A), Color(0xFF4BC0C8), Color(0xFFFFD08A)),
            listOf(Color(0xFF251847), Color(0xFF8768F2), Color(0xFFFF778D)),
            listOf(Color(0xFF193522), Color(0xFF68B77E), Color(0xFFFFC86B)),
            listOf(Color(0xFF3B1A18), Color(0xFFE66B50), Color(0xFFFFF0B8))
        )
        palettes[(track.id.hashCode() and Int.MAX_VALUE) % palettes.size]
    }
    Canvas(modifier) {
        drawRect(
            Brush.linearGradient(
                colors = listOf(palette[0], palette[0].copy(alpha = 0.65f), palette[1].copy(alpha = 0.6f)),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        )
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension
        for (i in 0 until 9) {
            val inset = r * (0.08f + i * 0.045f)
            drawOval(
                color = palette[2].copy(alpha = 0.11f + i * 0.018f),
                topLeft = Offset(cx - r * 0.58f + inset * 0.3f, cy - r * 0.3f + inset),
                size = androidx.compose.ui.geometry.Size(r * 1.12f - inset * 0.6f, r * 0.58f - inset * 0.35f),
                style = Stroke(width = 1f)
            )
        }
        val sr = r * 0.115f
        val star = Path()
        star.moveTo(cx, cy - sr)
        star.lineTo(cx + sr * 0.18f, cy - sr * 0.18f)
        star.lineTo(cx + sr, cy)
        star.lineTo(cx + sr * 0.18f, cy + sr * 0.18f)
        star.lineTo(cx, cy + sr)
        star.lineTo(cx - sr * 0.18f, cy + sr * 0.18f)
        star.lineTo(cx - sr, cy)
        star.lineTo(cx - sr * 0.18f, cy - sr * 0.18f)
        star.close()
        drawPath(star, palette[2].copy(alpha = 0.9f))
    }
}
