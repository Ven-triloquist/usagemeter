package dev.usagemeter

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import dev.usagemeter.notify.UsageNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from the public GitHub releases. One tap on "Update now" ([start]) does it all:
 * download the APK into the app's cache (in the background, with a progress notification), hand it
 * to Android's installer, and delete the file as soon as the installer has its own copy. Nothing
 * is left in Downloads. Android refuses an APK signed with another key, and this class checks that too.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/Ven-triloquist/usagemeter/releases/latest"
    const val RELEASES = "https://github.com/Ven-triloquist/usagemeter/releases/latest"
    private const val CHECK_GAP_MS = 12 * 3600_000L

    data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val percent: Int) : State
        data object Installing : State
        data class Failed(val message: String) : State
    }

    /** What the Settings screen, the home banner and the pop-up show. */
    val state = mutableStateOf<State>(State.Idle)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastRelease: Release? = null

    /** True while MainActivity is on screen: only then may the app open Android's install prompt itself. */
    @Volatile var foreground = false

    /** An update that waits for "Allow from this source"; it continues when the app is back in front. */
    private var waitingForPermission: Release? = null

    /** Android's install prompt, kept when it arrived while the app was in the background. */
    private var pendingConfirm: Intent? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)

    fun installed(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** True if [remote] (e.g. "0.5.0") is higher than [local] ("0.4.0"). */
    fun newer(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Asks GitHub for the latest release. [quiet]: background check, keeps errors out of sight. */
    fun check(ctx: Context, quiet: Boolean = false) {
        val app = ctx.applicationContext
        if (state.value is State.Downloading || state.value is State.Installing || state.value is State.Checking) return
        if (!quiet) state.value = State.Checking
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { fetchLatest() } }
            prefs(app).edit().putLong("checkedAt", System.currentTimeMillis()).apply()
            val rel = result.getOrNull()
            state.value = when {
                rel == null -> {
                    AppLog.add("Update check failed: ${result.exceptionOrNull()?.message}")
                    if (quiet) State.Idle else State.Failed(result.exceptionOrNull()?.message ?: "?")
                }
                newer(rel.version, installed(app)) -> {
                    lastRelease = rel
                    keep(app, rel)
                    AppLog.add("Update available: ${rel.version} (installed ${installed(app)})")
                    State.Available(rel)
                }
                else -> {
                    keep(app, null)
                    if (quiet) State.Idle else State.UpToDate
                }
            }
        }
    }

    /** On app start: restore a found update and check GitHub at most every 12 hours. */
    fun checkNowAndThen(ctx: Context) {
        restore(ctx)
        if (System.currentTimeMillis() - prefs(ctx).getLong("checkedAt", 0) > CHECK_GAP_MS) check(ctx, quiet = true)
    }

    /** Keeps the found release, so a restarted app still knows an update is waiting (null = forget). */
    private fun keep(ctx: Context, rel: Release?) {
        val e = prefs(ctx).edit()
        if (rel == null) {
            e.remove("release")
        } else {
            e.putString(
                "release",
                JSONObject().put("version", rel.version).put("notes", rel.notes)
                    .put("apkUrl", rel.apkUrl).put("size", rel.size).toString(),
            )
        }
        e.apply()
    }

    private fun restore(ctx: Context) {
        if (state.value !is State.Idle) return
        val o = prefs(ctx).getString("release", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        val rel = Release(o.optString("version"), o.optString("notes"), o.optString("apkUrl"), o.optLong("size"))
        if (newer(rel.version, installed(ctx))) {
            lastRelease = rel
            state.value = State.Available(rel)
        } else {
            keep(ctx, null) // installed by now
        }
    }

    /** The pop-up showed this version; the background check then doesn't notify for it as well. */
    fun popupShown(ctx: Context, version: String) {
        if (prefs(ctx).getString("popupVersion", null) == version) return
        prefs(ctx).edit().putString("popupVersion", version).apply()
        AppLog.add("Update $version shown as pop-up")
    }

    /** Version for which "Later" was tapped in the pop-up; it stays quiet until a newer one. */
    fun dismissedVersion(ctx: Context): String? = prefs(ctx).getString("dismissedVersion", null)

    fun dismiss(ctx: Context, version: String) {
        prefs(ctx).edit().putString("dismissedVersion", version).apply()
        AppLog.add("Update $version: Later chosen")
    }

    /**
     * From the background refresh job, at most every 12 hours: one notification per new version,
     * so Ven hears about it without opening the app.
     */
    suspend fun backgroundCheck(ctx: Context) {
        val app = ctx.applicationContext
        val p = prefs(app)
        if (System.currentTimeMillis() - p.getLong("checkedAt", 0) < CHECK_GAP_MS) return
        p.edit().putLong("checkedAt", System.currentTimeMillis()).apply()
        val rel = runCatching { withContext(Dispatchers.IO) { fetchLatest() } }
            .onFailure { AppLog.add("Background update check failed: ${it.message}") }
            .getOrNull() ?: return
        if (!newer(rel.version, installed(app))) {
            keep(app, null)
            return
        }
        keep(app, rel)
        withContext(Dispatchers.Main) {
            lastRelease = rel
            val s = state.value
            if (s is State.Idle || s is State.UpToDate || s is State.Failed) state.value = State.Available(rel)
        }
        when (rel.version) {
            p.getString("notifiedVersion", null) -> AppLog.add("Update ${rel.version}: already notified")
            p.getString("popupVersion", null) -> AppLog.add("Update ${rel.version}: already shown as pop-up, no notification")
            p.getString("dismissedVersion", null) -> AppLog.add("Update ${rel.version}: Later chosen, no notification")
            else -> {
                val shown = UsageNotification.updateAvailable(app, rel.version)
                p.edit().putString("notifiedVersion", rel.version).apply()
                AppLog.add("Update ${rel.version} found in the background; notification ${if (shown) "shown" else "NOT shown (blocked)"}")
            }
        }
    }

    private fun fetchLatest(): Release {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "UsageMeter-app")
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
        try {
            if (c.responseCode != 200) throw Exception("GitHub answered ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val arr = o.getJSONArray("assets")
            val apk = (0 until arr.length()).map { arr.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: throw Exception("no APK in the latest release")
            return Release(
                version = o.getString("tag_name").removePrefix("v"),
                notes = o.optString("body"),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
            )
        } finally {
            c.disconnect()
        }
    }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "updates")

    /** Removes downloaded APKs (after an install, a cancel or a failure). */
    fun cleanup(ctx: Context) {
        dir(ctx).deleteRecursively()
    }

    /**
     * What every "Update now" button calls. Downloads and installs straight away; if Android first
     * needs "Allow from this source", opens that screen and carries on by itself afterwards.
     */
    fun start(ctx: Context, rel: Release) {
        val s = state.value
        if (s is State.Downloading || s is State.Installing) return
        if (ctx.packageManager.canRequestPackageInstalls()) {
            update(ctx, rel)
        } else {
            waitingForPermission = rel
            AppLog.add("Update ${rel.version}: asking for the install permission first")
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** From MainActivity.onResume: continue an update that waited for the permission or the prompt. */
    fun onAppVisible(ctx: Context) {
        foreground = true
        waitingForPermission?.let { rel ->
            waitingForPermission = null
            if (ctx.packageManager.canRequestPackageInstalls()) {
                AppLog.add("Install permission given; update ${rel.version} continues")
                update(ctx, rel)
            } else {
                AppLog.add("Install permission not given; update waits")
            }
        }
        pendingConfirm?.let { confirm ->
            pendingConfirm = null
            UsageNotification.cancelUpdate(ctx)
            runCatching { ctx.startActivity(confirm) }
                .onFailure { AppLog.add("Install prompt didn’t open: ${it.message}") }
        }
    }

    /** Downloads the release and starts the install. Android may ask you to confirm. */
    private fun update(ctx: Context, rel: Release) {
        val app = ctx.applicationContext
        lastRelease = rel
        state.value = State.Downloading(rel, 0)
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { download(app, rel) }
                verify(app, file)
                state.value = State.Installing
                // Progress notice off before the installer answers, so its "Tap to install" stays.
                UsageNotification.cancelUpdate(app)
                AppLog.add("Update ${rel.version} downloaded (${file.length() / 1024} KB); starting install")
                withContext(Dispatchers.IO) { install(app, file) }
                // The installer copied the APK into its own session, so ours can go right away.
                cleanup(app)
                AppLog.add("Downloaded APK deleted")
            } catch (e: Exception) {
                AppLog.add("Update failed: ${e.message}")
                cleanup(app)
                UsageNotification.cancelUpdate(app)
                state.value = State.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun download(ctx: Context, rel: Release): File {
        cleanup(ctx)
        val d = dir(ctx).apply { mkdirs() }
        val file = File(d, "UsageMeter-${rel.version}.apk")
        val c = URL(rel.apkUrl).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "UsageMeter-app")
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw Exception("download failed: ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.size
            var done = 0L
            var shown = -1
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != shown) {
                            shown = pct
                            withContext(Dispatchers.Main) { state.value = State.Downloading(rel, pct) }
                            if (pct % 5 == 0) UsageNotification.updateProgress(ctx, rel.version, pct)
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return file
    }

    /** Same app, higher version, signed with the same key as the installed app. */
    private fun verify(ctx: Context, file: File) {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw Exception("the download is not a valid app")
        if (info.packageName != ctx.packageName) throw Exception("the download is another app (${info.packageName})")
        val mine = pm.getPackageInfo(ctx.packageName, 0).longVersionCode
        if (info.longVersionCode <= mine) throw Exception("the download is not newer than this version")
        val certs = info.signingInfo?.apkContentsSigners ?: throw Exception("the download is not signed")
        if (certs.none { pm.hasSigningCertificate(ctx.packageName, it.toByteArray(), PackageManager.CERT_INPUT_RAW_X509) }) {
            throw Exception("the download is signed with another key")
        }
    }

    private fun install(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(file.length())
            // After the first update through the app, Android may skip the confirmation screen.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, UpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pi.intentSender)
        }
    }

    /** The install ended one way or another: no file, no prompt, no notification left behind. */
    private fun done(ctx: Context) {
        cleanup(ctx)
        pendingConfirm = null
        UsageNotification.cancelUpdate(ctx)
    }

    internal fun onResult(ctx: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android's own "Do you want to update this app?" screen. Android only lets the app
                // open it while the app is on screen; otherwise a "Tap to install" notification
                // carries it, and it also opens as soon as the app comes back to the front.
                val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opened = foreground && runCatching { ctx.startActivity(confirm) }.isSuccess
                if (opened) {
                    AppLog.add("Install prompt opened")
                } else {
                    pendingConfirm = confirm
                    val shown = UsageNotification.updateReady(ctx, lastRelease?.version ?: "", confirm)
                    AppLog.add("Install prompt waits for the app; notification ${if (shown) "shown" else "NOT shown (blocked)"}")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                AppLog.add("Update installed")
                done(ctx)
                state.value = State.Idle
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                AppLog.add("Update cancelled")
                done(ctx)
                state.value = lastRelease?.let { State.Available(it) } ?: State.Idle
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                AppLog.add("Update failed: $msg")
                done(ctx)
                state.value = State.Failed(msg)
            }
        }
    }
}

/** Receives the installer's answer for an update started by [Updater]. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Updater.onResult(ctx, intent)
    }
}

/** After an update is installed: delete the downloaded APK and re-plan the background job. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Updater.cleanup(ctx)
        UsageNotification.cancelUpdate(ctx)
        AppLog.add("App updated to ${Updater.installed(ctx)}")
        if (dev.usagemeter.auth.AuthStore.isSignedIn()) dev.usagemeter.work.UsageWorker.schedule(ctx)
    }
}
