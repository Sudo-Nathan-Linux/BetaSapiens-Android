package uk.nathanwhite.betasapiens

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.notifications.BetaNotificationChannels
import uk.nathanwhite.betasapiens.sync.BetaSyncScheduler

class BetaSapiensApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Notification and scheduling infrastructure must never prevent the UI from opening.
        runCatching { BetaNotificationChannels.create(this) }
        applicationScope.launch {
            runCatching {
                val settings = AppPreferencesStore(this@BetaSapiensApplication).current()
                if (settings.syncEnabled) {
                    BetaSyncScheduler.schedule(this@BetaSapiensApplication, settings.syncFrequencyHours)
                } else {
                    BetaSyncScheduler.cancel(this@BetaSapiensApplication)
                }
            }
        }
    }
}
