package com.loopverb.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import java.io.File

@Composable
internal fun SongRow(
    song: Song, isCurrent: Boolean, onClick: () -> Unit,
    below: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    // Card per song; the playing one is tinted with the accent.
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .frostCard(18.dp, highlighted = isCurrent, accent = colors.primaryContainer)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Cover(song.coverPath, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) colors.primary else colors.onSurface)
            if (song.artist.isNotBlank()) {
                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            below?.invoke()
        }
        actions()
    }
}

@Composable
internal fun Cover(path: String?, size: Dp, corner: Dp = 12.dp) {
    val shape = RoundedCornerShape(corner)
    if (path == null) {
        Box(Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(LvIcons.Note, null, Modifier.size(size * 0.45f), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    } else {
        AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape))
    }
}

@Composable
internal fun EmptyHint(text: String) {
    // Centred with side margins, so long messages wrap neatly instead of hugging the left edge.
    Box(Modifier.fillMaxSize().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun EditSongDialog(song: Song, vm: MainViewModel, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var confirmDelete by remember { mutableStateOf(false) }
    val pickPhoto = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { vm.setCover(song, it) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit song") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(song.coverPath, 72.dp)
                    OutlinedButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                        Text("Change cover")
                    }
                }
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedButton(onClick = { vm.download(listOf(song), listOf(null)); onDismiss() }, enabled = !vm.busy) {
                    Text("Download MP3 (original)")
                }
                TextButton(onClick = {
                    if (confirmDelete) { vm.delete(song); onDismiss() } else confirmDelete = true
                }) {
                    Text(if (confirmDelete) "Tap again to delete" else "Delete song", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.save(song.copy(title = title.trim().ifBlank { song.title }, artist = artist.trim()))
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------- Now playing: seek bar, cuts, effects, loop ----------------

@Composable
internal fun SeekBar(vm: MainViewModel, cuts: List<LongRange>) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = vm.durationMs.coerceAtLeast(1L).toFloat()
    val cutColor = MaterialTheme.colorScheme.error
    val abColor = MaterialTheme.colorScheme.tertiary
    val ab = vm.abA?.let { a -> a..(vm.abB ?: a) }
    Column {
        Slider(
            value = dragging ?: vm.positionMs.toFloat().coerceIn(0f, duration),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { vm.seekTo(it.toLong()) }; dragging = null },
            valueRange = 0f..duration,
            modifier = Modifier.semantics { contentDescription = "Song position" },
        )
        if (cuts.isNotEmpty() || ab != null) {
            // Under the bar: red = parts that get skipped, pink = the A–B loop.
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                fun mark(r: LongRange, color: androidx.compose.ui.graphics.Color) {
                    val start = (r.first / duration).coerceIn(0f, 1f) * size.width
                    val end = (r.last / duration).coerceIn(0f, 1f) * size.width
                    drawRect(color, topLeft = Offset(start, 0f), size = Size((end - start).coerceAtLeast(3f), size.height))
                }
                cuts.forEach { mark(it, cutColor) }
                ab?.let { mark(it, abColor) }
            }
        }
        Row {
            Text(formatTime(dragging?.toLong() ?: vm.positionMs), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            Text(formatTime(vm.durationMs), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun CutsDialog(song: Song, vm: MainViewModel, onDismiss: () -> Unit) {
    var cuts by remember(song.id) { mutableStateOf(parseCuts(song.cuts)) }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cut parts out") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Cut parts are skipped: it fades out, jumps over the cut and fades back in. " +
                        "A cut that runs to the end fades into the next song, or to quiet if there isn't one.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (cuts.isEmpty()) Text("No cuts yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                cuts.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${formatTime(c.first)} – ${formatTime(c.last)}", Modifier.weight(1f))
                        TextButton(onClick = { cuts = cuts.filter { it != c } }) { Text("Remove") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(from, { from = it }, label = { Text("From (e.g. 0:23)") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { from = formatTime(vm.positionMs) }) { Text("Now") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(to, { to = it }, label = { Text("To") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { to = formatTime(vm.positionMs) }) { Text("Now") }
                    TextButton(onClick = { to = formatTime(vm.durationMs) }) { Text("End") }
                }
                OutlinedButton(onClick = {
                    val a = parseTime(from); val b = parseTime(to)
                    if (a == null || b == null || b <= a) {
                        error = "Use times like 23 or 1:05, and To must be after From."
                    } else {
                        cuts = (cuts + listOf(a..b)).sortedBy { it.first } // listOf: a range alone would be added as numbers
                        from = ""; to = ""; error = null
                    }
                }) { Text("Add cut") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveEffects(song.copy(cuts = formatCuts(cuts))); onDismiss() }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------- Effects ----------------

private data class Preset(val name: String, val apply: (Song) -> Song)

internal fun Song.neutral() = copy(speed = 1f, pitchSemis = 0f, boostDb = 0f, bassDb = 0f, reverbWet = 0f, roomSize = 0.5f, muffle = 0f, pan8d = 0f)

private val PRESETS = listOf(
    Preset("Normal") { it.neutral() },
    Preset("Slowed + reverb") { it.neutral().copy(speed = 0.8f, bassDb = 4f, reverbWet = 0.35f, roomSize = 0.85f) },
    Preset("Nightcore") { it.neutral().copy(speed = 1.25f, reverbWet = 0.1f) },
    Preset("Bass max") { it.neutral().copy(boostDb = 6f, bassDb = 24f) },
    Preset("8D") { it.neutral().copy(pan8d = 1f, reverbWet = 0.25f, roomSize = 0.7f) },
    Preset("Other room") { it.neutral().copy(muffle = 0.75f, reverbWet = 0.15f) },
    Preset("Super loud") { it.copy(boostDb = 24f) },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EffectsSheet(song: Song, vm: MainViewModel, onDismiss: () -> Unit) {
    var fx by remember(song.id) { mutableStateOf(song) }
    fun change(new: Song) { fx = new; vm.previewEffects(new) }
    val save = { vm.saveEffects(fx) }
    val myPresets by remember(song.id) { vm.presetsFor(song.id) }.collectAsState(initial = emptyList())
    var editMode by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EffectPreset?>(null) }
    var curvesOpen by remember { mutableStateOf(false) }
    val activeCurves = remember(song.curves) { parseCurves(song.curves).keys }
    val playlistPreset = myPresets.find { it.id == vm.currentPresetId }?.takeIf { vm.currentId == song.id.toString() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Effects: ${song.title}", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (playlistPreset != null) {
                Text("This playlist plays it with \"${playlistPreset.name}\". The sliders below are the song's own effects.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text("Built-in", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PRESETS.forEach { p -> AssistChip(onClick = { change(p.apply(fx)); vm.saveEffects(p.apply(fx)) }, label = { Text(p.name) }) }
            }
            // Saved presets, grouped by category. Tap = apply; in edit mode tap = rename / move / delete.
            myPresets.groupBy { it.category.ifBlank { "No category" } }.forEach { (category, list) ->
                Text(category, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach { p ->
                        FilterChip(
                            selected = fx.matches(p),
                            onClick = { if (editMode) editing = p else { change(p.applyTo(fx)); vm.saveEffects(p.applyTo(fx)) } },
                            label = { Text(if (p.songId != null) "${p.name} ·this song" else p.name) },
                        )
                    }
                }
            }
            Row(Modifier.padding(vertical = 4.dp)) {
                OutlinedButton(onClick = { saving = true }) { Text("Save as preset") }
                if (myPresets.isNotEmpty()) {
                    TextButton(onClick = { editMode = !editMode }) { Text(if (editMode) "Done editing" else "Edit presets") }
                }
            }
            OutlinedButton(onClick = { curvesOpen = true }) { Text(if (activeCurves.isEmpty()) "Effect curves (change over the song)" else "Effect curves · ${activeCurves.size} on") }
            if (activeCurves.isNotEmpty()) {
                Text("Following a curve, so their sliders are ignored: " + activeCurves.joinToString { it.label },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            OutlinedButton(onClick = { vm.download(listOf(fx), listOf(fx)) }, enabled = !vm.busy) { Text("Download MP3 with these effects") }
            if (editMode && myPresets.isNotEmpty()) Text("Tap a preset to rename, recategorise or delete it.", style = MaterialTheme.typography.bodySmall)
            EffectSlider("Speed", "%.2f×".format(fx.speed), fx.speed, 0.5f..1.5f, { change(fx.copy(speed = it)) }, save)
            EffectSlider("Pitch", "%+.0f semitones".format(fx.pitchSemis), fx.pitchSemis, -12f..12f,
                { change(fx.copy(pitchSemis = Math.round(it).toFloat())) }, save)
            EffectSlider("Volume boost", "+%.0f dB".format(fx.boostDb), fx.boostDb, 0f..24f, { change(fx.copy(boostDb = it)) }, save)
            EffectSlider("Bass boost", "+%.0f dB".format(fx.bassDb), fx.bassDb, 0f..24f, { change(fx.copy(bassDb = it)) }, save)
            EffectSlider("Reverb", "%.0f%%".format(fx.reverbWet * 100), fx.reverbWet, 0f..1f, { change(fx.copy(reverbWet = it)) }, save)
            EffectSlider("Room size", "%.0f%%".format(fx.roomSize * 100), fx.roomSize, 0f..1f, { change(fx.copy(roomSize = it)) }, save)
            EffectSlider("Muffle (other room)", "%.0f%%".format(fx.muffle * 100), fx.muffle, 0f..1f, { change(fx.copy(muffle = it)) }, save)
            EffectSlider("8D (circling sound)", "%.0f%%".format(fx.pan8d * 100), fx.pan8d, 0f..1f, { change(fx.copy(pan8d = it)) }, save)
            EffectSlider("Fade on restart / cuts", "%.1f s".format(fx.fadeMs / 1000f), fx.fadeMs.toFloat(), 0f..3_000f,
                { change(fx.copy(fadeMs = it.toInt())) }, save)
            if (fx.boostDb > 12f || fx.bassDb > 12f) {
                Text("Very loud: protect your ears and speakers.", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (fx.pan8d > 0f) Text("8D works best with headphones.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.padding(8.dp))
        }
    }

    if (curvesOpen) CurveEditorDialog(song, vm, onDismiss = { curvesOpen = false })
    val categories = myPresets.map { it.category }.filter { it.isNotBlank() }.distinct()
    if (saving) PresetDialog("Save as preset", null, categories, onDismiss = { saving = false }) { name, category, onlyThis ->
        vm.savePreset(fx, name, category, onlyThis)
    }
    editing?.let { p ->
        PresetDialog("Edit preset", p, categories, onDismiss = { editing = null }, onDelete = { vm.deletePreset(p) }) { name, category, onlyThis ->
            vm.updatePreset(p.copy(name = name, category = category, songId = if (onlyThis) (p.songId ?: song.id) else null))
        }
    }
}

/** Name + category + "only this song". [existing] set = editing (adds Delete). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetDialog(
    title: String, existing: EffectPreset?, categories: List<String>,
    onDismiss: () -> Unit, onDelete: (() -> Unit)? = null,
    /** False where there's no song to tie it to (Presets tab, global preset). */
    allowOnlyThisSong: Boolean = true,
    onDone: (name: String, category: String, onlyThisSong: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category.orEmpty()) }
    var onlyThis by remember { mutableStateOf(existing?.songId != null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val suggestions = (categories + listOf("Chill", "Hype", "Night", "Gym")).distinct().take(8)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(category, { category = it }, label = { Text("Category") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestions.forEach { c -> SuggestionChip(onClick = { category = c }, label = { Text(c) }) }
                }
                if (allowOnlyThisSong) Row(Modifier.clickable { onlyThis = !onlyThis }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = onlyThis, onCheckedChange = null)
                    Text("Only for this song")
                }
                if (onDelete != null) {
                    TextButton(onClick = { if (confirmDelete) { onDelete(); onDismiss() } else confirmDelete = true }) {
                        Text(if (confirmDelete) "Tap again to delete" else "Delete preset", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim(), category.trim(), onlyThis); onDismiss() }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Which effects a playlist plays [song] with: its own, or one of the presets offered for it. */
@Composable
internal fun PresetPickerDialog(song: Song, chosen: Long?, vm: MainViewModel, onDismiss: () -> Unit, onPick: (EffectPreset?) -> Unit) {
    val presets by remember(song.id) { vm.presetsFor(song.id) }.collectAsState(initial = emptyList())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Effects in this playlist") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { PickRow("Song's own effects", chosen == null) { onPick(null); onDismiss() } }
                presets.groupBy { it.category.ifBlank { "No category" } }.forEach { (category, list) ->
                    item { Text(category, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 10.dp)) }
                    items(list, key = { it.id }) { p -> PickRow(p.name, chosen == p.id) { onPick(p); onDismiss() } }
                }
                if (presets.isEmpty()) item { Text("No presets yet. Save one from the Effects panel.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun PickRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun EffectSlider(
    label: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit, onDone: () -> Unit,
) {
    Column {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = current, onValueChange = onChange, valueRange = range, onValueChangeFinished = onDone,
            modifier = Modifier.semantics { contentDescription = label })
    }
}

// ---------------- Playlists ----------------

@Composable
internal fun PlaylistList(playlists: List<Playlist>, vm: MainViewModel, onOpen: (Playlist) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    Column {
        OutlinedButton(onClick = { creating = true }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("New playlist")
        }
        if (playlists.isEmpty()) {
            if (vm.playlistsLoaded) EmptyHint("No playlists yet.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = LocalBottomBarHeight.current + 8.dp)) {
                items(playlists, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(p) }.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Text(p.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge) }
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text("›", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
    if (creating) NameDialog("New playlist", "", onDismiss = { creating = false }) { vm.createPlaylist(it) }
}

@Composable
internal fun PlaylistDetail(playlist: Playlist, library: List<Song>, vm: MainViewModel, onBack: () -> Unit) {
    val entries by remember(playlist.id) { vm.playlistEntries(playlist.id) }.collectAsState(initial = emptyList())
    val songs = entries.map { it.song }
    val presetIds = entries.map { it.presetId }
    // Names for the "Effects: …" line; global presets plus any song's own.
    val allPresets by remember { vm.allPresets() }.collectAsState(initial = emptyList())
    var picking by remember { mutableStateOf<PlaylistEntry?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val small = PaddingValues(horizontal = 8.dp)

    Column {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) { Text("‹ Playlists") }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(playlist.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            FilledTonalButton(onClick = { vm.play(songs, 0, presetIds) }, enabled = songs.isNotEmpty()) { Text("Play") }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            TextButton(onClick = { adding = true }) { Text("Add songs") }
            TextButton(onClick = { renaming = true }) { Text("Rename") }
            TextButton(onClick = { if (confirmDelete) { vm.deletePlaylist(playlist); onBack() } else confirmDelete = true }) {
                Text(if (confirmDelete) "Tap again to delete" else "Delete", color = MaterialTheme.colorScheme.error)
            }
        }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Downloads: ${if (playlist.downloadWithEffects) "with effects" else "original"}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            Switch(checked = playlist.downloadWithEffects, onCheckedChange = { vm.setDownloadWithEffects(playlist, it) },
                modifier = Modifier.semantics { contentDescription = "Download with effects" })
            TextButton(onClick = { vm.downloadPlaylist(playlist, entries) }, enabled = songs.isNotEmpty() && !vm.busy) { Text("Download all") }
        }
        if (songs.isEmpty()) {
            EmptyHint("Empty. Tap Add songs.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = LocalBottomBarHeight.current + 8.dp)) {
                itemsIndexed(songs, key = { _, s -> s.id }) { i, song ->
                    val presetName = allPresets.find { it.id == entries[i].presetId }?.name
                    SongRow(
                        song, isCurrent = song.id.toString() == vm.currentId, onClick = { vm.play(songs, i, presetIds) },
                        below = {
                            Text(
                                "Effects: ${presetName ?: "song's own"} ▾",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { picking = entries[i] }.padding(vertical = 4.dp),
                            )
                        },
                    ) {
                        TextButton(onClick = { vm.movePlaylistSong(playlist, songs, i, i - 1) }, enabled = i > 0, contentPadding = small,
                            modifier = Modifier.semantics { contentDescription = "Move up" }) { Text("↑") }
                        TextButton(onClick = { vm.movePlaylistSong(playlist, songs, i, i + 1) }, enabled = i < songs.lastIndex,
                            contentPadding = small, modifier = Modifier.semantics { contentDescription = "Move down" }) { Text("↓") }
                        TextButton(onClick = { vm.removeFromPlaylist(playlist, song) }, contentPadding = small,
                            modifier = Modifier.semantics { contentDescription = "Remove from playlist" }) { Text("✕") }
                    }
                }
            }
        }
    }

    picking?.let { e ->
        PresetPickerDialog(e.song, e.presetId, vm, onDismiss = { picking = null }) { vm.setPlaylistPreset(playlist, e.song, it) }
    }
    if (renaming) NameDialog("Rename playlist", playlist.name, onDismiss = { renaming = false }) { vm.renamePlaylist(playlist, it) }
    if (adding) AddSongsDialog(library, alreadyIn = songs.map { it.id }.toSet(), onDismiss = { adding = false }) {
        vm.addToPlaylist(playlist, it)
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim()); onDismiss() }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun AddSongsDialog(library: List<Song>, alreadyIn: Set<Long>, onDismiss: () -> Unit, onAdd: (List<Long>) -> Unit) {
    var picked by remember { mutableStateOf(emptySet<Long>()) }
    val choices = library.filter { it.id !in alreadyIn }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add songs") },
        text = {
            if (choices.isEmpty()) {
                Text("Every song is already in this playlist.")
            } else {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(choices, key = { it.id }) { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { picked = if (s.id in picked) picked - s.id else picked + s.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = s.id in picked, onCheckedChange = null)
                            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            // Keep library order for the new songs.
            TextButton(onClick = { onAdd(choices.map { it.id }.filter { it in picked }); onDismiss() }, enabled = picked.isNotEmpty()) {
                Text("Add ${picked.size.takeIf { it > 0 } ?: ""}".trim())
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
