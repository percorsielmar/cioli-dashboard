package it.percorsisolari.cioli1917.data.remote

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.create

val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

data class Tokens(val access: String, val refresh: String)

interface TokenStore {
    fun load(): Tokens?
    fun save(tokens: Tokens)
    fun clear()
}

/** Retries idempotent requests on connection failures and temporary server errors. */
class RetryInterceptor(
    private val maxRetries: Int = 3,
    private val baseDelayMs: Long = 500,
    private val sleep: (Long) -> Unit = Thread::sleep
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var attempt = 0
        while (true) {
            val last = request.method != "GET" || attempt >= maxRetries
            try {
                val response = chain.proceed(request)
                if (last || response.code !in RETRYABLE) return response
                response.close()
            } catch (error: IOException) {
                if (last || chain.call().isCanceled()) throw error
            }
            sleep(delayFor(attempt))
            attempt++
        }
    }

    private fun delayFor(attempt: Int): Long {
        val delay = baseDelayMs shl attempt
        return delay + Random.nextLong(delay / 4 + 1)
    }

    private companion object {
        val RETRYABLE = setOf(429, 502, 503, 504)
    }
}

/** Exchanges the refresh token once for all requests that failed with the same access token. */
class TokenAuthenticator(
    private val store: TokenStore,
    private val authApi: AuthApi,
    private val onSessionExpired: () -> Unit
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? = synchronized(this) {
        if (response.priorResponse != null) return null
        val current = store.load() ?: return null
        val failed = response.request.header(AUTHORIZATION)
        val usable = if (failed != bearer(current)) current else refresh(current) ?: return null
        response.request.newBuilder().header(AUTHORIZATION, bearer(usable)).build()
    }

    private fun refresh(current: Tokens): Tokens? {
        val result = authApi.refresh(RefreshRequest(current.refresh)).execute()
        val body = result.body()
        // Logout or a server switch during the call must not bring the old session back.
        if (store.load() != current) return null
        if (result.isSuccessful && body != null) {
            return Tokens(body.accessToken, body.refreshToken).also(store::save)
        }
        if (result.code() != 401) throw IOException("token refresh unavailable: ${result.code()}")
        store.clear()
        onSessionExpired()
        return null
    }
}

private const val AUTHORIZATION = "Authorization"

private fun bearer(tokens: Tokens) = "Bearer ${tokens.access}"

class ApiClient(
    baseUrl: String,
    store: TokenStore,
    onSessionExpired: () -> Unit,
    retry: RetryInterceptor = RetryInterceptor()
) {
    private val plainClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    val auth: AuthApi = retrofit(baseUrl, plainClient).create()

    val solar: SolarApi = retrofit(
        baseUrl,
        plainClient.newBuilder()
            .addInterceptor(retry)
            .addInterceptor { chain ->
                val tokens = store.load()
                val request = chain.request()
                chain.proceed(
                    if (tokens == null) request
                    else request.newBuilder().header(AUTHORIZATION, bearer(tokens)).build()
                )
            }
            .authenticator(TokenAuthenticator(store, auth, onSessionExpired))
            .build()
    ).create()

    private fun retrofit(baseUrl: String, client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
        .build()
}
