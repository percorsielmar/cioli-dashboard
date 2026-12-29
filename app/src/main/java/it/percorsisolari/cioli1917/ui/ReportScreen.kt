package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.percorsisolari.cioli1917.domain.ReconciliationMath
import it.percorsisolari.cioli1917.domain.ReconciliationMonth
import it.percorsisolari.cioli1917.domain.ReconciliationTotals
import it.percorsisolari.cioli1917.export.ReportExporter
import it.percorsisolari.cioli1917.export.ReportFormat
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val YEARS_BACK = 5

@Composable
fun ReportScreen(viewModel: ReportViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var table by rememberSaveable { mutableStateOf(false) }
    var exportError by rememberSaveable { mutableStateOf<String?>(null) }

    ScreenColumn {
        PlantHeader(state.plants, state.plant, viewModel::selectPlant, viewModel::refresh)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val current = LocalDate.now().year
            Picker(
                "Anno ${state.query}",
                (current downTo current - YEARS_BACK).map { it to it.toString() },
                onSelect = viewModel::setYear
            )
            FilterChip(!table, onClick = { table = false }, label = { Text("Schede") })
            FilterChip(table, onClick = { table = true }, label = { Text("Tabella") })
        }
        LoadingOrError(state.loading, state.error, viewModel::refresh)
        val data = state.data ?: return@ScreenColumn
        val plant = state.plant ?: return@ScreenColumn
        SyncBadge(data)
        val months = data.value.months
        if (months.isEmpty()) {
            Text("Nessun dato per questo anno.")
            return@ScreenColumn
        }
        TotalsCard(ReconciliationMath.totals(months))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportFormat.entries.forEach { format ->
                OutlinedButton(onClick = {
                    scope.launch {
                        exportError = try {
                            val file = withContext(Dispatchers.IO) {
                                ReportExporter.write(context, plant, data.value, data.syncedAt, format)
                            }
                            ReportExporter.share(context, file, format)
                            null
                        } catch (_: IOException) {
                            "Impossibile creare il file. Libera spazio e riprova."
                        }
                    }
                }) { Text("Condividi ${format.name}") }
            }
        }
        exportError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (table) MonthTable(months) else months.reversed().forEach { MonthCard(it) }
    }
}

@Composable
private fun TotalsCard(totals: ReconciliationTotals) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Totale anno", style = MaterialTheme.typography.titleMedium)
            Line("Misurata", Format.kwh(totals.measuredKwh))
            Line("Attesa", Format.kwh(totals.expectedKwh))
            Line("Scostamento", Format.percent(totals.variancePercent, signed = true))
            HorizontalDivider()
            Line("Dovuto", Format.euro(totals.dueCents))
            Line("Pagato", Format.euro(totals.paidCents))
            Line("In attesa", Format.euro(totals.pendingCents))
            Line("Differenza sui pagati", Format.euro(totals.settledDifferenceCents, signed = true), strong = true)
        }
    }
}

@Composable
private fun MonthCard(month: ReconciliationMonth) {
    Card(Modifier.fillMaxWidth().testTag("month-${month.period}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Format.period(month.period),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                StatusLabel(month.status)
            }
            Line("Misurata", Format.kwh(month.measuredKwh))
            Line("Attesa", Format.kwh(month.expectedKwh))
            Line("Scostamento", Format.percent(month.variance(), signed = true))
            if (month.gseKwh != null) {
                HorizontalDivider()
                Line("Energia GSE", Format.kwh(month.gseKwh))
                Line("Dovuto", Format.euro(month.dueCents))
                Line("Pagato", Format.euro(month.paidCents))
                ReconciliationMath.paymentDifferenceCents(month)?.takeIf { it != 0L }?.let {
                    Line("Differenza", Format.euro(it, signed = true), strong = true)
                }
                month.paidOn?.let { Line("Data pagamento", Format.date(it)) }
            }
        }
    }
}

private fun ReconciliationMonth.variance() = ReconciliationMath.variancePercent(comparedKwh, expectedKwh)

@Composable
fun Line(label: String, value: String, strong: Boolean = false) {
    Row {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = if (strong) FontWeight.Bold else null)
    }
}

@Composable
private fun MonthTable(months: List<ReconciliationMonth>) {
    val widths = listOf(88.dp, 100.dp, 100.dp, 80.dp, 100.dp, 100.dp, 100.dp, 170.dp)

    @Composable
    fun TableRow(cells: List<String>, header: Boolean = false) {
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cells.forEachIndexed { index, cell ->
                Text(
                    cell,
                    style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
                    textAlign = if (index in 1..6) TextAlign.End else TextAlign.Start,
                    modifier = Modifier.width(widths[index])
                )
            }
        }
    }

    Column(Modifier.horizontalScroll(rememberScrollState()).testTag("table")) {
        TableRow(
            listOf("Periodo", "Misurata", "Attesa", "Scost.", "GSE", "Dovuto", "Pagato", "Stato"),
            header = true
        )
        months.forEach { month ->
            HorizontalDivider(Modifier.width(894.dp))
            TableRow(
                listOf(
                    Format.period(month.period),
                    Format.kwh(month.measuredKwh),
                    Format.kwh(month.expectedKwh),
                    Format.percent(month.variance(), signed = true),
                    Format.kwh(month.gseKwh),
                    Format.euro(month.dueCents),
                    Format.euro(month.paidCents),
                    Format.status(month.status)
                )
            )
        }
    }
}
