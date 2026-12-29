package it.percorsisolari.cioli1917.domain

import java.time.LocalDate

/**
 * Every read returns fresh data when the server answers, and the last cached copy marked
 * stale when it does not. It throws [AppError] only if there is nothing to show.
 */
interface SolarRepository {
    suspend fun plants(): Synced<List<Plant>>

    suspend fun summary(
        plantId: String,
        sectionId: String?,
        from: LocalDate,
        to: LocalDate,
        granularity: Granularity
    ): Synced<Summary>

    suspend fun reconciliation(plantId: String, year: Int): Synced<Reconciliation>

    suspend fun anomalies(plantId: String, filter: AnomalyFilter): Synced<List<Anomaly>>

    suspend fun clearCache()
}
