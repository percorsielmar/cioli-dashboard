package it.percorsisolari.cioli1917.domain

import java.time.Instant
import java.time.LocalDate

data class Section(val id: String, val name: String, val capacityKwp: Double)

data class Plant(val id: String, val name: String, val capacityKwp: Double, val sections: List<Section>)

enum class Granularity(val api: String) { DAY("day"), MONTH("month"), YEAR("year") }

enum class ReconciliationStatus { NO_RECORD, PENDING, MATCHED, ENERGY_MISMATCH, UNDERPAID, OVERPAID, UNKNOWN }

enum class IrradianceSource { SATELLITE, CLIMATOLOGY, MIXED, MOCK, UNKNOWN }

data class SeriesPoint(
    val period: String,
    val productionKwh: Double?,
    val expectedKwh: Double,
    val partial: Boolean
)

data class Summary(
    val from: LocalDate,
    val to: LocalDate,
    val productionKwh: Double,
    val todayKwh: Double?,
    val comparedKwh: Double,
    val expectedKwh: Double,
    val performanceRatio: Double?,
    val missingDays: Int,
    val estimatedIncentiveCents: Long?,
    val incentiveStatus: ReconciliationStatus,
    val irradianceSource: IrradianceSource,
    val series: List<SeriesPoint>
)

data class ReconciliationMonth(
    val period: String,
    val measuredKwh: Double?,
    val comparedKwh: Double,
    val expectedKwh: Double,
    val gseKwh: Double?,
    val tariffEurKwh: Double?,
    val dueCents: Long?,
    val paidCents: Long?,
    val paidOn: LocalDate?,
    val status: ReconciliationStatus
)

data class Reconciliation(val plantId: String, val year: Int, val months: List<ReconciliationMonth>)

enum class Severity { LOW, MEDIUM, HIGH, CRITICAL, UNKNOWN }

enum class AnomalyFilter(val api: String) { OPEN("open"), RESOLVED("resolved"), ALL("all") }

data class Anomaly(
    val id: String,
    val sectionId: String?,
    val severity: Severity,
    val open: Boolean,
    val start: LocalDate,
    val end: LocalDate,
    val title: String,
    val description: String,
    val measuredKwh: Double?,
    val expectedKwh: Double?,
    val lostKwh: Double?
)

/** Data plus the moment it was last confirmed by the server. */
data class Synced<T>(val value: T, val syncedAt: Instant, val stale: Boolean)

sealed class AppError(message: String) : Exception(message) {
    class Offline : AppError("Server non raggiungibile. Controlla la connessione.")
    class InvalidCredentials : AppError("Credenziali o token non validi.")
    class SessionExpired : AppError("Sessione scaduta. Accedi di nuovo.")
    class Server(val code: Int) : AppError("Il server ha risposto con un errore ($code).")
    class BadResponse : AppError("Risposta del server non riconosciuta. Verifica che l'API sia installata.")
}
