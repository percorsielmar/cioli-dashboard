package it.percorsisolari.cioli1917.data.repository

import it.percorsisolari.cioli1917.data.remote.AuthApi
import it.percorsisolari.cioli1917.data.remote.LoginRequest
import it.percorsisolari.cioli1917.data.remote.TokenStore
import it.percorsisolari.cioli1917.data.remote.Tokens
import it.percorsisolari.cioli1917.domain.AppError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import retrofit2.HttpException

enum class SessionState { SIGNED_OUT, EXPIRED, SIGNED_IN }

class SessionManager(
    private val store: TokenStore,
    private val authApi: () -> AuthApi,
    private val clearLocalData: suspend () -> Unit
) {
    private val mutableState =
        MutableStateFlow(if (store.load() == null) SessionState.SIGNED_OUT else SessionState.SIGNED_IN)
    val state = mutableState.asStateFlow()

    suspend fun login(email: String, password: String) =
        authenticate(LoginRequest(email = email.trim(), password = password))

    suspend fun loginWithToken(token: String) = authenticate(LoginRequest(apiToken = token.trim()))

    suspend fun logout() {
        store.clear()
        clearLocalData()
        mutableState.value = SessionState.SIGNED_OUT
    }

    fun onExpired() {
        mutableState.value = SessionState.EXPIRED
    }

    private suspend fun authenticate(request: LoginRequest) {
        val tokens = try {
            authApi().login(request)
        } catch (error: Exception) {
            throw when {
                error is HttpException && error.code() in listOf(401, 422) -> AppError.InvalidCredentials()
                else -> error.toAppError() ?: error
            }
        }
        store.save(Tokens(tokens.accessToken, tokens.refreshToken))
        mutableState.value = SessionState.SIGNED_IN
    }
}
