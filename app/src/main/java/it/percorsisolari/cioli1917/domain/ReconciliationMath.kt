package it.percorsisolari.cioli1917.domain

import java.math.BigDecimal
import java.math.RoundingMode

data class ReconciliationTotals(
    val measuredKwh: Double,
    val comparedKwh: Double,
    val expectedKwh: Double,
    val variancePercent: Double?,
    val dueCents: Long,
    val paidCents: Long,
    /** Payment difference on settled months only; months still awaiting payment are excluded. */
    val settledDifferenceCents: Long,
    val pendingCents: Long
)

object ReconciliationMath {

    fun variancePercent(comparedKwh: Double, expectedKwh: Double): Double? =
        if (expectedKwh > 0) (comparedKwh - expectedKwh) / expectedKwh * 100 else null

    fun paymentDifferenceCents(month: ReconciliationMonth): Long? {
        val due = month.dueCents ?: return null
        val paid = month.paidCents ?: return null
        return paid - due
    }

    fun totals(months: List<ReconciliationMonth>): ReconciliationTotals {
        val compared = months.sumOf { it.comparedKwh }
        val expected = months.sumOf { it.expectedKwh }
        return ReconciliationTotals(
            measuredKwh = months.sumOf { it.measuredKwh ?: 0.0 },
            comparedKwh = compared,
            expectedKwh = expected,
            variancePercent = variancePercent(compared, expected),
            dueCents = months.sumOf { it.dueCents ?: 0L },
            paidCents = months.sumOf { it.paidCents ?: 0L },
            settledDifferenceCents = months.sumOf { paymentDifferenceCents(it) ?: 0L },
            pendingCents = months.filter { it.paidCents == null }.sumOf { it.dueCents ?: 0L }
        )
    }

    fun eurToCents(eur: Double): Long =
        BigDecimal.valueOf(eur).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong()
}
