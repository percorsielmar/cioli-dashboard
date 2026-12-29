package it.percorsisolari.cioli1917

import android.app.Application
import it.percorsisolari.cioli1917.data.repository.SessionState
import it.percorsisolari.cioli1917.sync.AlertNotifier
import it.percorsisolari.cioli1917.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class CioliApp : Application() {
    lateinit var container: AppContainer

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlertNotifier.createChannel(this)
        scope.launch {
            combine(container.session.state, container.settings.settings) { session, settings ->
                settings.syncHours.takeIf { session == SessionState.SIGNED_IN }
            }.distinctUntilChanged().collect { SyncWorker.schedule(this@CioliApp, it) }
        }
    }
}
