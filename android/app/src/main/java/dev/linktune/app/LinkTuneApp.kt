package dev.linktune.app

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.linktune.app.data.PreferencesStore
import dev.linktune.app.data.StatsTracker
import dev.linktune.app.engine.FilterListManager
import dev.linktune.app.engine.RuleEngine
import dev.linktune.app.service.FilterUpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.Deferred
import java.util.concurrent.TimeUnit

class LinkTuneApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var prefs: PreferencesStore
        private set
    lateinit var ruleEngine: RuleEngine
        private set
    lateinit var filterManager: FilterListManager
        private set
    lateinit var initialRules: Deferred<Unit>
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = PreferencesStore(this)
        StatsTracker.init(prefs)
        ruleEngine = RuleEngine()
        filterManager = FilterListManager(this, prefs, ruleEngine)
        filterManager.applyUserRules()
        initialRules = appScope.async { filterManager.loadCachedAndBundled() }
        // WorkManager runs the first eligible sync immediately, then once per day.
        schedulePeriodicFilterUpdates()
    }

    private fun schedulePeriodicFilterUpdates() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<FilterUpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "lt_filter_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
