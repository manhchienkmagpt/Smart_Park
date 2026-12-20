package vn.atbm.park

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import vn.atbm.park.core.designsystem.theme.ParkTheme
import vn.atbm.park.ui.ParkApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val pendingConnectLink = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captureConnectIntent(intent)
        enableEdgeToEdge()
        setContent {
            val deepLink by pendingConnectLink.collectAsStateWithLifecycle()
            ParkTheme {
                ParkApp(
                    pendingConnectLink = deepLink,
                    onConsumeConnectLink = { pendingConnectLink.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureConnectIntent(intent)
    }

    private fun captureConnectIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW &&
            data.scheme.equals("smartpark", ignoreCase = true) &&
            data.host.equals("connect", ignoreCase = true)
        ) {
            pendingConnectLink.value = data.toString()
        }
    }
}
