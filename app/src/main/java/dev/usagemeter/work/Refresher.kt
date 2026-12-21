package dev.usagemeter.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.glance.appwidget.updateAll
import dev.usagemeter.AppLog
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.OrgParser
import dev.usagemeter.data.RefreshError
import dev.usagemeter.data.UsageFormat
import dev.usagemeter.data.UsageParser
import dev.usagemeter.data.UsageStore
import dev.usagemeter.net.ClaudeClient
import dev.usagemeter.net.HttpResult
import dev.usagemeter.net.NotSignedInException
import dev.usagemeter.net.WebFetch
import dev.usagemeter.notify.UsageNotification
import dev.usagemeter.widget.UsageWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * The one place that talks to claude.ai. Every trigger (app open, pull down, widget button,
 * unlock, the background job) comes through here, one refresh at a time; afterwards the widget
 * and the notification are redrawn from [UsageStore].
 */
object Refresher {
    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    suspend fun refresh(ctx: Context, trigger: String): RefreshError? {
        val app = ctx.applicationContext
        if (!mutex.tryLock()) {
            // Another refresh is already busy: wait for it and use its result.
            mutex.withLock { }
            return UsageStore.state.value.error
        }
        try {
            _running.value = true
            return refreshLocked(app, trigger)
        } finally {
            _running.value = false
            mutex.unlock()
        }
    }

    private suspend fun refreshLocked(ctx: Context, trigger: String): RefreshError? {
        UsageStore.markAttempt(trigger)
        if (!AuthStore.isSignedIn()) {
            AppLog.add("Refresh ($trigger) skipped: not signed in")
            publish(ctx)
            return RefreshError.SIGNED_OUT
        }
        AppLog.add("Refresh ($trigger) · ${conditions(ctx)}")
        val error = try {
            fetch(ctx, retried = false)
        } catch (e: NotSignedInException) {
            RefreshError.SIGNED_OUT
        } catch (e: IOException) {
            AppLog.add("Network error: ${e.javaClass.simpleName} ${e.message}")
            RefreshError.NETWORK
        } catch (e: Exception) {
            AppLog.add("Couldn't read the answer: ${e.javaClass.simpleName} ${e.message}")
            RefreshError.FORMAT
        }
        if (error != null) {
            AppLog.add("Refresh failed: $error")
            UsageStore.saveError(error)
        }
        publish(ctx)
        return error
    }

    private suspend fun fetch(ctx: Context, retried: Boolean): RefreshError? {
        var org = UsageStore.state.value.orgUuid
        if (org == null) {
            loadOrgs(ctx)?.let { return it }
            org = UsageStore.state.value.orgUuid ?: return RefreshError.NO_ORG
        }
        val r = get(ctx, "/api/organizations/$org/usage")
        AppLog.add("Usage: HTTP ${r.code} in ${r.millis} ms")
        val err = classify(r)
        if (err != null) {
            AppLog.add("Usage answer: ${oneLine(r.body, 300)}")
            if (!retried && (err == RefreshError.NO_ORG || err == RefreshError.SIGNED_OUT)) {
                AppLog.add("Looking up the account again")
                UsageStore.forgetOrg()
                return fetch(ctx, retried = true)
            }
            return err
        }
        AppLog.add("Usage body: ${oneLine(r.body, 1500)}")
        val snap = UsageParser.parse(r.body)
        if (snap.session == null && snap.week == null) {
            AppLog.add("No session or week meter in the answer")
            return RefreshError.FORMAT
        }
        UsageStore.saveSuccess(r.body, snap)
        AppLog.add(
            "Parsed: session ${snap.session?.let { UsageFormat.percent(it.percent) + " until " + it.resetsAt } ?: "none"}, " +
                "week ${snap.week?.let { UsageFormat.percent(it.percent) + " until " + it.resetsAt } ?: "none"}, " +
                "${snap.others.size} other meters, ${snap.breakdown.size} breakdown rows"
        )
        return null
    }

    private suspend fun loadOrgs(ctx: Context): RefreshError? {
        val r = get(ctx, "/api/organizations")
        AppLog.add("Accounts: HTTP ${r.code} in ${r.millis} ms")
        classify(r)?.let {
            AppLog.add("Accounts answer: ${oneLine(r.body, 300)}")
            return if (it == RefreshError.NO_ORG) RefreshError.SERVER else it
        }
        val orgs = OrgParser.parse(r.body)
        val previous = UsageStore.state.value.orgUuid
        val chosen = orgs.firstOrNull { it.uuid == previous } ?: OrgParser.pick(orgs)
        AppLog.add(
            "Accounts: ${orgs.size} found, using ${chosen?.uuid?.take(8) ?: "none"} " +
                "[${chosen?.capabilities?.joinToString(",") ?: ""}]"
        )
        UsageStore.saveOrgs(orgs, chosen)
        return if (chosen == null) RefreshError.NO_ORG else null
    }

    /** Plain request first; if Cloudflare's check page answers, the same request through a browser. */
    private suspend fun get(ctx: Context, path: String): HttpResult {
        val r = ClaudeClient.get(path)
        if (!r.looksLikeChallenge) return r
        AppLog.add("Cloudflare check page (HTTP ${r.code}); trying through the browser")
        val w = runCatching { WebFetch.get(ctx, path) }
            .onFailure { AppLog.add("Browser failed: ${it.javaClass.simpleName} ${it.message}") }
            .getOrNull()
        AppLog.add(if (w != null) "Browser got through in ${w.millis} ms" else "Browser didn't get through either")
        return w ?: r
    }

    private fun classify(r: HttpResult): RefreshError? = when {
        r.looksLikeChallenge -> RefreshError.BLOCKED
        r.ok -> null
        r.code == 429 -> RefreshError.RATE_LIMITED
        r.code == 401 || r.code == 403 -> RefreshError.SIGNED_OUT
        r.code in 300..399 -> RefreshError.SIGNED_OUT
        r.code == 404 -> RefreshError.NO_ORG
        else -> RefreshError.SERVER
    }

    /** Redraws the widget and the notification from the stored state. */
    suspend fun publish(ctx: Context) {
        runCatching { UsageWidget().updateAll(ctx) }
            .onFailure { AppLog.add("Widget update failed: ${it.message}") }
        UsageNotification.update(ctx)
    }

    private fun oneLine(s: String, max: Int) = s.replace('\n', ' ').replace('\r', ' ').take(max)

    /** Network, battery saver, Doze and data saver: what usually explains a late or failed run. */
    private fun conditions(ctx: Context): String {
        val parts = mutableListOf<String>()
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        parts += when {
            caps == null -> "no network"
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "network ok"
            else -> "network not validated"
        }
        if (cm?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) parts += "data saver"
        val pm = ctx.getSystemService(PowerManager::class.java)
        if (pm?.isPowerSaveMode == true) parts += "battery saver"
        if (pm?.isDeviceIdleMode == true) parts += "doze"
        return parts.joinToString(", ")
    }
}
