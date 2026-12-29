package it.percorsisolari.cioli1917.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.percorsisolari.cioli1917.domain.ReconciliationStatus
import it.percorsisolari.cioli1917.domain.SeriesPoint
import it.percorsisolari.cioli1917.domain.Synced

@Composable
fun <T> SyncBadge(data: Synced<T>) {
    val stale = data.stale
    Surface(
        color = if (stale) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small
    ) {
        val time = Format.dateTime(data.syncedAt)
        Text(
            if (stale) "Server non disponibile · dati del $time" else "Ultimo aggiornamento $time",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).testTag("sync-badge")
        )
    }
}

@Composable
fun StatusLabel(status: ReconciliationStatus) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (status) {
        ReconciliationStatus.MATCHED -> colors.primaryContainer to colors.onPrimaryContainer
        ReconciliationStatus.UNDERPAID, ReconciliationStatus.ENERGY_MISMATCH ->
            colors.errorContainer to colors.onErrorContainer
        ReconciliationStatus.PENDING, ReconciliationStatus.OVERPAID ->
            colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.surface to colors.onSurfaceVariant
    }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            Format.status(status),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun <T> Picker(label: String, options: List<Pair<T, String>>, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }) {
            Text(label)
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Cambia")
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(value) })
            }
        }
    }
}

@Composable
fun LoadingOrError(loading: Boolean, error: String?, onRetry: () -> Unit) {
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = onRetry) { Text("Riprova") }
        }
    }
}

/** Bars show measured production, the line shows the expected baseline. Tap or drag to read a value. */
@Composable
fun ProductionChart(series: List<SeriesPoint>, modifier: Modifier = Modifier) {
    var selected by rememberSaveable(series) { mutableStateOf<Int?>(null) }
    val bar = MaterialTheme.colorScheme.primary
    val expected = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = series.maxOfOrNull { maxOf(it.productionKwh ?: 0.0, it.expectedKwh) }?.takeIf { it > 0 } ?: 1.0

    Column(modifier) {
        val point = selected?.let(series::getOrNull)
        Text(
            if (point == null) "Tocca il grafico per i dettagli"
            else "${Format.period(point.period)}: ${Format.kwh(point.productionKwh)} su " +
                "${Format.kwh(point.expectedKwh)} attesi" + if (point.partial) " (parziale)" else "",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("chart-value")
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .padding(vertical = 8.dp)
                .testTag("chart")
                .semantics { contentDescription = "Grafico produzione e attesa, ${series.size} periodi" }
                .pointerInput(series) {
                    detectTapGestures { selected = indexAt(it.x, size.width, series.size) }
                }
                .pointerInput(series) {
                    detectHorizontalDragGestures { change, _ ->
                        selected = indexAt(change.position.x, size.width, series.size)
                    }
                }
        ) {
            if (series.isEmpty()) return@Canvas
            val slot = size.width / series.size
            for (i in 0..4) {
                val y = size.height * i / 4
                drawLine(grid, Offset(0f, y), Offset(size.width, y))
            }
            fun y(value: Double) = (size.height * (1 - value / max)).toFloat()
            series.forEachIndexed { index, item ->
                val alpha = when {
                    selected == index -> 1f
                    selected != null -> 0.4f
                    item.partial -> 0.5f
                    else -> 0.85f
                }
                val top = y(item.productionKwh ?: 0.0)
                drawRoundRect(
                    bar.copy(alpha = alpha),
                    topLeft = Offset(slot * (index + 0.15f), top),
                    size = Size(slot * 0.7f, size.height - top),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
            }
            // Periods with nothing comparable have no baseline, so the line breaks there.
            series.zipWithNext().forEachIndexed { index, (a, b) ->
                if (a.expectedKwh > 0 && b.expectedKwh > 0) {
                    drawLine(
                        expected,
                        Offset(slot * (index + 0.5f), y(a.expectedKwh)),
                        Offset(slot * (index + 1.5f), y(b.expectedKwh)),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            }
            if (series.size == 1 && series[0].expectedKwh > 0) {
                val level = y(series[0].expectedKwh)
                drawLine(expected, Offset(0f, level), Offset(size.width, level), strokeWidth = 2.dp.toPx())
            }
        }
        if (series.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(series.first(), series.last()).distinct().forEach {
                    Text(Format.period(it.period), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
            Legend(bar, "Misurata")
            Legend(expected, "Attesa")
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("■", color = color)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun indexAt(x: Float, width: Int, count: Int): Int? =
    if (count == 0 || width == 0) null else (x / width * count).toInt().coerceIn(0, count - 1)
