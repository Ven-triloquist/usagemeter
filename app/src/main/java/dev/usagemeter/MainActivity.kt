package dev.usagemeter

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.UsageStore
import dev.usagemeter.ui.App
import dev.usagemeter.ui.UsageMeterTheme
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** True when the update notification opened the app: show Settings → Updates, no pop-up. */
    private val openUpdates = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openUpdates.value = intent?.getBooleanExtra(EXTRA_UPDATES, false) == true
        // Re-plan the background job on every start, so an update or a cleared job heals itself.
        if (AuthStore.isSignedIn()) UsageWorker.schedule(this)
        val st = Updater.state.value
        if (st !is Updater.State.Downloading && st != Updater.State.Installing) Updater.cleanup(this)
        Updater.checkNowAndThen(this)
        setContent {
            UsageMeterTheme {
                App(openUpdates = openUpdates.value, onUpdatesOpened = { openUpdates.value = false })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_UPDATES, false)) openUpdates.value = true
    }

    override fun onPause() {
        super.onPause()
        Updater.foreground = false
    }

    override fun onResume() {
        super.onResume()
        // Continues an update that waited for "Allow from this source" or for Android's install prompt.
        Updater.onAppVisible(this)
        // Fresh numbers whenever the app comes to the front, unless they're less than a minute old.
        if (AuthStore.isSignedIn() && System.currentTimeMillis() - UsageStore.state.value.lastAttemptAt > 60_000) {
            lifecycleScope.launch { Refresher.refresh(this@MainActivity, "open") }
        }
    }

    companion object {
        const val EXTRA_UPDATES = "updates"
    }
}
