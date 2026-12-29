package it.percorsisolari.cioli1917

import it.percorsisolari.cioli1917.data.local.CacheDao
import it.percorsisolari.cioli1917.data.local.CachedResponse
import it.percorsisolari.cioli1917.data.remote.ApiClient
import it.percorsisolari.cioli1917.data.remote.RetryInterceptor
import it.percorsisolari.cioli1917.data.remote.TokenStore
import it.percorsisolari.cioli1917.data.remote.Tokens
import it.percorsisolari.cioli1917.data.repository.CachedSolarRepository
import it.percorsisolari.cioli1917.data.repository.SessionManager
import it.percorsisolari.cioli1917.data.repository.SessionState
import it.percorsisolari.cioli1917.domain.AppError
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NetworkTest {

    private class MemoryStore(var tokens: Tokens?) : TokenStore {
        override fun load() = tokens
        override fun save(tokens: Tokens) { this.tokens = tokens }
        override fun clear() { tokens = null }
    }

    private class MemoryCache : CacheDao {
        val items = mutableMapOf<String, CachedResponse>()
        override suspend fun get(key: String) = items[key]
        override suspend fun put(item: CachedResponse) { items[item.key] = item }
        override suspend fun clear() = items.clear()
    }

    private val server = MockWebServer()
    private val store = MemoryStore(Tokens("old", "refresh"))
    private val delays = mutableListOf<Long>()
    private var expired = 0
    private lateinit var client: ApiClient
    private lateinit var repository: CachedSolarRepository

    private val plants = """[{"id":"p","name":"P","capacity_kwp":300.0,"sections":[],"new_field":1}]"""
    private val newTokens = """{"access_token":"new","refresh_token":"refresh2","token_type":"bearer","expires_in":900}"""

    @Before
    fun setUp() {
        server.start()
        client = ApiClient(
            server.url("/api/").toString(), store, { expired++ },
            RetryInterceptor(baseDelayMs = 100, sleep = { delays += it })
        )
        repository = CachedSolarRepository({ client.solar }, MemoryCache())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun retriesWithGrowingDelays() = runBlocking {
        repeat(2) { server.enqueue(json("{}", 503)) }
        server.enqueue(json(plants))
        assertFalse(repository.plants().stale)
        assertEquals(2, delays.size)
        assertTrue(delays[0] in 100..125 && delays[1] in 200..250)
    }

    @Test
    fun givesUpAfterThreeRetries() {
        repeat(4) { server.enqueue(json("{}", 503)) }
        assertThrows(AppError.Server::class.java) { runBlocking { repository.plants() } }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun doesNotRetryClientErrors() {
        server.enqueue(json("{}", 404))
        assertThrows(AppError.Server::class.java) { runBlocking { repository.plants() } }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun servesCacheWhenServerFails() = runBlocking {
        server.enqueue(json(plants))
        val fresh = repository.plants()
        repeat(4) { server.enqueue(json("{}", 503)) }
        val cached = repository.plants()
        assertTrue(cached.stale)
        assertEquals(fresh.value, cached.value)
        assertEquals(fresh.syncedAt.toEpochMilli(), cached.syncedAt.toEpochMilli())
    }

    @Test
    fun htmlPageIsReportedAsBadResponse() {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<!DOCTYPE html>"))
        assertThrows(AppError.BadResponse::class.java) { runBlocking { repository.plants() } }
    }

    @Test
    fun concurrentRequestsRefreshOnce() = runBlocking {
        var refreshes = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/api/auth/refresh" -> json(newTokens).also { synchronized(server) { refreshes++ } }
                request.getHeader("Authorization") == "Bearer new" -> json(plants)
                else -> json("{}", 401)
            }
        }
        List(5) { async(kotlinx.coroutines.Dispatchers.IO) { client.solar.plants() } }.awaitAll()
        assertEquals(1, refreshes)
        assertEquals(Tokens("new", "refresh2"), store.tokens)
    }

    @Test
    fun rejectedRefreshEndsTheSession() {
        repeat(2) { server.enqueue(json("{}", 401)) }
        assertThrows(AppError.SessionExpired::class.java) { runBlocking { repository.plants() } }
        assertNull(store.tokens)
        assertEquals(1, expired)
    }

    @Test
    fun unavailableRefreshKeepsTheSessionAndServesCache() = runBlocking {
        server.enqueue(json(plants))
        repository.plants()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                json("{}", if (request.path == "/api/auth/refresh") 503 else 401)
        }
        assertTrue(repository.plants().stale)
        assertEquals(Tokens("old", "refresh"), store.tokens)
        assertEquals(0, expired)
    }

    @Test
    fun loginAndLogout() = runBlocking {
        store.clear()
        var cleared = false
        val session = SessionManager(store, { client.auth }) { cleared = true }
        server.enqueue(json("{}", 401))
        assertThrows(AppError.InvalidCredentials::class.java) { runBlocking { session.login("a", "b") } }
        server.enqueue(json(newTokens))
        session.login(" a@b.it ", "secret")
        server.takeRequest()
        assertEquals("""{"email":"a@b.it","password":"secret"}""", server.takeRequest().body.readUtf8())
        assertEquals(SessionState.SIGNED_IN, session.state.value)
        session.logout()
        assertTrue(cleared)
        assertNull(store.tokens)
    }
}
