package com.loopverb.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private enum class Tab(val label: String) { Library("Library"), Playlists("Playlists"), Presets("Presets") }

/** Root: tabs at the bottom, mini player above them, full-screen player on top when opened. */
@Composable
fun LoopverbApp(vm: MainViewModel) {
    val songs by vm.songs.collectAsState()
    val playlists by vm.playlists.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    var openPlaylistId by rememberSaveable { mutableStateOf<Long?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Song?>(null) }
    var showEffects by remember { mutableStateOf(false) }
    var showCuts by remember { mutableStateOf(false) }
    val current = songs.find { it.id.toString() == vm.currentId }
    val focus = LocalFocusManager.current

    BackHandler(enabled = playerOpen) { playerOpen = false }
    BackHandler(enabled = !playerOpen && tab == Tab.Playlists && openPlaylistId != null) { openPlaylistId = null }

    val haze = rememberHazeState()
    CompositionLocalProvider(LocalHaze provides haze, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Box(Modifier.fillMaxSize()) {
        // zIndex 0: what every glass surface sees; the content below is zIndex 1.
        AmbientBackground(Modifier.fillMaxSize().hazeSource(haze, zIndex = 0f))
        Scaffold(
            // Tapping outside the search/link box drops the keyboard.
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { focus.clearFocus() } },
            containerColor = Color.Transparent,
            // Transparent container gives no text colour of its own; keep text light.
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                // Floating glass pills; the list scrolls underneath them.
                Column(Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusStrip(vm)
                    if (vm.nowTitle != null) MiniPlayer(vm, current, onOpen = { playerOpen = true })
                    NavigationBar(
                        modifier = Modifier.liquidGlass(haze, 28.dp, tint = BarTint, blur = BarBlur),
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0),
                    ) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { if (tab == t && t == Tab.Playlists) openPlaylistId = null; tab = t },
                                icon = { Icon(t.icon(), null) },
                                label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().hazeSource(haze, zIndex = 1f).padding(top = padding.calculateTopPadding())) {
              CompositionLocalProvider(LocalBottomBarHeight provides padding.calculateBottomPadding()) {
                when (tab) {
                    Tab.Library -> LibraryTab(vm, songs, onEdit = { editing = it })
                    Tab.Playlists -> Column {
                        val open = playlists.find { it.id == openPlaylistId }
                        if (open != null) PlaylistDetail(open, songs, vm, onBack = { openPlaylistId = null })
                        else {
                            ScreenTitle("Playlists")
                            PlaylistList(playlists, vm, onOpen = { openPlaylistId = it.id })
                        }
                    }
                    Tab.Presets -> PresetsTab(vm, songs)
                }
              }
            }
        }

        AnimatedVisibility(playerOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            NowPlayingScreen(
                vm, current,
                onClose = { playerOpen = false },
                onEffects = { showEffects = true },
                onCuts = { showCuts = true },
                onEdit = { editing = current },
            )
        }
    }
    }

    if (showEffects && current != null) EffectsSheet(current, vm, onDismiss = { showEffects = false })
    if (showCuts && current != null) CutsDialog(current, vm, onDismiss = { showCuts = false })
    vm.pendingShare?.let { ShareDialog(vm, it, vm.pendingShareExisting) }
    vm.videoSong?.let { MakeVideoSheet(vm, it, onDismiss = { vm.videoSong = null }) }
    // Look up the live row so the dialog shows a new cover as soon as it's saved.
    editing?.let { e -> songs.find { it.id == e.id } }?.let { song -> EditSongDialog(song, vm, onDismiss = { editing = null }) }
}

private fun Tab.icon() = when (this) { Tab.Library -> LvIcons.Library; Tab.Playlists -> LvIcons.Playlists; Tab.Presets -> LvIcons.Tune }

@Composable
internal fun ScreenTitle(text: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
        actions()
    }
}

private enum class Sort(val label: String) { Recent("Recent"), Title("Title"), Artist("Artist") }

