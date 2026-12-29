package it.percorsisolari.cioli1917.export

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import it.percorsisolari.cioli1917.domain.Plant
import it.percorsisolari.cioli1917.domain.Reconciliation
import it.percorsisolari.cioli1917.domain.ReconciliationMath
import it.percorsisolari.cioli1917.ui.Format
import java.io.File
import java.io.OutputStream
import java.math.BigDecimal
import java.time.Instant
import java.util.Locale

enum class ReportFormat(val extension: String, val mime: String) {
    CSV("csv", "text/csv"),
    PDF("pdf", "application/pdf")
}

/** Semicolons, decimal commas and a BOM, as Excel expects with Italian settings. */
object CsvReport {
    private val header = listOf(
        "Periodo", "Misurata (kWh)", "Misurata confrontabile (kWh)", "Attesa (kWh)", "Scostamento (%)",
        "Energia GSE (kWh)", "Tariffa (EUR/kWh)", "Dovuto (EUR)", "Pagato (EUR)", "Differenza (EUR)",
        "Data pagamento", "Stato"
    )

    fun render(report: Reconciliation): String {
        val rows = report.months.map { month ->
            listOf(
                month.period,
                decimal(month.measuredKwh, 1),
                decimal(month.comparedKwh, 1),
                decimal(month.expectedKwh, 1),
                decimal(ReconciliationMath.variancePercent(month.comparedKwh, month.expectedKwh), 1),
                decimal(month.gseKwh, 1),
                decimal(month.tariffEurKwh, 5),
                euro(month.dueCents),
                euro(month.paidCents),
                euro(ReconciliationMath.paymentDifferenceCents(month)),
                month.paidOn?.toString().orEmpty(),
                Format.status(month.status)
            )
        }
        return "\uFEFF" + (listOf(header) + rows).joinToString("\r\n", postfix = "\r\n") { it.joinToString(";") }
    }

    private fun decimal(value: Double?, digits: Int) =
        value?.let { String.format(Locale.ITALY, "%.${digits}f", it) }.orEmpty()

    private fun euro(cents: Long?) =
        cents?.let { BigDecimal.valueOf(it, 2).toPlainString().replace('.', ',') }.orEmpty()
}

class PdfReport(private val plant: Plant, private val report: Reconciliation, private val syncedAt: Instant) {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f }
    private val bold = Paint(text).apply { typeface = Typeface.DEFAULT_BOLD }
    private val title = Paint(bold).apply { textSize = 16f }
    private val line = Paint().apply { color = 0xFFBBBBBB.toInt() }

    fun write(output: OutputStream) {
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, 1).create())
            val canvas = page.canvas
            var y = 50f
            canvas.drawText("Riconciliazione incentivi ${report.year}", MARGIN, y, title)
            y += 18
            canvas.drawText("${plant.name} · ${Format.number(plant.capacityKwp)} kWp", MARGIN, y, text)
            y += 13
            canvas.drawText("Dati aggiornati al ${Format.dateTime(syncedAt)}", MARGIN, y, text)
            y += 28

            fun row(cells: List<String>, paint: Paint) {
                cells.forEachIndexed { index, cell ->
                    val numeric = index in 1..6
                    val x = COLUMNS[index]
                    canvas.drawText(cell, if (numeric) x - paint.measureText(cell) else x, y, paint)
                }
                canvas.drawLine(MARGIN, y + 6, WIDTH - MARGIN, y + 6, line)
                y += 20
            }

            row(listOf("Periodo", "Misurata kWh", "Attesa kWh", "Scost.", "GSE kWh", "Dovuto", "Pagato", "Stato"), bold)
            report.months.forEach { month ->
                val variance = ReconciliationMath.variancePercent(month.comparedKwh, month.expectedKwh)
                row(
                    listOf(
                        Format.period(month.period),
                        month.measuredKwh?.let { Format.number(it) } ?: Format.EMPTY,
                        Format.number(month.expectedKwh),
                        Format.percent(variance, signed = true),
                        month.gseKwh?.let { Format.number(it) } ?: Format.EMPTY,
                        Format.euro(month.dueCents),
                        Format.euro(month.paidCents),
                        Format.status(month.status)
                    ),
                    text
                )
            }
            val totals = ReconciliationMath.totals(report.months)
            row(
                listOf(
                    "Totale",
                    Format.number(totals.measuredKwh),
                    Format.number(totals.expectedKwh),
                    Format.percent(totals.variancePercent, signed = true),
                    "",
                    Format.euro(totals.dueCents),
                    Format.euro(totals.paidCents),
                    "Diff. ${Format.euro(totals.settledDifferenceCents, signed = true)}"
                ),
                bold
            )
            y += 8
            canvas.drawText(
                "Lo scostamento considera solo i giorni completi con telemetria. L'attesa è stimata dall'irraggiamento.",
                MARGIN, y, text
            )
            document.finishPage(page)
            document.writeTo(output)
        } finally {
            document.close()
        }
    }

    private companion object {
        const val WIDTH = 842
        const val HEIGHT = 595
        const val MARGIN = 40f
        val COLUMNS = floatArrayOf(40f, 185f, 265f, 330f, 410f, 500f, 590f, 615f)
    }
}

object ReportExporter {
    fun write(
        context: Context,
        plant: Plant,
        report: Reconciliation,
        syncedAt: Instant,
        format: ReportFormat
    ): File {
        val folder = File(context.cacheDir, "exports").apply {
            deleteRecursively()
            mkdirs()
        }
        val file = File(folder, "riconciliazione_${plant.id}_${report.year}.${format.extension}")
        when (format) {
            ReportFormat.CSV -> file.writeText(CsvReport.render(report))
            ReportFormat.PDF -> file.outputStream().use { PdfReport(plant, report, syncedAt).write(it) }
        }
        return file
    }

    fun share(context: Context, file: File, format: ReportFormat) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, file.name))
    }
}
