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

    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, ctx.getString(R.string.channel_usage), NotificationManager.IMPORTANCE_LOW)
        channel.description = ctx.getString(R.string.channel_usage_desc)
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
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
