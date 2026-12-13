package com.loopverb.app

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Every app setting in one place (opened from ⋮ on the Library tab). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val activity = LocalContext.current as? Activity
    var confirmRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> confirmRestore = uri }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding()) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))

            Section("Sound")
            SwitchRow("Even out volume", "Quiet and loud songs play at about the same level", vm.normalize) { vm.toggleNormalize() }
            Text("Crossfade between songs", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
            Text("Overlap the end of a song with the start of the next. Off = fade out, then in.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 3, 6, 9, 12).forEach { s ->
                    FilterChip(selected = vm.crossfadeSec == s, onClick = { vm.setCrossfade(s) }, label = { Text(if (s == 0) "Off" else "$s s") })
                }
            }

            Section("Headphones")
            SwitchRow("Pause when unplugged", "Headphones or Bluetooth audio disconnect", vm.pauseOnUnplug) { vm.changePauseOnUnplug(it) }
            SwitchRow("Resume when they reconnect", "Within 30 minutes of an unplug pause", vm.resumeOnReconnect) { vm.changeResumeOnReconnect(it) }

            Section("Look")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("dark" to "Dark", "light" to "Light", "system" to "Same as phone").forEach { (key, label) ->
                    FilterChip(selected = vm.theme == key, onClick = {
                        if (vm.theme != key) { vm.setThemeChoice(key); activity?.recreate() }
                    }, label = { Text(label) })
                }
            }

            Section("Library")
            val used by androidx.compose.runtime.produceState("…") { value = vm.storageUsed() }
            Text("Using $used", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::backup, enabled = !vm.busy) { Text("Back up") }
                OutlinedButton(onClick = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !vm.busy) { Text("Restore") }
            }
            Text("Backups go to Downloads/Loopverb: songs, covers, effects, cuts, lyrics, playlists and presets.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            // YouTube/TikTok changes break yt-dlp; this fetches the newest one.
            OutlinedButton(onClick = vm::updateDownloader, enabled = !vm.busy, modifier = Modifier.padding(top = 10.dp)) { Text("Update downloader") }

            Section("Help")
            if (GITHUB_REPO.isNotBlank()) TextButton(onClick = { vm.checkForUpdates() }, enabled = !vm.busy) { Text("Check for updates") }
            TextButton(onClick = { vm.exportCrashLog() }) { Text("Export crash log") }
            TextButton(onClick = { vm.showWelcomeAgain(); onDismiss() }) { Text("Show the welcome tips again") }
            Text("Loopverb ${appVersion(LocalContext.current)}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }

    confirmRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { confirmRestore = null },
            title = { Text("Restore this backup?") },
            text = { Text("It replaces everything in Loopverb now (songs, playlists, presets, settings) with the backup. The app restarts after.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = null
                    vm.restore(uri) {
                        activity?.let { a ->
                            a.startActivity(a.packageManager.getLaunchIntentForPackage(a.packageName)!!
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        }
                        Runtime.getRuntime().exit(0)
                    }
                }) { Text("Replace and restart", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = null }) { Text("Cancel") } },
        )
    }
}

private fun appVersion(c: android.content.Context) = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty()

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 10.dp))
    Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
