package com.loopverb.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow

/** "Up next": the play queue. Tap to jump, ✕ to remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(vm: MainViewModel, songs: List<Song>, onDismiss: () -> Unit) {
    val byId = songs.associateBy { it.id }
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { state.scrollToItem(vm.queueIndex.coerceAtLeast(0)) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxHeight(0.85f).navigationBarsPadding()) {
            Text("Up next", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            LazyColumn(state = state) {
                itemsIndexed(vm.queue) { i, (id, _) ->
                    val song = byId[id] ?: return@itemsIndexed
                    SongRow(song, isCurrent = i == vm.queueIndex, onClick = { vm.jumpTo(i) }) {
                        if (i != vm.queueIndex) IconButton(onClick = { vm.removeFromQueue(i) },
                            modifier = Modifier.semantics { contentDescription = "Remove ${song.title} from queue" }) { Icon(LvIcons.Close, null) }
                    }
                }
            }
        }
    }
}

/** Sleep timer: stop after N minutes (fading out over the last 8 s) or at the end of this song. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                Text("Music fades out and stops.", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                    listOf(5, 10, 15, 30, 45, 60, 90).forEach { m ->
                        FilterChip(selected = false, onClick = { vm.setSleep(m); onDismiss() }, label = { Text("$m min") })
                    }
                    FilterChip(selected = vm.sleepEndOfSong, onClick = { vm.setSleep(-1); onDismiss() }, label = { Text("End of this song") })
                }
            }
        },
        confirmButton = {
            if (vm.sleepEndsAt != null || vm.sleepEndOfSong) TextButton(onClick = { vm.setSleep(0); onDismiss() }) { Text("Turn off") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
