package it.percorsisolari.cioli1917

import android.content.Context
import androidx.room.Room
import it.percorsisolari.cioli1917.data.local.CioliDatabase
import it.percorsisolari.cioli1917.data.local.EncryptedTokenStore
import it.percorsisolari.cioli1917.data.local.ServerProfile
import it.percorsisolari.cioli1917.data.local.SettingsStore
import it.percorsisolari.cioli1917.data.remote.ApiClient
import it.percorsisolari.cioli1917.data.remote.TokenStore
import it.percorsisolari.cioli1917.data.repository.CachedSolarRepository
import it.percorsisolari.cioli1917.data.repository.SessionManager
import it.percorsisolari.cioli1917.domain.SolarRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class AppContainer(
    context: Context,
    private val urlFor: (ServerProfile) -> String = ServerProfile::url,
    val tokenStore: TokenStore = EncryptedTokenStore(context)
) {
    val settings = SettingsStore(context)
    private val database = Room.databaseBuilder(context, CioliDatabase::class.java, "cioli.db").build()
    val seenAnomalies = database.seenAnomalies()

    @Volatile
    private var client: ApiClient = runBlocking { buildClient(settings.settings.first().profile) }

    val repository: SolarRepository = CachedSolarRepository({ client.solar }, database.cache())

    val session = SessionManager(tokenStore, { client.auth }, ::clearLocalData)

    /** Plant shown on every tab; null means the first one. */
    val selectedPlantId = MutableStateFlow<String?>(null)

    /** Tokens belong to one server, so changing server always signs out first. */
    suspend fun switchServer(profile: ServerProfile) {
        session.logout()
        settings.setProfile(profile)
        client = buildClient(profile)
    }

    private suspend fun clearLocalData() {
        repository.clearCache()
        seenAnomalies.clear()
        selectedPlantId.value = null
    }

    private fun buildClient(profile: ServerProfile): ApiClient =
        ApiClient(urlFor(profile), tokenStore, { session.onExpired() })
}
