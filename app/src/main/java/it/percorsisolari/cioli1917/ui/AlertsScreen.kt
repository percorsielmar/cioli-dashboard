package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import it.percorsisolari.cioli1917.domain.Anomaly
import it.percorsisolari.cioli1917.domain.AnomalyFilter
import it.percorsisolari.cioli1917.domain.Severity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(viewModel: AlertsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        PlantHeader(state.plants, state.plant, viewModel::selectPlant, viewModel::refresh)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnomalyFilter.entries.forEach { filter ->
                FilterChip(
                    selected = state.query == filter,
                    onClick = { viewModel.setFilter(filter) },
                    label = {
                        Text(
                            when (filter) {
                                AnomalyFilter.OPEN -> "Aperte"
                                AnomalyFilter.RESOLVED -> "Risolte"
                                AnomalyFilter.ALL -> "Tutte"
                            }
                        )
                    }
                )
            }
        }
        LoadingOrError(state.loading, state.error, viewModel::refresh)
        state.data?.let { data ->
            SyncBadge(data)
            if (data.value.isEmpty()) Text("Nessuna anomalia in questo elenco.")
            data.value.forEach { anomaly ->
                Card(onClick = { selectedId = anomaly.id }, Modifier.fillMaxWidth().testTag("anomaly")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(anomaly.title, style = MaterialTheme.typography.titleMedium)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SeverityLabel(anomaly.severity)
                            Text(anomaly.dates(), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    val selected = state.data?.value?.firstOrNull { it.id == selectedId } ?: return
    ModalBottomSheet(onDismissRequest = { selectedId = null }, sheetState = rememberModalBottomSheetState(true)) {
        Column(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding().testTag("anomaly-detail"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(selected.title, style = MaterialTheme.typography.titleLarge)
            SeverityLabel(selected.severity)
            Text(selected.description)
            Line("Periodo", selected.dates())
            Line("Stato", if (selected.open) "Aperta" else "Risolta")
            selected.sectionId?.let { id ->
                Line("Sezione", state.plant?.sections?.firstOrNull { it.id == id }?.name ?: id)
            }
            if (selected.measuredKwh != null) {
                Line("Misurata", Format.kwh(selected.measuredKwh))
                Line("Attesa", Format.kwh(selected.expectedKwh))
                Line("Energia persa stimata", Format.kwh(selected.lostKwh), strong = true)
            }
        }
    }
}

private fun Anomaly.dates() =
    if (start == end) Format.date(start) else "${Format.date(start)} – ${Format.date(end)}"

@Composable
private fun SeverityLabel(severity: Severity) {
    val colors = MaterialTheme.colorScheme
    val (text, container, content) = when (severity) {
        Severity.CRITICAL -> Triple("Critica", colors.error, colors.onError)
        Severity.HIGH -> Triple("Alta", colors.errorContainer, colors.onErrorContainer)
        Severity.MEDIUM -> Triple("Media", colors.tertiaryContainer, colors.onTertiaryContainer)
        Severity.LOW -> Triple("Bassa", colors.surface, colors.onSurfaceVariant)
        Severity.UNKNOWN -> Triple("Non nota", colors.surface, colors.onSurfaceVariant)
    }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
