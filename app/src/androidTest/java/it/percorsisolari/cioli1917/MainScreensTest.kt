package it.percorsisolari.cioli1917

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.percorsisolari.cioli1917.data.local.EncryptedTokenStore
import it.percorsisolari.cioli1917.data.remote.Tokens
import it.percorsisolari.cioli1917.domain.Plant
import it.percorsisolari.cioli1917.export.ReportExporter
import it.percorsisolari.cioli1917.export.ReportFormat
import it.percorsisolari.cioli1917.ui.CioliRoot
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MainScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val server = MockWebServer()
    private val offline = AtomicBoolean(false)
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS").close()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                val body = when {
                    offline.get() -> return MockResponse().setResponseCode(500)
                    path.endsWith("/auth/login") -> """{"access_token":"a","refresh_token":"r"}"""
                    path.endsWith("/plants") -> PLANTS
                    path.endsWith("/summary") -> SUMMARY
                    path.endsWith("/reconciliation") -> RECONCILIATION
                    path.endsWith("/anomalies") -> ANOMALIES
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            }
        }
        server.start()
        val url = server.url("/api/").toString()
        container = AppContainer(context, urlFor = { url })
        runBlocking { container.session.logout() }
        compose.setContent { CioliRoot(container) }
    }

    @After
    fun tearDown() {
        runBlocking { container.session.logout() }
        server.shutdown()
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)

    private fun login() {
        compose.onNodeWithTag("email").performTextInput("demo@cioli1917.test")
        compose.onNodeWithTag("password").performTextInput("demo-password")
        compose.onNodeWithTag("login").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("sync-badge"), 10_000)
    }

    @Test
    fun dashboardShowsKpisAndChartValues() {
        login()
        compose.onNodeWithTag("plant-name").assertTextContains("Impianto Test")
        compose.onNodeWithText("1.900 kWh").assertIsDisplayed()
        compose.onNodeWithText("-5,0%").assertIsDisplayed()
        compose.onNodeWithTag("chart").performScrollTo().performTouchInput { click(centerLeft) }
        compose.onNodeWithTag("chart-value").assertTextContains("01/12/2026: 900 kWh su 1.000 kWh attesi")
    }

    @Test
    fun reportShowsReconciliationAsCardsAndTable() {
        login()
        compose.onNodeWithText("Report").performClick()
        waitFor("Pagato in meno")
        compose.onNodeWithTag("month-2026-01").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tabella").performScrollTo().performClick()
        compose.onNodeWithTag("table").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun alertOpensDetailSheet() {
        login()
        compose.onNodeWithText("Avvisi").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("anomaly"), 10_000)
        compose.onAllNodesWithTag("anomaly").onFirst().performClick()
        waitFor("Energia persa stimata")
        compose.onNodeWithTag("anomaly-detail").assertIsDisplayed()
    }

    @Test
    fun cachedDataIsMarkedWhenServerFails() {
        login()
        offline.set(true)
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Aggiorna")).performClick()
        waitFor("Server non disponibile")
        compose.onNodeWithText("1.900 kWh").assertIsDisplayed()
    }

    @Test
    fun logoutReturnsToLogin() {
        login()
        compose.onNodeWithText("Impostazioni").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("logout"), 10_000)
        compose.onNodeWithTag("logout").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("email"), 10_000)
        assertNull(container.tokenStore.load())
    }

    @Test
    fun tokensAreEncryptedOnDisk() {
        EncryptedTokenStore(context).save(Tokens("plain-access", "plain-refresh"))
        assertEquals(Tokens("plain-access", "plain-refresh"), EncryptedTokenStore(context).load())
        val file = context.dataDir.resolve("shared_prefs/session.xml").readText()
        assertTrue("plain-access" !in file && "plain-refresh" !in file)
    }

    @Test
    fun exportsReadableCsvAndPdf() = runBlocking {
        container.session.login("a", "b")
        val plant: Plant = container.repository.plants().value.first()
        val report = container.repository.reconciliation(plant.id, 2026)
        val csv = ReportExporter.write(context, plant, report.value, report.syncedAt, ReportFormat.CSV)
        assertTrue(csv.readText().contains("2026-01;"))
        val pdf = ReportExporter.write(context, plant, report.value, report.syncedAt, ReportFormat.PDF)
        val descriptor = android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        android.graphics.pdf.PdfRenderer(descriptor).use { assertEquals(1, it.pageCount) }
    }

    private companion object {
        const val PLANTS = """[{"id":"t","name":"Impianto Test","capacity_kwp":300,"sections":[
            {"id":"s1","name":"Inverter 1","capacity_kwp":150},{"id":"s2","name":"Inverter 2","capacity_kwp":150}]}]"""
        const val SUMMARY = """{"from_date":"2026-12-01","to_date":"2026-12-02","irradiance_source":"SATELLITE",
            "kpi":{"production_kwh":1900,"today_kwh":null,"compared_kwh":1900,"expected_kwh":2000,
            "performance_ratio":0.76,"missing_days":0,"estimated_incentive_eur":199.5,"incentive_status":"PENDING"},
            "series":[{"period":"2026-12-01","production_kwh":900,"expected_kwh":1000,"partial":false},
            {"period":"2026-12-02","production_kwh":1000,"expected_kwh":1000,"partial":false}]}"""
        const val RECONCILIATION = """{"plant_id":"t","year":2026,"months":[{"period":"2026-01","measured_kwh":1000,
            "compared_kwh":1000,"expected_kwh":1100,"gse_kwh":1000,"tariff_eur_kwh":0.105,"due_eur":105.0,
            "paid_eur":95.0,"paid_on":"2026-03-15","status":"UNDERPAID"}]}"""
        const val ANOMALIES = """{"items":[{"id":"x","section_id":"s1","severity":"HIGH","status":"OPEN",
            "start_date":"2026-12-01","end_date":"2026-12-02","title":"Produzione a zero","description":"Verificare.",
            "measured_kwh":0,"expected_kwh":500,"lost_kwh":500}]}"""
    }
}