/** Songs, with one box that searches the library or, given a link, imports it. */
@Composable
private fun LibraryTab(vm: MainViewModel, songs: List<Song>, onEdit: (Song) -> Unit) {
    var sort by rememberSaveable { mutableStateOf(Sort.Recent) }
    var menu by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val text = vm.url.trim()
    val isShare = findShareToken(text) != null // a Loopverb song link someone sent
    val isLink = isShare || text.startsWith("http://") || text.startsWith("https://")
    val sorted = when (sort) {
        Sort.Recent -> songs
        Sort.Title -> songs.sortedBy { it.title.lowercase() }
        Sort.Artist -> songs.sortedWith(compareBy({ it.artist.lowercase().ifBlank { "\uFFFF" } }, { it.title.lowercase() }))
    }
    val shown = sorted.filter { isLink || text.isEmpty() || it.title.contains(text, true) || it.artist.contains(text, true) }
    val startImport = { focus.clearFocus(); vm.import() }
    // A new import lands at the top of "Recent": scroll up so it's visible (the list otherwise keeps its place).
    val listState = rememberLazyListState()
    val newest = songs.firstOrNull()?.id
    LaunchedEffect(newest) { if (sort == Sort.Recent && newest != null) listState.animateScrollToItem(0) }
    if (menu) SettingsSheet(vm, onDismiss = { menu = false })

    Column {
        ScreenTitle("Loopverb") {
            Box {
                // All settings (volume, crossfade, headphones, look, backup, downloader) live in one sheet.
                IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "Settings" }) { Icon(LvIcons.More, null) }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.url,
                onValueChange = { vm.url = it },
                placeholder = { Text("Search, or paste a link", maxLines = 1) },
                leadingIcon = { Icon(if (isLink) LvIcons.Download else LvIcons.Search, null) },
                trailingIcon = if (vm.url.isNotEmpty()) {
                    { IconButton(onClick = { vm.url = "" }) { Icon(LvIcons.Close, "Clear") } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedBorderColor = GlassPalette.ink.copy(alpha = 0.18f),
                ),
                keyboardOptions = KeyboardOptions(imeAction = if (isLink) ImeAction.Go else ImeAction.Search),
                keyboardActions = KeyboardActions(onGo = { startImport() }, onSearch = { focus.clearFocus() }),
                modifier = Modifier.weight(1f).liquidGlass(LocalHaze.current, 28.dp).semantics { contentDescription = "Search or link" },
            )
            if (isLink) Button(onClick = startImport, enabled = !vm.busy) { Text(if (isShare) "Open" else "Import") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sort.entries.forEach { s -> FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) }) }
        }
        if (!vm.welcomeSeen) WelcomeCard(onDismiss = vm::dismissWelcome)
        when {
            // Nothing until the library has loaded, so a full library never flashes "No songs yet" at launch.
            songs.isEmpty() -> if (vm.songsLoaded) EmptyHint("No songs yet. Paste a YouTube, TikTok or Instagram link above, or share one to Loopverb.")
            shown.isEmpty() -> EmptyHint("Nothing matches \"$text\".")
            else -> LazyColumn(Modifier.padding(top = 6.dp), state = listState, contentPadding = PaddingValues(bottom = LocalBottomBarHeight.current + 8.dp)) {
                items(shown, key = { it.id }) { song ->
                    SongRow(song, isCurrent = song.id.toString() == vm.currentId, onClick = { vm.play(sorted, sorted.indexOf(song)) /* whole library, so next/back work after a search */ }) {
                        SongMenu(vm, song, onEdit = { onEdit(song) })
                    }
                }
            }
        }
    }
}

