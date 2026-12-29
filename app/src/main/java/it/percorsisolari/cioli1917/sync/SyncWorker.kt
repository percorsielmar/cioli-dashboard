package it.percorsisolari.cioli1917.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.percorsisolari.cioli1917.CioliApp
import it.percorsisolari.cioli1917.MainActivity
import it.percorsisolari.cioli1917.R
import it.percorsisolari.cioli1917.data.local.SeenAnomaly
import it.percorsisolari.cioli1917.data.repository.SessionState
import it.percorsisolari.cioli1917.domain.Anomaly
import it.percorsisolari.cioli1917.domain.AnomalyFilter
import it.percorsisolari.cioli1917.domain.AppError
import it.percorsisolari.cioli1917.domain.Period
import it.percorsisolari.cioli1917.domain.PeriodKind
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as CioliApp).container
        if (container.session.state.value != SessionState.SIGNED_IN) return Result.success()
        val repository = container.repository
        return try {
            val plants = repository.plants()
            if (plants.stale) return Result.retry()
            val period = Period(PeriodKind.MONTH)
            val (from, to) = period.range(LocalDate.now())
            val open = plants.value.flatMap { plant ->
                repository.summary(plant.id, null, from, to, period.granularity)
                val anomalies = repository.anomalies(plant.id, AnomalyFilter.OPEN)
                if (anomalies.stale) return Result.retry()
                anomalies.value
            }
            val seen = container.seenAnomalies.ids().toSet()
            val fresh = open.filter { it.id !in seen }
            if (fresh.isNotEmpty() && container.settings.settings.first().notifications) {
                AlertNotifier.notify(applicationContext, fresh)
            }
            container.seenAnomalies.add(fresh.map { SeenAnomaly(it.id) })
            Result.success()
        } catch (_: AppError.SessionExpired) {
            Result.success()
        } catch (_: AppError) {
            Result.retry()
        }
    }

    companion object {
        private const val NAME = "periodic-sync"

        /** [hours] null cancels the sync. */
        fun schedule(context: Context, hours: Int?) {
            val manager = WorkManager.getInstance(context)
            if (hours == null) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(hours.toLong(), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

object AlertNotifier {
    private const val CHANNEL = "anomalies"
    private const val ID = 1

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Anomalie impianto", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun notify(context: Context, anomalies: List<Anomaly>) {
        val denied = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (denied) return
        val intent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (anomalies.size == 1) anomalies[0].title else "${anomalies.size} nuove anomalie"
        val text = anomalies.joinToString("\n") { if (anomalies.size == 1) it.description else it.title }
        NotificationManagerCompat.from(context).notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_alert)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(intent)
                .setAutoCancel(true)
                .build()
        )
    }
}
