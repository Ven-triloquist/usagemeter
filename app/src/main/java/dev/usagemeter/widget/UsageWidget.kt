package dev.usagemeter.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.usagemeter.MainActivity
import dev.usagemeter.R
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.Meter
import dev.usagemeter.data.UsageFormat
import dev.usagemeter.data.UsageStore
import dev.usagemeter.ui.WidgetColors
import dev.usagemeter.ui.errorShort
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker

/** Home-screen widget: session and week with their reset times, and a refresh button. */
class UsageWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            // Read inside the composition so the widget redraws while it's on screen.
            val state by UsageStore.state.collectAsState()
            val signedIn by AuthStore.signedIn.collectAsState()
            val running by Refresher.running.collectAsState()
            WidgetContent(model(context, state, signedIn, running))
        }
    }
}

class UsageWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = UsageWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        if (AuthStore.isSignedIn()) UsageWorker.schedule(context)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Refresher.refresh(context, "widget")
    }
}

private data class MeterLine(val label: String, val value: String, val progress: Float, val caption: String)

private data class WidgetModel(
    val updated: String,
    val refreshLabel: String,
    val message: String?,
    val lines: List<MeterLine>,
)

private fun model(ctx: Context, state: UsageStore.State, signedIn: Boolean, running: Boolean): WidgetModel {
    val snap = state.snapshot
    val updated = when {
        running -> ctx.getString(R.string.refreshing)
        state.error != null && state.errorAt > state.fetchedAt ->
            ctx.getString(R.string.notif_refresh_failed, UsageFormat.time(ctx, state.errorAt))
        state.fetchedAt > 0 -> ctx.getString(R.string.updated_at, UsageFormat.time(ctx, state.fetchedAt))
        else -> ""
    }
    val message = when {
        !signedIn -> ctx.getString(R.string.widget_sign_in)
        snap == null -> state.error?.let { errorShort(ctx, it) } ?: ctx.getString(R.string.loading_usage)
        else -> null
    }
    fun line(label: Int, m: Meter?, emptyCaption: String): MeterLine = MeterLine(
        label = ctx.getString(label),
        value = m?.let { UsageFormat.percent(it.percent) } ?: "–",
        progress = ((m?.percent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f),
        caption = m?.resetsAt?.let { ctx.getString(R.string.resets_at, UsageFormat.clock(ctx, it)) } ?: emptyCaption,
    )
    val lines = if (snap == null) emptyList() else listOf(
        line(R.string.session, snap.session, ctx.getString(R.string.no_active_session)),
        line(R.string.week, snap.week, ""),
    )
    return WidgetModel(updated, ctx.getString(R.string.refresh), message, lines)
}

@Composable
private fun WidgetContent(m: WidgetModel) {
    val strong = ColorProvider(WidgetColors.text)
    val soft = ColorProvider(WidgetColors.textSoft)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(20.dp)
            .background(ImageProvider(R.drawable.widget_bg))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = m.updated,
                style = TextStyle(color = soft, fontSize = 11.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = m.refreshLabel,
                modifier = GlanceModifier.size(48.dp).padding(12.dp).clickable(actionRunCallback<RefreshAction>()),
            )
        }
        if (m.message != null) {
            Text(
                text = m.message,
                style = TextStyle(color = strong, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 3,
            )
        } else {
            m.lines.forEachIndexed { i, line ->
                if (i > 0) Spacer(GlanceModifier.height(6.dp))
                MeterView(line, strong, soft)
            }
        }
    }
}

@Composable
private fun MeterView(line: MeterLine, strong: ColorProvider, soft: ColorProvider) {
    Column(GlanceModifier.fillMaxWidth()) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = line.label,
                style = TextStyle(color = soft, fontSize = 12.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(text = line.value, style = TextStyle(color = strong, fontSize = 18.sp, fontWeight = FontWeight.Bold))
        }
        LinearProgressIndicator(
            progress = line.progress,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = strong,
            backgroundColor = ColorProvider(WidgetColors.track),
        )
        if (line.caption.isNotEmpty()) {
            Text(text = line.caption, style = TextStyle(color = soft, fontSize = 11.sp), maxLines = 1)
        }
    }
}