/** Import / download progress, shown on every tab. Tap to clear the message. */
@Composable
private fun StatusStrip(vm: MainViewModel) {
    if (!vm.busy && vm.status.isEmpty()) return
    Box(Modifier.fillMaxWidth().liquidGlass(LocalHaze.current, 20.dp, tint = BarTint, blur = BarBlur).clickable(enabled = !vm.busy) { vm.status = "" }) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            // Full message, never cut off; very long ones scroll inside the box. Tap the box to dismiss.
            if (vm.status.isNotEmpty()) Text(vm.status, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            if (vm.importing) androidx.compose.material3.TextButton(onClick = vm::cancelImport, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
            else if (vm.videoProgress != null) androidx.compose.material3.TextButton(onClick = vm::cancelVideo, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
        }
    }
}

@Composable
private fun MiniPlayer(vm: MainViewModel, current: Song?, onOpen: () -> Unit) {
    val progress = if (vm.durationMs > 0) (vm.positionMs.toFloat() / vm.durationMs).coerceIn(0f, 1f) else 0f
    Box {
        Column(
            Modifier.fillMaxWidth().liquidGlass(LocalHaze.current, 24.dp, tint = BarTint, blur = BarBlur)
                .clickable(onClick = onOpen).semantics { contentDescription = "Open player" },
        ) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(current?.coverPath, 44.dp, corner = 10.dp)
                Column(Modifier.weight(1f)) {
                    Text(vm.nowTitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    current?.artist?.takeIf { it.isNotBlank() }?.let {
                        Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = vm::togglePlay) { Icon(if (vm.playing) LvIcons.Pause else LvIcons.Play, if (vm.playing) "Pause" else "Play") }
                IconButton(onClick = vm::skipNext) { Icon(LvIcons.Next, "Next") }
            }
            // Thin progress line along the bottom edge.
            Box(Modifier.fillMaxWidth().height(2.dp).background(GlassPalette.ink.copy(alpha = 0.12f))) {
                Box(Modifier.fillMaxWidth(progress).height(2.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
internal fun Spacer8() = Spacer(Modifier.size(8.dp))

/** ⋮ on a song: play next, add to the queue, or edit. */
@Composable
internal fun SongMenu(vm: MainViewModel, song: Song, onEdit: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = "Options for ${song.title}" }) { Icon(LvIcons.More, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { open = false; vm.playNext(song) })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { open = false; vm.addToQueue(song) })
            DropdownMenuItem(text = { Text("Share with effects") }, onClick = { open = false; vm.shareSong(song) })
            DropdownMenuItem(text = { Text("Make video") }, onClick = { open = false; vm.openVideo(song) })
            DropdownMenuItem(text = { Text("Edit") }, onClick = { open = false; onEdit() })
        }
    }
}

/** "Someone shared a song with you": what it is, what comes with it, and Add / Update. */
@Composable
private fun ShareDialog(vm: MainViewModel, s: SharedSong, existing: Song?) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = vm::dismissShare,
        title = { Text("Shared song") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium)
                if (s.artist.isNotBlank()) Text(s.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Comes with: " + s.summary(), style = MaterialTheme.typography.bodyMedium)
                Text(if (existing != null) "You already have this song (\"${existing.title}\")."
                    else "It downloads from ${linkHost(s.source)}, then gets these settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            if (existing != null) androidx.compose.material3.TextButton(onClick = { vm.acceptShare(updateExisting = true) }) { Text("Update my copy") }
            else androidx.compose.material3.TextButton(onClick = { vm.acceptShare(updateExisting = false) }, enabled = !vm.busy) { Text("Add to my songs") }
        },
        dismissButton = {
            Row {
                if (existing != null) androidx.compose.material3.TextButton(onClick = { vm.acceptShare(updateExisting = false) }, enabled = !vm.busy) { Text("Add a copy") }
                androidx.compose.material3.TextButton(onClick = vm::dismissShare) { Text("Cancel") }
            }
        },
    )
}

private fun linkHost(url: String) = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull() ?: "the link"

/** First-launch tips, until dismissed. */
@Composable
private fun WelcomeCard(onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).liquidGlass(LocalHaze.current, 22.dp, tint = BarTint, blur = BarBlur)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Welcome to Loopverb", style = MaterialTheme.typography.titleMedium)
        listOf(
            "Paste a YouTube, TikTok or Instagram link above, or tap Share → Loopverb in those apps.",
            "Tap a song, then the bar at the bottom for Effects, Cuts, Lyrics and A–B.",
            "⋮ on a song: play next, add to queue, share it with your effects.",
            "⋮ at the top: settings, crossfade, backup.",
        ).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        androidx.compose.material3.TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Got it") }
    }
}
