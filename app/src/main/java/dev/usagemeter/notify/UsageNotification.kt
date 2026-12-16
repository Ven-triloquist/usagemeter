package dev.usagemeter.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.usagemeter.AppLog
import dev.usagemeter.MainActivity
import dev.usagemeter.R
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.AppPrefs
import dev.usagemeter.data.UsageFormat
import dev.usagemeter.data.UsageStore
import java.time.Instant
import kotlin.math.roundToInt

/**
 * The optional, silent notification that always shows the latest numbers. It's re-posted on
 * every refresh, so if Android lets you swipe it away it comes back at the next refresh.
 * No foreground service is needed for that: a service would keep the app running all the
 * time just to hold a notification that the background job updates anyway.
 */
object UsageNotification {
    private const val CHANNEL = "usage"
    private const val ID = 1
    private const val CHANNEL_UPDATES = "updates"
    private const val UPDATE_ID = 2
    private const val CHANNEL_PROGRESS = "update-progress"

    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_usage), NotificationManager.IMPORTANCE_LOW)
        channel.description = ctx.getString(R.string.channel_usage_desc)
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, ctx.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT)
        )
        // Quiet channel for the download progress, so a running update never makes a sound.
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, ctx.getString(R.string.channel_update_progress), NotificationManager.IMPORTANCE_LOW)
        )
    }

    /** The notification manager, or null when UsageMeter may not post notifications. */
    private fun poster(ctx: Context): NotificationManager? {
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return null
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return null
        return if (nm.areNotificationsEnabled()) nm else null
    }

    private fun openUpdates(ctx: Context) = PendingIntent.getActivity(
        ctx, UPDATE_ID,
        Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_UPDATES, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** "UsageMeter X is available": tapping it opens Settings → Updates. False if notifications are blocked. */
    fun updateAvailable(ctx: Context, version: String): Boolean {
        val nm = poster(ctx) ?: return false
        val n = Notification.Builder(ctx, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_meter)
            .setContentTitle(ctx.getString(R.string.update_dialog_title))
            .setContentText(ctx.getString(R.string.update_banner, version))
            .setContentIntent(openUpdates(ctx))
            .setAutoCancel(true)
            .build()
        nm.notify(UPDATE_ID, n)
        return true
    }

    /** Silent progress while an update downloads, so it's fine to leave the app meanwhile. */
    fun updateProgress(ctx: Context, version: String, percent: Int) {
        val nm = poster(ctx) ?: return
        val n = Notification.Builder(ctx, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_meter)
            .setContentTitle(ctx.getString(R.string.downloading_update, version, percent))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openUpdates(ctx))
            .build()
        nm.notify(UPDATE_ID, n)
    }

    /** "Tap to install": carries Android's install prompt when the download finished in the background. */
    fun updateReady(ctx: Context, version: String, confirm: Intent): Boolean {
        val nm = poster(ctx) ?: return false
        val tap = PendingIntent.getActivity(ctx, UPDATE_ID + 1, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(ctx, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_meter)
            .setContentTitle(ctx.getString(R.string.update_ready_title))
            .setContentText(ctx.getString(R.string.update_ready_text, version))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        nm.notify(UPDATE_ID, n)
        return true
    }

    fun cancelUpdate(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_ID)
    }

    enum class Status { OFF, SHOWING, NO_PERMISSION, BLOCKED }

    fun status(ctx: Context): Status {
        if (!AppPrefs.notify.value) return Status.OFF
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Status.NO_PERMISSION
        }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return Status.BLOCKED
        val channel = nm.getNotificationChannel(CHANNEL)
        if (!nm.areNotificationsEnabled() || channel?.importance == NotificationManager.IMPORTANCE_NONE) return Status.BLOCKED
        return Status.SHOWING
    }

    fun update(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!AppPrefs.notify.value || !AuthStore.isSignedIn()) {
            nm.cancel(ID)
            return
        }
        val status = status(ctx)
        if (status != Status.SHOWING) {
            AppLog.add("Notification not shown: $status")
            return
        }
        val state = UsageStore.state.value
        val snap = state.snapshot
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_meter)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
            .setShowWhen(false)

        if (snap == null) {
            b.setContentTitle(ctx.getString(R.string.notif_waiting))
        } else {
            val session = snap.session
            val week = snap.week
            val sessionPct = session?.let { UsageFormat.percent(it.percent) } ?: "–"
            val weekPct = week?.let { UsageFormat.percent(it.percent) } ?: "–"
            b.setContentTitle(ctx.getString(R.string.notif_title, sessionPct, weekPct))

            val sessionLine = session?.resetsAt?.let { ctx.getString(R.string.notif_session_resets, UsageFormat.clock(ctx, it)) }
                ?: ctx.getString(R.string.no_active_session)
            val weekLine = week?.resetsAt?.let { ctx.getString(R.string.notif_week_resets, UsageFormat.clock(ctx, it)) }
            b.setContentText(listOfNotNull(sessionLine, weekLine).joinToString(" · "))
            b.setProgress(100, (session?.percent ?: 0.0).roundToInt().coerceIn(0, 100), false)

            val resetsAt = session?.resetsAt
            if (resetsAt != null && resetsAt.isAfter(Instant.now())) {
                // Live countdown to the session reset in the notification header.
                b.setWhen(resetsAt.toEpochMilli()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            }
        }
        val updated = if (state.error != null && state.errorAt > state.fetchedAt) {
            ctx.getString(R.string.notif_refresh_failed, UsageFormat.time(ctx, state.errorAt))
        } else if (state.fetchedAt > 0) {
            ctx.getString(R.string.updated_at, UsageFormat.time(ctx, state.fetchedAt))
        } else null
        if (updated != null) b.setSubText(updated)

        nm.notify(ID, b.build())
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }
}
