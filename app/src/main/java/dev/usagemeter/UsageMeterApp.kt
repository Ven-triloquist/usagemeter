package dev.usagemeter

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.AppPrefs
import dev.usagemeter.data.UsageStore
import dev.usagemeter.notify.UsageNotification
import dev.usagemeter.work.UsageWorker

class UsageMeterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AuthStore.init(this)
        AppPrefs.init(this)
        UsageStore.init(this)
        UsageNotification.createChannel(this)

        // Android doesn't deliver "phone unlocked" to receivers in the manifest, only to one
        // registered while the app's process is alive (after the app, widget or a background
        // run started it). The 15-minute minimum of the background job is why this exists.
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = onUnlock()
            },
            IntentFilter(Intent.ACTION_USER_PRESENT),
            Context.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun onUnlock() {
        if (!AppPrefs.unlockRefresh.value || !AuthStore.isSignedIn()) return
        val since = System.currentTimeMillis() - UsageStore.state.value.lastAttemptAt
        if (since < UNLOCK_GAP_MS) return
        AppLog.add("Phone unlocked, refreshing")
        UsageWorker.refreshExpedited(this, "unlock")
    }

    private companion object {
        /** No more than one unlock refresh per 5 minutes. */
        const val UNLOCK_GAP_MS = 5 * 60 * 1000L
    }
}
