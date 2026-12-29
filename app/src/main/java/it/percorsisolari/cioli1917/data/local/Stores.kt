package it.percorsisolari.cioli1917.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import it.percorsisolari.cioli1917.BuildConfig
import it.percorsisolari.cioli1917.data.remote.TokenStore
import it.percorsisolari.cioli1917.data.remote.Tokens
import java.security.GeneralSecurityException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class EncryptedTokenStore(private val context: Context) : TokenStore {

    private val preferences: SharedPreferences by lazy {
        try {
            open()
        } catch (_: GeneralSecurityException) {
            // The Keystore key is gone (e.g. after a system restore): the old tokens are unreadable.
            context.deleteSharedPreferences(FILE)
            open()
        }
    }

    private var cached: Tokens? = null
    private var loaded = false

    @Synchronized
    override fun load(): Tokens? {
        if (!loaded) {
            val access = preferences.getString(ACCESS, null)
            val refresh = preferences.getString(REFRESH, null)
            cached = if (access != null && refresh != null) Tokens(access, refresh) else null
            loaded = true
        }
        return cached
    }

    @Synchronized
    override fun save(tokens: Tokens) {
        preferences.edit().putString(ACCESS, tokens.access).putString(REFRESH, tokens.refresh).commit()
        cached = tokens
        loaded = true
    }

    @Synchronized
    override fun clear() {
        preferences.edit().clear().commit()
        cached = null
        loaded = true
    }

    private fun open() = EncryptedSharedPreferences.create(
        FILE,
        MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private companion object {
        const val FILE = "session"
        const val ACCESS = "access"
        const val REFRESH = "refresh"
    }
}

enum class ServerProfile(val label: String, val url: String) {
    PRODUCTION("Produzione", BuildConfig.PROD_URL),
    STAGING("Staging", BuildConfig.STAGING_URL),
    LOCAL("Locale (mock)", BuildConfig.LOCAL_URL);

    companion object {
        val available: List<ServerProfile> = entries.filter { it.url.isNotEmpty() }
        val default: ServerProfile = if (LOCAL in available) LOCAL else PRODUCTION
    }
}

data class AppSettings(val profile: ServerProfile, val syncHours: Int, val notifications: Boolean)

private val Context.dataStore by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.dataStore.data.map { stored ->
        AppSettings(
            profile = ServerProfile.available.firstOrNull { it.name == stored[PROFILE] } ?: ServerProfile.default,
            syncHours = stored[SYNC_HOURS] ?: DEFAULT_SYNC_HOURS,
            notifications = stored[NOTIFICATIONS] ?: true
        )
    }

    suspend fun setProfile(profile: ServerProfile) = put { it[PROFILE] = profile.name }
    suspend fun setSyncHours(hours: Int) = put { it[SYNC_HOURS] = hours }
    suspend fun setNotifications(enabled: Boolean) = put { it[NOTIFICATIONS] = enabled }

    private suspend fun put(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(change)
    }

    private companion object {
        val PROFILE = stringPreferencesKey("profile")
        val SYNC_HOURS = intPreferencesKey("sync_hours")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        const val DEFAULT_SYNC_HOURS = 6
    }
}
