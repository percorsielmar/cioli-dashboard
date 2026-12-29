package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.percorsisolari.cioli1917.BuildConfig
import it.percorsisolari.cioli1917.data.local.ServerProfile

private val SYNC_HOURS = listOf(1, 3, 6, 12, 24)

@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle(initialValue = null)
    var pendingServer by rememberSaveable { mutableStateOf<ServerProfile?>(null) }
    var cacheCleared by rememberSaveable { mutableStateOf(false) }
    val current = settings ?: return

    ScreenColumn {
        Text("Impostazioni", style = MaterialTheme.typography.titleLarge)
        Text("Server", style = MaterialTheme.typography.titleMedium)
        if (ServerProfile.available.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerProfile.available.forEach { profile ->
                    FilterChip(
                        selected = profile == current.profile,
                        onClick = { if (profile != current.profile) pendingServer = profile },
                        label = { Text(profile.label) }
                    )
                }
            }
        }
        Text(current.profile.url, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Sincronizzazione in background", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SYNC_HOURS.forEach { hours ->
                FilterChip(
                    selected = hours == current.syncHours,
                    onClick = { viewModel.setSyncHours(hours) },
                    label = { Text("$hours h") }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Notifiche per nuove anomalie", Modifier.weight(1f))
            Switch(current.notifications, onCheckedChange = viewModel::setNotifications)
        }
        HorizontalDivider()
        OutlinedButton(
            onClick = { viewModel.clearCache { cacheCleared = true } },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Svuota cache") }
        if (cacheCleared) Text("Cache svuotata.")
        Button(onClick = { viewModel.logout() }, modifier = Modifier.fillMaxWidth().testTag("logout")) { Text("Esci") }
        Text("Versione ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
    }

    pendingServer?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingServer = null },
            title = { Text("Passare a ${profile.label}?") },
            text = { Text("Dovrai accedere di nuovo e i dati salvati verranno cancellati.") },
            confirmButton = {
                TextButton(onClick = { pendingServer = null; viewModel.switchServer(profile) }) { Text("Cambia server") }
            },
            dismissButton = { TextButton(onClick = { pendingServer = null }) { Text("Annulla") } }
        )
    }
}
