package com.example.localplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.localplayer.data.LyricsData

@Composable
fun LyricsView(
    lyrics: LyricsData?,
    positionMs: Long,
    lowProfile: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val lines = remember(lyrics) { lyrics?.parsed?.lines.orEmpty() }
    if (lyrics == null || lines.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "No lyrics found.\nUse the ⋮ menu → Lyrics to paste, edit or fetch them.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        }
        return
    }
    val synced = lyrics.parsed.synced
    val offset = lyrics.offsetMs
    val active = if (synced) lines.indexOfLast { it.timeMs + offset <= positionMs } else -1
    val listState = rememberLazyListState()

    if (synced && !lowProfile) {
        LaunchedEffect(active) {
            if (active >= 0) {
                val vp = listState.layoutInfo.viewportSize.height
                listState.animateScrollToItem(active, scrollOffset = -(vp / 3))
            }
        }
    }

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        itemsIndexed(lines) { i, line ->
            val isActive = i == active
            val txt = line.text.ifBlank { "···" }
            val clickMod = if (synced) Modifier.clickable { onSeek((line.timeMs + offset).coerceAtLeast(0)) } else Modifier
            if (lowProfile) {
                // Static, no animation: plain text, active line simply brighter.
                Text(
                    txt,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isActive || !synced) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().then(clickMod).padding(horizontal = 16.dp, vertical = 8.dp)
                )
            } else if (!synced) {
                Text(
                    txt,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                )
            } else {
                val scale by animateFloatAsState(if (isActive) 1.12f else 1f, label = "lyricScale")
                val color by animateColorAsState(
                    if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    label = "lyricColor"
                )
                Text(
                    txt,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                    color = color,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(clickMod)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                )
            }
        }
    }
}
