package it.percorsisolari.cioli1917.data.remote

import it.percorsisolari.cioli1917.domain.Anomaly
import it.percorsisolari.cioli1917.domain.IrradianceSource
import it.percorsisolari.cioli1917.domain.Plant
import it.percorsisolari.cioli1917.domain.Reconciliation
import it.percorsisolari.cioli1917.domain.ReconciliationMath.eurToCents
import it.percorsisolari.cioli1917.domain.ReconciliationMonth
import it.percorsisolari.cioli1917.domain.ReconciliationStatus
import it.percorsisolari.cioli1917.domain.Section
import it.percorsisolari.cioli1917.domain.SeriesPoint
import it.percorsisolari.cioli1917.domain.Severity
import it.percorsisolari.cioli1917.domain.Summary
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private inline fun <reified T : Enum<T>> parse(value: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == value } ?: fallback

@Serializable
data class LoginRequest(
    val email: String? = null,
    val password: String? = null,
    @SerialName("api_token") val apiToken: String? = null
)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class TokenDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String
)

@Serializable
data class SectionDto(val id: String, val name: String, @SerialName("capacity_kwp") val capacityKwp: Double)

@Serializable
data class PlantDto(
    val id: String,
    val name: String,
    @SerialName("capacity_kwp") val capacityKwp: Double,
    val sections: List<SectionDto>
) {
    fun toDomain() = Plant(id, name, capacityKwp, sections.map { Section(it.id, it.name, it.capacityKwp) })
}

@Serializable
data class KpiDto(
    @SerialName("production_kwh") val productionKwh: Double,
    @SerialName("today_kwh") val todayKwh: Double?,
    @SerialName("compared_kwh") val comparedKwh: Double,
    @SerialName("expected_kwh") val expectedKwh: Double,
    @SerialName("performance_ratio") val performanceRatio: Double?,
    @SerialName("missing_days") val missingDays: Int,
    @SerialName("estimated_incentive_eur") val estimatedIncentiveEur: Double?,
    @SerialName("incentive_status") val incentiveStatus: String
)

@Serializable
data class SeriesPointDto(
    val period: String,
    @SerialName("production_kwh") val productionKwh: Double?,
    @SerialName("expected_kwh") val expectedKwh: Double,
    val partial: Boolean
)

@Serializable
data class SummaryDto(
    @SerialName("from_date") val from: String,
    @SerialName("to_date") val to: String,
    @SerialName("irradiance_source") val irradianceSource: String,
    val kpi: KpiDto,
    val series: List<SeriesPointDto>
) {
    fun toDomain() = Summary(
        from = LocalDate.parse(from),
        to = LocalDate.parse(to),
        productionKwh = kpi.productionKwh,
        todayKwh = kpi.todayKwh,
        comparedKwh = kpi.comparedKwh,
        expectedKwh = kpi.expectedKwh,
        performanceRatio = kpi.performanceRatio,
        missingDays = kpi.missingDays,
        estimatedIncentiveCents = kpi.estimatedIncentiveEur?.let(::eurToCents),
        incentiveStatus = parse(kpi.incentiveStatus, ReconciliationStatus.UNKNOWN),
        irradianceSource = parse(irradianceSource, IrradianceSource.UNKNOWN),
        series = series.map { SeriesPoint(it.period, it.productionKwh, it.expectedKwh, it.partial) }
    )
}

@Serializable
data class ReconciliationMonthDto(
    val period: String,
    @SerialName("measured_kwh") val measuredKwh: Double?,
    @SerialName("compared_kwh") val comparedKwh: Double,
    @SerialName("expected_kwh") val expectedKwh: Double,
    @SerialName("gse_kwh") val gseKwh: Double?,
    @SerialName("tariff_eur_kwh") val tariffEurKwh: Double?,
    @SerialName("due_eur") val dueEur: Double?,
    @SerialName("paid_eur") val paidEur: Double?,
    @SerialName("paid_on") val paidOn: String?,
    val status: String
)

@Serializable
data class ReconciliationDto(
    @SerialName("plant_id") val plantId: String,
    val year: Int,
    val months: List<ReconciliationMonthDto>
) {
    fun toDomain() = Reconciliation(
        plantId,
        year,
        months.map {
            ReconciliationMonth(
                period = it.period,
                measuredKwh = it.measuredKwh,
                comparedKwh = it.comparedKwh,
                expectedKwh = it.expectedKwh,
                gseKwh = it.gseKwh,
                tariffEurKwh = it.tariffEurKwh,
                dueCents = it.dueEur?.let(::eurToCents),
                paidCents = it.paidEur?.let(::eurToCents),
                paidOn = it.paidOn?.let(LocalDate::parse),
                status = parse(it.status, ReconciliationStatus.UNKNOWN)
            )
        }
    )
}

@Serializable
data class AnomalyDto(
    val id: String,
    @SerialName("section_id") val sectionId: String?,
    val severity: String,
    val status: String,
    @SerialName("start_date") val start: String,
    @SerialName("end_date") val end: String,
    val title: String,
    val description: String,
    @SerialName("measured_kwh") val measuredKwh: Double?,
    @SerialName("expected_kwh") val expectedKwh: Double?,
    @SerialName("lost_kwh") val lostKwh: Double?
) {
    fun toDomain() = Anomaly(
        id = id,
        sectionId = sectionId,
        severity = parse(severity, Severity.UNKNOWN),
        open = status == "OPEN",
        start = LocalDate.parse(start),
        end = LocalDate.parse(end),
        title = title,
        description = description,
        measuredKwh = measuredKwh,
        expectedKwh = expectedKwh,
        lostKwh = lostKwh
    )
}

@Serializable
data class AnomalyListDto(val items: List<AnomalyDto>)
