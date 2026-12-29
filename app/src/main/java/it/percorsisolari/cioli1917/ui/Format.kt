package it.percorsisolari.cioli1917.ui

import it.percorsisolari.cioli1917.domain.ReconciliationStatus
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object Format {
    private val locale = Locale.ITALY
    private val date = DateTimeFormatter.ofPattern("dd/MM/yyyy", locale)
    private val dateTime = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", locale)
    private val month = DateTimeFormatter.ofPattern("MMM yyyy", locale)
    const val EMPTY = "–"

    fun number(value: Double, decimals: Int = 0): String = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
    }.format(value)

    fun kwh(value: Double?): String = if (value == null) EMPTY else "${number(value)} kWh"

    fun percent(value: Double?, signed: Boolean = false): String {
        if (value == null) return EMPTY
        val sign = if (signed && value > 0) "+" else ""
        return "$sign${number(value, 1)}%"
    }

    fun euro(cents: Long?, signed: Boolean = false): String {
        if (cents == null) return EMPTY
        val sign = if (signed && cents > 0) "+" else ""
        return "$sign${number(BigDecimal.valueOf(cents, 2).toDouble(), 2)} €"
    }

    fun date(value: LocalDate): String = date.format(value)

    fun dateTime(value: Instant): String = dateTime.format(value.atZone(ZoneId.systemDefault()))

    /** Turns the API period ("2026", "2026-05" or "2026-05-31") into a label. */
    fun period(value: String): String = when (value.length) {
        10 -> date(LocalDate.parse(value))
        7 -> month.format(YearMonth.parse(value))
        else -> value
    }

    fun status(value: ReconciliationStatus): String = when (value) {
        ReconciliationStatus.NO_RECORD -> "Nessun dato GSE"
        ReconciliationStatus.PENDING -> "In attesa di pagamento"
        ReconciliationStatus.MATCHED -> "Riconciliato"
        ReconciliationStatus.ENERGY_MISMATCH -> "Energia non coincide"
        ReconciliationStatus.UNDERPAID -> "Pagato in meno"
        ReconciliationStatus.OVERPAID -> "Pagato in più"
        ReconciliationStatus.UNKNOWN -> "Stato sconosciuto"
    }
}
