package com.example.localplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Interpolates the playback position between the (coarse) polled values, paced to the selected display
 * refresh rate: frames are skipped so work happens at ~[hz] updates per second (60/90/120).
 */
@Composable
fun rememberPacedPosition(polledMs: Long, isPlaying: Boolean, durationMs: Long, hz: Float, enabled: Boolean): Long {
    var shown by remember { mutableLongStateOf(polledMs) }
    var anchorPos by remember { mutableLongStateOf(polledMs) }
    var anchorNs by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(polledMs) {
        anchorPos = polledMs
        anchorNs = System.nanoTime()
        if (!enabled || !isPlaying) shown = polledMs
    }
    LaunchedEffect(enabled, isPlaying, hz) {
        if (!enabled || !isPlaying) { shown = anchorPos; return@LaunchedEffect }
        val minDt = (1_000_000_000f / hz.coerceAtLeast(30f) * 0.92f).toLong()
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (now - last >= minDt) {
                    last = now
                    val predicted = anchorPos + (System.nanoTime() - anchorNs) / 1_000_000L
                    shown = if (durationMs > 0) predicted.coerceAtMost(durationMs) else predicted
                }
            }
        }
    }
    return if (enabled) shown else polledMs
}

private fun buildEnvelope(amps: FloatArray, size: Size, points: Int = 120): Path {
    val p = Path()
    val cy = size.height / 2f
    val n = points.coerceAtMost(amps.size)
    val xs = FloatArray(n) { it * size.width / (n - 1) }
    val hs = FloatArray(n) { j ->
        val from = j * amps.size / n
        val to = ((j + 1) * amps.size / n).coerceAtLeast(from + 1).coerceAtMost(amps.size)
        var s = 0f
        for (k in from until to) s += amps[k]
        (s / (to - from)) * cy * 0.92f + 1.5f
    }
    p.moveTo(xs[0], cy - hs[0])
    for (i in 1 until n) {
        val mx = (xs[i - 1] + xs[i]) / 2f
        p.cubicTo(mx, cy - hs[i - 1], mx, cy - hs[i], xs[i], cy - hs[i])
    }
    p.lineTo(xs[n - 1], cy + hs[n - 1])
    for (i in n - 1 downTo 1) {
        val mx = (xs[i - 1] + xs[i]) / 2f
        p.cubicTo(mx, cy + hs[i], mx, cy + hs[i - 1], xs[i - 1], cy + hs[i - 1])
    }
    p.close()
    return p
}

@Composable
fun WaveformScrubber(
    amps: FloatArray?,
    progress: Float,
    accent: Color,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeekFraction)
    Box(modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { drag?.let { f -> seek(f) }; drag = null },
                        onDragCancel = { drag = null }
                    ) { change, _ ->
                        change.consume()
                        drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .drawWithCache {
                    val path = if (amps != null && amps.size > 8) buildEnvelope(amps, size) else null
                    val brush = Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.35f), accent, accent.copy(alpha = 0.35f))
                    )
                    onDrawBehind {
                        val p = (drag ?: progress).coerceIn(0f, 1f)
                        val x = size.width * p
                        if (path == null) {
                            drawLine(
                                Color.White.copy(alpha = 0.2f), Offset(0f, size.height / 2),
                                Offset(size.width, size.height / 2), 2.dp.toPx(), StrokeCap.Round
                            )
                        } else {
                            drawPath(path, Color.White.copy(alpha = 0.16f))
                            clipRect(left = 0f, top = 0f, right = x, bottom = size.height) {
                                drawPath(path, brush)
                            }
                        }
                        drawLine(Color.White, Offset(x, 6.dp.toPx()), Offset(x, size.height - 6.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                    }
                }
        ) {}
        if (amps == null) {
            Text(
                "Analyzing…", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
