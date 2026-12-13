package com.loopverb.app

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Make video: pick a style while a live preview plays, then render the MP4 (keep the app open meanwhile). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MakeVideoSheet(vm: MainViewModel, song: Song, onDismiss: () -> Unit) {
    var style by remember { mutableStateOf(VIDEO_STYLES[0]) }
    val rendering = vm.videoProgress != null
    val timeline = remember(song) { EditTimeline(song.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE / 4, parseCuts(song.cuts), song.speed) }
    val lyrics = remember(song) { timeline.lyrics(parseLrc(song.lyricsSynced)) }
    val cover by produceState<android.graphics.Bitmap?>(null, song.coverPath) {
        value = withContext(Dispatchers.IO) { song.coverPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() } }
    }
    // The preview uses the real drawing code at full size, scaled down. Built off the main thread (it blurs the cover).
    val renderer by produceState<VideoRenderer?>(null, style, cover) {
        value = withContext(Dispatchers.Default) {
            VideoRenderer(cover, song.title, song.artist, lyrics, timeline.outDurationMs.takeIf { song.durationMs > 0 } ?: 0, style)
        }
    }
    // Start the preview just before the first lyric, so you see how lyrics look.
    val startFrame = remember(lyrics) { ((lyrics.firstOrNull { it.text.isNotBlank() }?.timeMs ?: 0L) * VIDEO_FPS / 1000 - VIDEO_FPS).toInt().coerceAtLeast(0) }
    var frame by remember(renderer) { mutableIntStateOf(startFrame) }
    LaunchedEffect(renderer) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now -> frame = startFrame + ((now - start) / (1_000_000_000L / VIDEO_FPS)).toInt() }
    }
    // Rendering stops if the phone sleeps: keep the screen on while it runs.
    val view = LocalView.current
    DisposableEffect(rendering) { view.keepScreenOn = rendering; onDispose { view.keepScreenOn = false } }

    // Closing while it renders is fine: the render carries on, with progress and Cancel in the status strip.
    // (Refusing to close left an invisible sheet over the app that swallowed every tap, Cancel included.)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()) {
            Text("Make video", style = MaterialTheme.typography.headlineSmall)
            Text(song.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.height(380.dp).aspectRatio(VIDEO_W / VIDEO_H.toFloat()).clip(RoundedCornerShape(18.dp))) {
                    val r = renderer ?: return@Canvas
                    val (level, bass, kick) = previewBeat(frame, VIDEO_FPS)
                    drawIntoCanvas { c ->
                        val nc = c.nativeCanvas
                        nc.save(); nc.scale(size.width / VIDEO_W, size.height / VIDEO_H)
                        r.draw(nc, frame, level, bass, kick)
                        nc.restore()
                    }
                }
            }
            Text("Style", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VIDEO_STYLES.forEach { s -> FilterChip(selected = s == style, enabled = !rendering, onClick = { style = s }, label = { Text(s.label) }) }
            }
            val len = if (song.durationMs > 0) formatTime(timeline.outDurationMs) else "?"
            val speed = if (song.speed != 1f) " at ${"%.2f".format(song.speed).trimEnd('0').trimEnd('.')}× speed" else ""
            Text("Length $len$speed · " + if (lyrics.any { it.text.isNotBlank() }) "with synced lyrics" else "no synced lyrics, so none shown",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Text("The preview pulses to a steady beat; the video follows the song.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            val progress = vm.videoProgress
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rendering ${(progress * 100).toInt()}%. Keep Loopverb open.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = vm::cancelVideo) { Text("Cancel") }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { vm.makeVideo(song, style) }, enabled = !vm.busy && renderer != null) { Text("Make video") }
                    if (vm.lastVideo != null) OutlinedButton(onClick = vm::shareVideo) { Text("Share video") }
                }
                if (vm.lastVideo != null) Text("Saved to Movies/Loopverb.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 16.dp))
            }
        }
    }
}
