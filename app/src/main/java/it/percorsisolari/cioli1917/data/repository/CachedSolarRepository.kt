package it.percorsisolari.cioli1917.data.repository

import it.percorsisolari.cioli1917.data.local.CacheDao
import it.percorsisolari.cioli1917.data.local.CachedResponse
import it.percorsisolari.cioli1917.data.remote.AnomalyListDto
import it.percorsisolari.cioli1917.data.remote.ApiJson
import it.percorsisolari.cioli1917.data.remote.PlantDto
import it.percorsisolari.cioli1917.data.remote.ReconciliationDto
import it.percorsisolari.cioli1917.data.remote.SolarApi
import it.percorsisolari.cioli1917.data.remote.SummaryDto
import it.percorsisolari.cioli1917.domain.AnomalyFilter
import it.percorsisolari.cioli1917.domain.AppError
import it.percorsisolari.cioli1917.domain.Granularity
import it.percorsisolari.cioli1917.domain.SolarRepository
import it.percorsisolari.cioli1917.domain.Synced
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import retrofit2.HttpException

fun Throwable.toAppError(): AppError? = when (this) {
    is AppError -> this
    is HttpException -> if (code() == 401) AppError.SessionExpired() else AppError.Server(code())
    is SerializationException, is DateTimeException -> AppError.BadResponse()
    is IOException -> AppError.Offline()
    else -> null
}

class CachedSolarRepository(
    private val api: () -> SolarApi,
    private val cache: CacheDao,
    private val clock: Clock = Clock.systemUTC()
) : SolarRepository {

    override suspend fun plants() =
        load("plants", ListSerializer(PlantDto.serializer()), { plants() }) { list -> list.map { it.toDomain() } }

    override suspend fun summary(
        plantId: String,
        sectionId: String?,
        from: LocalDate,
        to: LocalDate,
        granularity: Granularity
    ) = load(
        // "to" moves every day for the current period, so it is left out of the key to keep
        // yesterday's copy available offline.
        "summary/$plantId/${sectionId.orEmpty()}/$from/${granularity.api}",
        SummaryDto.serializer(),
        { summary(plantId, from.toString(), to.toString(), granularity.api, sectionId) },
        SummaryDto::toDomain
    )

    override suspend fun reconciliation(plantId: String, year: Int) = load(
        "reconciliation/$plantId/$year",
        ReconciliationDto.serializer(),
        { reconciliation(plantId, year) },
        ReconciliationDto::toDomain
    )

    override suspend fun anomalies(plantId: String, filter: AnomalyFilter) = load(
        "anomalies/$plantId/${filter.api}",
        AnomalyListDto.serializer(),
        { anomalies(plantId, filter.api) }
    ) { list -> list.items.map { it.toDomain() } }

    override suspend fun clearCache() = cache.clear()

    private suspend fun <D, T> load(
        key: String,
        serializer: KSerializer<D>,
        fetch: suspend SolarApi.() -> D,
        map: (D) -> T
    ): Synced<T> = try {
        val dto = api().fetch()
        val value = map(dto)
        val now = clock.instant()
        cache.put(CachedResponse(key, ApiJson.encodeToString(serializer, dto), now.toEpochMilli()))
        Synced(value, now, stale = false)
    } catch (error: Exception) {
        val appError = error.toAppError() ?: throw error
        if (appError is AppError.SessionExpired) throw appError
        cached(key, serializer, map) ?: throw appError
    }

    private suspend fun <D, T> cached(key: String, serializer: KSerializer<D>, map: (D) -> T): Synced<T>? {
        val item = cache.get(key) ?: return null
        return try {
            val value = map(ApiJson.decodeFromString(serializer, item.payload))
            Synced(value, Instant.ofEpochMilli(item.syncedAt), stale = true)
        } catch (_: SerializationException) {
            null
        }
    }
}
