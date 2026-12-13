package com.loopverb.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Every saved preset, grouped by category. Tap = rename / recategorise / delete. New ones come from a song's Effects. */
@Composable
fun PresetsTab(vm: MainViewModel, songs: List<Song>) {
    val loaded by remember { vm.allPresets() }.collectAsState(initial = null)
    val presets = loaded.orEmpty()
    var editing by remember { mutableStateOf<EffectPreset?>(null) }
    Column {
        ScreenTitle("Presets")
        if (presets.isEmpty()) {
            if (loaded != null) EmptyHint("No presets yet.\nOpen a song's Effects and tap Save as preset.")
            return@Column
        }
        LazyColumn(contentPadding = PaddingValues(bottom = LocalBottomBarHeight.current + 8.dp)) {
            presets.groupBy { it.category.ifBlank { "No category" } }.forEach { (category, list) ->
                item(key = "cat-$category") {
                    Text(category, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                items(list, key = { it.id }) { p ->
                    val forSong = p.songId?.let { id -> songs.find { it.id == id }?.title }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).frostCard(18.dp, highlighted = false, accent = MaterialTheme.colorScheme.primaryContainer)
                            .clickable { editing = p }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(LvIcons.Tune, null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.summary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (forSong != null) "Only for: $forSong" else "All songs", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    val categories = presets.map { it.category }.filter { it.isNotBlank() }.distinct()
    editing?.let { p ->
        PresetDialog("Edit preset", p, categories, onDismiss = { editing = null }, onDelete = { vm.deletePreset(p) },
            allowOnlyThisSong = p.songId != null) { name, category, onlyThis ->
            vm.updatePreset(p.copy(name = name, category = category, songId = if (onlyThis) p.songId else null))
        }
    }
}
