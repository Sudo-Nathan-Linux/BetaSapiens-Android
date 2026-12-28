package uk.nathanwhite.betasapiens

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.luminance
import androidx.core.util.Consumer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.nathanwhite.betasapiens.notifications.BetaLocalNotifications
import uk.nathanwhite.betasapiens.ui.BetaAppViewModel
import uk.nathanwhite.betasapiens.ui.BetaSapiensApp
import uk.nathanwhite.betasapiens.ui.theme.BetaSapiensTheme

class MainActivity : ComponentActivity() {
    private val appViewModel: BetaAppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity gets its old intent back: only a fresh launch may change the tab.
        if (savedInstanceState == null) openFromNotification(intent)
        addOnNewIntentListener(Consumer<Intent> { openFromNotification(it) })
        setContent {
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            BetaSapiensTheme(appearance = settings.appearance) {
                // The app theme can differ from the system one: the status and navigation icons
                // must contrast with what is really drawn behind them.
                val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                LaunchedEffect(dark) {
                    val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    this@MainActivity.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                }
                BetaSapiensApp(appViewModel)
            }
        }
    }

    private fun openFromNotification(intent: Intent?) {
        intent?.getStringExtra(BetaLocalNotifications.EXTRA_STABLE_ID)?.let(appViewModel::openFromNotification)
    }
}
