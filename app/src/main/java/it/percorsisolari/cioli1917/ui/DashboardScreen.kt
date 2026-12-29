package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.percorsisolari.cioli1917.domain.IrradianceSource
import it.percorsisolari.cioli1917.domain.Period
import it.percorsisolari.cioli1917.domain.PeriodKind
import it.percorsisolari.cioli1917.domain.Plant
import it.percorsisolari.cioli1917.domain.ReconciliationMath
import it.percorsisolari.cioli1917.domain.Summary
import java.time.LocalDate

@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content
)

@Composable
fun PlantHeader(plants: List<Plant>, plant: Plant?, onSelect: (Plant) -> Unit, onRefresh: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            plant?.name ?: "Impianto",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).testTag("plant-name")
        )
        if (plants.size > 1) Picker("Cambia", plants.map { it to it.name }, onSelect = onSelect)
        IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = "Aggiorna") }
    }
}

@Composable
fun DashboardScreen(viewModel: DashboardViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val period = state.query.period
    ScreenColumn {
        PlantHeader(state.plants, state.plant, viewModel::selectPlant, viewModel::refresh)
        val sections = state.plant?.sections.orEmpty()
        if (sections.size > 1) {
            val options = listOf<Pair<String?, String>>(null to "Tutte le sezioni") + sections.map { it.id to it.name }
            Picker(options.first { it.first == state.query.sectionId }.second, options, onSelect = viewModel::setSection)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PeriodKind.entries.forEach { kind ->
                FilterChip(
                    selected = period.kind == kind,
                    onClick = { viewModel.setPeriod(Period(kind)) },
                    label = { Text(kind.label) }
                )
            }
        }
        PeriodStepper(period, viewModel::setPeriod)
        LoadingOrError(state.loading, state.error, viewModel::refresh)
        state.data?.let { data ->
            SyncBadge(data)
            Kpis(data.value, sectionSelected = state.query.sectionId != null)
            Card(Modifier.fillMaxWidth()) {
                ProductionChart(data.value.series, Modifier.padding(16.dp))
            }
            Text(baselineNote(data.value), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val PeriodKind.label
    get() = when (this) {
        PeriodKind.MONTH -> "Mese"
        PeriodKind.YEAR -> "Anno"
        PeriodKind.ALL -> "Tutto"
    }

@Composable
private fun PeriodStepper(period: Period, onChange: (Period) -> Unit) {
    if (period.kind == PeriodKind.ALL) return
    val start = period.range(LocalDate.now()).first.toString()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = { onChange(period.copy(offset = period.offset + 1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Periodo precedente")
        }
        Text(
            Format.period(start.take(if (period.kind == PeriodKind.MONTH) 7 else 4)),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).testTag("period")
        )
        IconButton(
            onClick = { onChange(period.copy(offset = period.offset - 1)) },
            enabled = period.offset > 0
        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Periodo successivo") }
    }
}

@Composable
private fun Kpis(summary: Summary, sectionSelected: Boolean) {
    val variance = ReconciliationMath.variancePercent(summary.comparedKwh, summary.expectedKwh)
    KpiRow {
        Kpi("Prodotta", Format.kwh(summary.productionKwh), summary.todayKwh?.let { "Oggi ${Format.kwh(it)}" })
        Kpi("Attesa", Format.kwh(summary.expectedKwh), "Da irraggiamento")
    }
    KpiRow {
        Kpi("Performance Ratio", Format.percent(summary.performanceRatio?.times(100)), "Stimato")
        Kpi("Scostamento", Format.percent(variance, signed = true), "Solo giorni completi", alert = (variance ?: 0.0) < -20)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Incentivo stimato", style = MaterialTheme.typography.labelLarge)
            if (sectionSelected) {
                Text("Disponibile solo per l'intero impianto.")
            } else {
                Text(Format.euro(summary.estimatedIncentiveCents), style = MaterialTheme.typography.headlineSmall)
                StatusLabel(summary.incentiveStatus)
            }
        }
    }
}

@Composable
private fun KpiRow(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.height(IntrinsicSize.Min),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    content = content
)

@Composable
private fun RowScope.Kpi(label: String, value: String, note: String?, alert: Boolean = false) {
    Card(Modifier.weight(1f).fillMaxHeight()) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun baselineNote(summary: Summary): String {
    val source = when (summary.irradianceSource) {
        IrradianceSource.SATELLITE -> "Attesa calcolata da irraggiamento satellitare."
        IrradianceSource.CLIMATOLOGY -> "Attesa calcolata da medie storiche di irraggiamento."
        IrradianceSource.MIXED -> "Attesa calcolata da irraggiamento satellitare e, dove manca, da medie storiche."
        IrradianceSource.MOCK -> "Dati dimostrativi."
        IrradianceSource.UNKNOWN -> "Origine dell'irraggiamento non nota."
    }
    return if (summary.missingDays > 0) "$source Giorni senza telemetria: ${summary.missingDays}." else source
}
