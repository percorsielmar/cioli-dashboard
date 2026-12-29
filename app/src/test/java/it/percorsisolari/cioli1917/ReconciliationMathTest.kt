package it.percorsisolari.cioli1917

import it.percorsisolari.cioli1917.domain.Granularity
import it.percorsisolari.cioli1917.domain.Period
import it.percorsisolari.cioli1917.domain.PeriodKind
import it.percorsisolari.cioli1917.domain.Reconciliation
import it.percorsisolari.cioli1917.domain.ReconciliationMath
import it.percorsisolari.cioli1917.domain.ReconciliationMonth
import it.percorsisolari.cioli1917.domain.ReconciliationStatus
import it.percorsisolari.cioli1917.export.CsvReport
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReconciliationMathTest {

    private fun month(
        measured: Double? = 1000.0,
        compared: Double = 900.0,
        expected: Double = 1000.0,
        due: Long? = null,
        paid: Long? = null
    ) = ReconciliationMonth(
        "2026-01", measured, compared, expected, null, null, due, paid, null, ReconciliationStatus.NO_RECORD
    )

    @Test
    fun variance() {
        assertEquals(-10.0, ReconciliationMath.variancePercent(900.0, 1000.0)!!, 1e-9)
        assertEquals(5.0, ReconciliationMath.variancePercent(1050.0, 1000.0)!!, 1e-9)
        assertEquals(-100.0, ReconciliationMath.variancePercent(0.0, 1000.0)!!, 1e-9)
        assertNull(ReconciliationMath.variancePercent(0.0, 0.0))
    }

    @Test
    fun paymentDifferenceNeedsBothAmounts() {
        assertEquals(-500L, ReconciliationMath.paymentDifferenceCents(month(due = 10_000, paid = 9_500)))
        assertNull(ReconciliationMath.paymentDifferenceCents(month(due = 10_000)))
        assertNull(ReconciliationMath.paymentDifferenceCents(month(paid = 10_000)))
    }

    @Test
    fun totalsKeepPendingMonthsOutOfTheDifference() {
        val totals = ReconciliationMath.totals(
            listOf(month(due = 10_000, paid = 9_500), month(due = 20_000), month(measured = null, compared = 0.0, expected = 0.0))
        )
        assertEquals(2000.0, totals.measuredKwh, 1e-9)
        assertEquals(-10.0, totals.variancePercent!!, 1e-9)
        assertEquals(30_000L, totals.dueCents)
        assertEquals(9_500L, totals.paidCents)
        assertEquals(-500L, totals.settledDifferenceCents)
        assertEquals(20_000L, totals.pendingCents)
    }

    @Test
    fun totalsOfNothing() {
        val totals = ReconciliationMath.totals(emptyList())
        assertNull(totals.variancePercent)
        assertEquals(0L, totals.dueCents)
    }

    @Test
    fun centsAreExact() {
        assertEquals(129_629L, ReconciliationMath.eurToCents(1296.29))
        assertEquals(29L, ReconciliationMath.eurToCents(0.29))
        assertEquals(101L, ReconciliationMath.eurToCents(1.005))
    }

    @Test
    fun periodsEndAtToday() {
        val today = LocalDate.of(2026, 1, 15)
        assertEquals(LocalDate.of(2026, 1, 1) to today, Period(PeriodKind.MONTH).range(today))
        assertEquals(
            LocalDate.of(2025, 12, 1) to LocalDate.of(2025, 12, 31),
            Period(PeriodKind.MONTH, 1).range(today)
        )
        assertEquals(
            LocalDate.of(2025, 1, 1) to LocalDate.of(2025, 12, 31),
            Period(PeriodKind.YEAR, 1).range(today)
        )
        assertEquals(Granularity.YEAR, Period(PeriodKind.ALL).granularity)
    }

    @Test
    fun csvUsesItalianFormatAndLeavesUnknownValuesEmpty() {
        val csv = CsvReport.render(Reconciliation("p", 2026, listOf(month(due = 10_005, paid = null))))
        val lines = csv.removePrefix("\uFEFF").trim().split("\r\n")
        assertTrue(csv.startsWith("\uFEFFPeriodo;"))
        assertEquals("2026-01;1000,0;900,0;1000,0;-10,0;;;100,05;;;;Nessun dato GSE", lines[1])
    }
}
