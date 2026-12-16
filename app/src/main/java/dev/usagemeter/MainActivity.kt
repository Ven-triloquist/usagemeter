package dev.usagemeter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.UsageStore
import dev.usagemeter.ui.App
import dev.usagemeter.ui.UsageMeterTheme
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Re-plan the background job on every start, so an update or a cleared job heals itself.
        if (AuthStore.isSignedIn()) UsageWorker.schedule(this)
        setContent {
            UsageMeterTheme {
                App()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Fresh numbers whenever the app comes to the front, unless they're less than a minute old.
        if (AuthStore.isSignedIn() && System.currentTimeMillis() - UsageStore.state.value.lastAttemptAt > 60_000) {
            lifecycleScope.launch { Refresher.refresh(this@MainActivity, "open") }
        }
    }
}
