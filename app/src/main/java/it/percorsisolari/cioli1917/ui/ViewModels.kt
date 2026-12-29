package it.percorsisolari.cioli1917.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.percorsisolari.cioli1917.AppContainer
import it.percorsisolari.cioli1917.data.local.ServerProfile
import it.percorsisolari.cioli1917.data.repository.toAppError
import it.percorsisolari.cioli1917.domain.Anomaly
import it.percorsisolari.cioli1917.domain.AnomalyFilter
import it.percorsisolari.cioli1917.domain.Period
import it.percorsisolari.cioli1917.domain.PeriodKind
import it.percorsisolari.cioli1917.domain.Plant
import it.percorsisolari.cioli1917.domain.Reconciliation
import it.percorsisolari.cioli1917.domain.Summary
import it.percorsisolari.cioli1917.domain.Synced
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private fun Throwable.userMessage(): String = (toAppError() ?: throw this).message.orEmpty()

data class LoginUiState(val busy: Boolean = false, val error: String? = null)

class LoginViewModel(private val container: AppContainer) : ViewModel() {
    private val mutableState = MutableStateFlow(LoginUiState())
    val state = mutableState.asStateFlow()

    fun login(email: String, password: String) = run { container.session.login(email, password) }

    fun loginWithToken(token: String) = run { container.session.loginWithToken(token) }

    private fun run(action: suspend () -> Unit) {
        if (mutableState.value.busy) return
        mutableState.value = LoginUiState(busy = true)
        viewModelScope.launch {
            mutableState.value = try {
                action()
                LoginUiState()
            } catch (error: Exception) {
                LoginUiState(error = error.userMessage())
            }
        }
    }
}

data class PlantUiState<Q, T>(
    val query: Q,
    val plants: List<Plant> = emptyList(),
    val plant: Plant? = null,
    val data: Synced<T>? = null,
    val loading: Boolean = true,
    val error: String? = null
)

/** Loads [T] for the shared selected plant, and reloads when the plant or the query changes. */
abstract class PlantViewModel<Q, T>(protected val container: AppContainer, initial: Q) : ViewModel() {
    private val mutableState = MutableStateFlow(PlantUiState<Q, T>(initial))
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { container.selectedPlantId.collect { reload(keepData = false) } }
    }

    protected abstract suspend fun fetch(plant: Plant, query: Q): Synced<T>

    protected open fun queryForPlant(query: Q, plant: Plant): Q = query

    fun selectPlant(plant: Plant) {
        container.selectedPlantId.value = plant.id
    }

    fun refresh() = reload(keepData = true)

    protected fun setQuery(query: Q) {
        mutableState.update { it.copy(query = query) }
        reload(keepData = false)
    }

    private fun reload(keepData: Boolean) {
        job?.cancel()
        mutableState.update { it.copy(loading = true, error = null, data = if (keepData) it.data else null) }
        job = viewModelScope.launch {
            try {
                val plants = container.repository.plants().value
                val plant = plants.firstOrNull { it.id == container.selectedPlantId.value } ?: plants.firstOrNull()
                mutableState.update {
                    it.copy(
                        plants = plants,
                        plant = plant,
                        query = if (plant != null) queryForPlant(it.query, plant) else it.query
                    )
                }
                val data = plant?.let { fetch(it, mutableState.value.query) }
                mutableState.update { it.copy(data = data, loading = false) }
            } catch (error: Exception) {
                val message = error.userMessage()
                mutableState.update { it.copy(loading = false, error = message) }
            }
        }
    }
}

data class DashboardQuery(val period: Period = Period(PeriodKind.MONTH), val sectionId: String? = null)

class DashboardViewModel(container: AppContainer) :
    PlantViewModel<DashboardQuery, Summary>(container, DashboardQuery()) {

    override suspend fun fetch(plant: Plant, query: DashboardQuery): Synced<Summary> {
        val (from, to) = query.period.range(LocalDate.now())
        return container.repository.summary(plant.id, query.sectionId, from, to, query.period.granularity)
    }

    override fun queryForPlant(query: DashboardQuery, plant: Plant): DashboardQuery =
        if (plant.sections.any { it.id == query.sectionId }) query else query.copy(sectionId = null)

    fun setPeriod(period: Period) = setQuery(state.value.query.copy(period = period))

    fun setSection(sectionId: String?) = setQuery(state.value.query.copy(sectionId = sectionId))
}

class ReportViewModel(container: AppContainer) :
    PlantViewModel<Int, Reconciliation>(container, LocalDate.now().year) {

    override suspend fun fetch(plant: Plant, query: Int) = container.repository.reconciliation(plant.id, query)

    fun setYear(year: Int) = setQuery(year)
}

class AlertsViewModel(container: AppContainer) :
    PlantViewModel<AnomalyFilter, List<Anomaly>>(container, AnomalyFilter.OPEN) {

    override suspend fun fetch(plant: Plant, query: AnomalyFilter) =
        container.repository.anomalies(plant.id, query)

    fun setFilter(filter: AnomalyFilter) = setQuery(filter)
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings = container.settings.settings

    fun setSyncHours(hours: Int) = viewModelScope.launch { container.settings.setSyncHours(hours) }

    fun setNotifications(enabled: Boolean) =
        viewModelScope.launch { container.settings.setNotifications(enabled) }

    fun switchServer(profile: ServerProfile) = viewModelScope.launch { container.switchServer(profile) }

    fun clearCache(onDone: () -> Unit) = viewModelScope.launch {
        container.repository.clearCache()
        onDone()
    }

    fun logout() = viewModelScope.launch { container.session.logout() }
}
