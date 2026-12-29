package it.percorsisolari.cioli1917.domain

import java.time.LocalDate
import java.time.YearMonth

enum class PeriodKind { MONTH, YEAR, ALL }

/** What one dashboard page shows. [offset] counts back from the current month or year. */
data class Period(val kind: PeriodKind, val offset: Int = 0) {

    val granularity: Granularity
        get() = when (kind) {
            PeriodKind.MONTH -> Granularity.DAY
            PeriodKind.YEAR -> Granularity.MONTH
            PeriodKind.ALL -> Granularity.YEAR
        }

    fun range(today: LocalDate): Pair<LocalDate, LocalDate> {
        val (start, end) = when (kind) {
            PeriodKind.MONTH -> YearMonth.from(today).minusMonths(offset.toLong())
                .let { it.atDay(1) to it.atEndOfMonth() }
            PeriodKind.YEAR -> (today.year - offset)
                .let { LocalDate.of(it, 1, 1) to LocalDate.of(it, 12, 31) }
            PeriodKind.ALL -> LocalDate.of(today.year - ALL_YEARS + 1, 1, 1) to today
        }
        return start to minOf(end, today)
    }

    private companion object {
        const val ALL_YEARS = 5
    }
}
