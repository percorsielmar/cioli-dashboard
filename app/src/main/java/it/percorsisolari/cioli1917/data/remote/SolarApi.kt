package it.percorsisolari.cioli1917.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface AuthApi {
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): TokenDto

    @POST("auth/refresh")
    fun refresh(@Body body: RefreshRequest): retrofit2.Call<TokenDto>
}

interface SolarApi {
    @GET("plants")
    suspend fun plants(): List<PlantDto>

    @GET("plants/{id}/summary")
    suspend fun summary(
        @Path("id") plantId: String,
        @Query("from") from: String,
        @Query("to") to: String,
        @Query("granularity") granularity: String,
        @Query("section") section: String?
    ): SummaryDto

    @GET("plants/{id}/reconciliation")
    suspend fun reconciliation(@Path("id") plantId: String, @Query("year") year: Int): ReconciliationDto

    @GET("plants/{id}/anomalies")
    suspend fun anomalies(@Path("id") plantId: String, @Query("status") status: String): AnomalyListDto
}
