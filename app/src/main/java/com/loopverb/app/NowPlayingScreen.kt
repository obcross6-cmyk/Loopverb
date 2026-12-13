package com.loopverb.app

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.io.File

/** Full-screen player: big cover over a blurred copy of it, seek bar with cuts, transport, Effects/Cuts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NowPlayingScreen(
    vm: MainViewModel, song: Song?,
    onClose: () -> Unit, onEffects: () -> Unit, onCuts: () -> Unit, onEdit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val presets by remember { vm.allPresets() }.collectAsState(initial = emptyList())
    val playlistPreset = presets.find { it.id == vm.currentPresetId }
    val cover = song?.coverPath?.let(::File)
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var searchingLyrics by remember { mutableStateOf(false) }
    val allSongs by vm.songs.collectAsState()

    // Not inside a Surface, so set the default text/icon colour (otherwise it's black).
    CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
    // Swallow taps so they don't reach the tabs underneath.
    val glass = rememberHazeState()
    Box(Modifier.fillMaxSize().background(colors.background).clickable(remember { MutableInteractionSource() }, null) {}) {
      // The backdrop the control panel's glass sees: blurred cover (or the ambient blobs) + fade.
      Box(Modifier.fillMaxSize().hazeSource(glass)) {
        AmbientBackground(Modifier.fillMaxSize())
        if (cover != null) {
            // Real blur needs Android 12+; older phones get a faint, unblurred copy instead.
            val blurOk = Build.VERSION.SDK_INT >= 31
            AsyncImage(cover, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(70.dp).alpha(if (blurOk) 0.6f else 0.18f))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, colors.background.copy(alpha = 0.55f), colors.background.copy(alpha = 0.8f)))))
      }

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(LvIcons.Down, "Close player") }
                Text("Now playing", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant)
                Box {
                    IconButton(onClick = { menu = true }, enabled = song != null) { Icon(LvIcons.More, "Player options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Up next") }, onClick = { menu = false; showQueue = true })
                        DropdownMenuItem(text = { Text("Sleep timer") }, onClick = { menu = false; showSleep = true })
                        DropdownMenuItem(text = { Text("Share with effects") }, onClick = { menu = false; song?.let { vm.shareSong(it) } })
                        DropdownMenuItem(text = { Text("Make video") }, onClick = { menu = false; song?.let { vm.openVideo(it) } })
                        if (showLyrics && song != null) {
                            // Lyrics options live here too, so lyrics mode has one ⋮ (not two side by side).
                            if (!song.lyricsSynced.isNullOrBlank()) {
                                DropdownMenuItem(text = { Text("Lyrics earlier (−0.5 s)") }, onClick = { vm.shiftLyrics(song, -500) })
                                DropdownMenuItem(text = { Text("Lyrics later (+0.5 s)") }, onClick = { vm.shiftLyrics(song, 500) })
                            }
                            DropdownMenuItem(text = { Text("Search lyrics…") }, onClick = { menu = false; searchingLyrics = true })
                        }
                        DropdownMenuItem(text = { Text("Edit song") }, onClick = { menu = false; onEdit() })
                    }
                }
            }
            SleepChip(vm, onClick = { showSleep = true })
            if (showLyrics && song != null) {
                // Lyrics mode: small cover + title on one line, lyrics get the rest of the screen.
                LyricsHeader(vm, song, cover, onShowCover = { showLyrics = false })
                LyricsView(vm, song, Modifier.weight(1f).fillMaxWidth())
            } else {
                // Takes whatever height is left, so big phone fonts shrink the cover instead of pushing controls off screen.
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.sizeIn(maxWidth = 420.dp).aspectRatio(1f).shadow(24.dp, RoundedCornerShape(28.dp))
                        .clip(RoundedCornerShape(28.dp)).background(colors.primaryContainer)
                        .clickable(enabled = song != null) { showLyrics = true }, contentAlignment = Alignment.Center) {
                        if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Icon(LvIcons.Note, null, Modifier.size(96.dp), tint = colors.onPrimaryContainer)
                    }
                }
                Text(vm.nowTitle.orEmpty(), style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center)
                song?.artist?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (playlistPreset != null) {
                    Text("Playlist preset: ${playlistPreset.name}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium,
                        color = colors.tertiary)
                }
            }
            Spacer(Modifier.height(16.dp))
            // Controls on one glass panel over the blurred cover.
            Column(Modifier.fillMaxWidth().liquidGlass(glass, 32.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
            SeekBar(vm, song?.let { parseCuts(it.cuts) }.orEmpty())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                val loopOn = vm.repeatMode != Player.REPEAT_MODE_OFF
                IconButton(onClick = vm::cycleRepeat) {
                    Icon(if (vm.repeatMode == Player.REPEAT_MODE_ONE) LvIcons.RepeatOne else LvIcons.Repeat,
                        when (vm.repeatMode) { Player.REPEAT_MODE_ALL -> "Loop all"; Player.REPEAT_MODE_ONE -> "Loop 1"; else -> "Loop off" },
                        tint = if (loopOn) colors.primary else colors.onSurfaceVariant)
                }
                IconButton(onClick = vm::skipPrevious, Modifier.size(56.dp)) { Icon(LvIcons.Previous, "Previous", Modifier.size(34.dp)) }
                FilledIconButton(onClick = vm::togglePlay, Modifier.size(76.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary, contentColor = colors.onPrimary)) {
                    Icon(if (vm.playing) LvIcons.Pause else LvIcons.Play, if (vm.playing) "Pause" else "Play", Modifier.size(40.dp))
                }
                IconButton(onClick = vm::skipNext, Modifier.size(56.dp)) { Icon(LvIcons.Next, "Next", Modifier.size(34.dp)) }
                // Keeps the row symmetric; the loop button's twin.
                Box(Modifier.size(48.dp))
            }
            Spacer(Modifier.height(12.dp))
            // Wraps to a second line with very large fonts.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onEffects, enabled = song != null, colors = glassButton(), contentPadding = glassButtonPadding) {
                    Icon(LvIcons.Effects, null, Modifier.size(18.dp)); Spacer8(); Text("Effects")
                }
                FilledTonalButton(onClick = onCuts, enabled = song != null, colors = glassButton(), contentPadding = glassButtonPadding) {
                    Icon(LvIcons.Cut, null, Modifier.size(18.dp)); Spacer8(); Text("Cuts")
                }
                // A–B loop: tap at A, tap at B (loops between them), tap again to stop.
                FilledTonalButton(onClick = vm::abTap, enabled = song != null, contentPadding = glassButtonPadding,
                    colors = if (vm.abA != null) ButtonDefaults.filledTonalButtonColors(containerColor = colors.tertiary.copy(alpha = 0.35f),
                        contentColor = colors.onBackground) else glassButton()) {
                    Text(when { vm.abA == null -> "A–B"; vm.abB == null -> "Set B"; else -> "A–B ✕" })
                }
                FilledTonalButton(onClick = { showLyrics = !showLyrics }, enabled = song != null, colors = glassButton(), contentPadding = glassButtonPadding) {
                    Icon(if (showLyrics) LvIcons.Note else LvIcons.Lyrics, null, Modifier.size(18.dp)); Spacer8()
                    Text(if (showLyrics) "Cover" else "Lyrics")
                }
            }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
    if (showQueue) QueueSheet(vm, allSongs, onDismiss = { showQueue = false })
    if (showSleep) SleepDialog(vm, onDismiss = { showSleep = false })
    if (searchingLyrics && song != null) {
        val guess = lyricQueries(song.origTitle.ifBlank { song.title }, song.origArtist.ifBlank { song.artist }).firstOrNull()
        LyricsSearchDialog(guess?.first ?: song.title, guess?.second ?: song.artist, onDismiss = { searchingLyrics = false }) { t, a ->
            vm.findLyrics(song, t, a)
        }
    }
}

/** "Sleep in 14:32" / "Stops after this song", only while a sleep timer is on. */
@Composable
private fun SleepChip(vm: MainViewModel, onClick: () -> Unit) {
    val end = vm.sleepEndsAt
    if (end == null && !vm.sleepEndOfSong) return
    // Re-read every second (positionMs ticks anyway while playing; this also works while paused).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val left = end?.let { it - now }
    if (left != null && left <= 0) { LaunchedEffect(Unit) { vm.sleepFinished() }; return }
    Text(
        if (left != null) "Sleep in ${formatTime(left)}" else "Stops after this song",
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

private val glassButtonPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

@Composable
private fun glassButton() = ButtonDefaults.filledTonalButtonColors(containerColor = GlassPalette.ink.copy(alpha = 0.10f), contentColor = MaterialTheme.colorScheme.onBackground)

/** Lyrics mode header: small cover, title/artist, and a ⋮ with timing nudges and search. */
@Composable
private fun LyricsHeader(vm: MainViewModel, song: Song, cover: File?, onShowCover: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer).clickable(onClick = onShowCover),
            contentAlignment = Alignment.Center) {
            if (cover != null) AsyncImage(cover, "Show cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(LvIcons.Note, "Show cover", tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(vm.nowTitle.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Big, bold, animated lyrics. Synced: the sung line is bright and held a third of the way down; others dim and blur. */
@Composable
private fun LyricsView(vm: MainViewModel, song: Song, modifier: Modifier) {
    val lines = remember(song.lyricsSynced) { parseLrc(song.lyricsSynced) }
    // Smoother line changes while lyrics are on screen.
    DisposableEffect(Unit) { vm.fastPosition = true; onDispose { vm.fastPosition = false } }
    // Fade the list into the background at the top and bottom edges.
    val faded = modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.10f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
            blendMode = BlendMode.DstIn)
    }
    when {
        lines.isNotEmpty() -> SyncedLyrics(lines, vm, faded)
        !song.lyricsPlain.isNullOrBlank() -> Column(faded.verticalScroll(rememberScrollState()).padding(vertical = 40.dp)) {
            Text("NOT TIMED", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(bottom = 12.dp))
            Text(song.lyricsPlain, style = LyricStyle().copy(fontSize = LyricStyle().fontSize * 0.8f), color = GlassPalette.ink.copy(alpha = 0.9f))
        }
        else -> Box(modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(LvIcons.Lyrics, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                Text(when (song.lyricsState) {
                    LyricsState.INSTRUMENTAL -> "Instrumental"
                    LyricsState.NONE -> "No lyrics found"
                    else -> "Looking for lyrics…"
                }, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                Text(when (song.lyricsState) {
                    LyricsState.INSTRUMENTAL -> "No words in this one."
                    LyricsState.NONE -> "Try ⋮ → Search lyrics with the real song name."
                    else -> "Needs internet the first time; after that they work offline."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun LyricStyle() = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, lineHeight = MaterialTheme.typography.headlineSmall.fontSize * 1.25f)

@Composable
private fun SyncedLyrics(lines: List<LrcLine>, vm: MainViewModel, modifier: Modifier) {
    val state = rememberLazyListState()
    val current = currentLine(lines, vm.positionMs)
    val dragged by state.interactionSource.collectIsDraggedAsState()
    var lastDrag by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) { if (dragged) lastDrag = System.currentTimeMillis() }
    // Follow the song, but leave the user alone for 3 s after they scroll by hand.
    LaunchedEffect(current) {
        if (current >= 0 && !dragged && System.currentTimeMillis() - lastDrag > 3_000) state.animateScrollToItem(current)
    }
    BoxWithConstraints(modifier) {
        val top = maxHeight * 0.30f
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = top, bottom = maxHeight - top)) {
            itemsIndexed(lines) { i, line ->
                LyricLine(line, i, current, onTap = { vm.seekTo(line.timeMs) })
            }
        }
    }
}

@Composable
private fun LyricLine(line: LrcLine, i: Int, current: Int, onTap: () -> Unit) {
    val now = i == current
    val distance = if (current < 0) i + 1 else kotlin.math.abs(i - current)
    val alpha by animateFloatAsState(when { now -> 1f; i < current -> 0.32f; else -> 0.5f }, tween(350), label = "alpha")
    val scale by animateFloatAsState(if (now) 1f else 0.92f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "scale")
    // Soft blur on lines away from the sung one (Android 12+; a no-op before).
    val blur by animateDpAsState(if (now) 0.dp else (distance.coerceAtMost(3) * 1.2f).dp, tween(350), label = "blur")
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) }
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onTap)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        if (line.text.isBlank()) {
            InstrumentalDots(active = now, alpha = alpha)
        } else {
            Text(line.text, style = LyricStyle(), color = GlassPalette.ink.copy(alpha = alpha), modifier = Modifier.blur(blur))
        }
    }
}

/** "• • •" for gaps between sung lines; breathes while it's the current line. */
@Composable
private fun InstrumentalDots(active: Boolean, alpha: Float) {
    val t = rememberInfiniteTransition(label = "dots")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
        repeat(3) { k ->
            val wave = if (active) (0.5f + 0.5f * kotlin.math.sin((phase - k * 0.18f) * 2 * Math.PI).toFloat()) else 0f
            Box(Modifier.size(12.dp).graphicsLayer { val sc = 0.8f + 0.4f * wave; scaleX = sc; scaleY = sc }
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(GlassPalette.ink.copy(alpha = if (active) 0.45f + 0.55f * wave else alpha)))
        }
    }
}

@Composable
private fun LyricsSearchDialog(track: String, artist: String, onDismiss: () -> Unit, onSearch: (String, String) -> Unit) {
    var t by remember { mutableStateOf(track) }
    var a by remember { mutableStateOf(artist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search lyrics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Use the real song name and artist, not the video title.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(t, { t = it }, label = { Text("Song") }, singleLine = true)
                OutlinedTextField(a, { a = it }, label = { Text("Artist") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSearch(t, a); onDismiss() }, enabled = t.isNotBlank()) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
