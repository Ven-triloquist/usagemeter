package dev.usagemeter.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import dev.usagemeter.Updater
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.usagemeter.R
import dev.usagemeter.data.AppPrefs
import dev.usagemeter.data.Meter
import dev.usagemeter.data.Share
import dev.usagemeter.data.UsageFormat
import dev.usagemeter.data.UsageStore
import dev.usagemeter.notify.UsageNotification
import dev.usagemeter.work.Refresher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onSettings: () -> Unit, onSignIn: () -> Unit) {
    val ctx = LocalContext.current
    val state by UsageStore.state.collectAsState()
    val running by Refresher.running.collectAsState()
    val interval by AppPrefs.interval.collectAsState()
    val notify by AppPrefs.notify.collectAsState()
    val scope = rememberCoroutineScope()
    val refresh: () -> Unit = { scope.launch { Refresher.refresh(ctx, "button") } }

    // "Resets in 2h 14m" keeps counting down while the screen is open.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Instant.now()
        }
    }

    val snap = state.snapshot
    val lastFailed = state.error != null && state.errorAt >= state.fetchedAt
    val notifStatus = remember(notify, state.fetchedAt, state.errorAt) { UsageNotification.status(ctx) }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    val update = Updater.state.value
    val listState = rememberLazyListState()
    // Once the hero scrolls away, a strip behind the status bar keeps the clock and icons readable.
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24 }
    }
    val scrim by animateColorAsState(
        if (scrolled) MaterialTheme.colorScheme.background else Color.Transparent,
        label = "scrim",
    )

    PullToRefreshBox(
        isRefreshing = running && snap != null,
        onRefresh = { scope.launch { Refresher.refresh(ctx, "pull") } },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = bottom)) {
            item(key = "hero") {
                Hero(
                    session = snap?.session,
                    hasData = snap != null,
                    now = now,
                    running = running,
                    onRefresh = refresh,
                    onSettings = onSettings,
                )
            }

            // One banner at a time, the most important first. An update that's under way comes
            // first, because Ven just tapped Update now and wants to see it moving.
            val error = state.error
            if (update is Updater.State.Downloading || update is Updater.State.Installing) {
                item(key = "update-progress") {
                    Banner(
                        text = if (update is Updater.State.Downloading) {
                            stringResource(R.string.downloading_update, update.release.version, update.percent)
                        } else {
                            stringResource(R.string.installing_update)
                        },
                        action = null,
                        onAction = {},
                        problem = false,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            } else if (snap != null && lastFailed && error != null) {
                item(key = "error-banner") {
                    Banner(
                        text = errorShort(ctx, error),
                        action = stringResource(if (needsSignIn(error)) R.string.sign_in_again else R.string.try_again),
                        onAction = if (needsSignIn(error)) onSignIn else refresh,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            } else if (update is Updater.State.Available) {
                item(key = "update-banner") {
                    Banner(
                        text = stringResource(R.string.update_banner, update.release.version),
                        action = stringResource(R.string.update_now),
                        onAction = { Updater.start(ctx, update.release) },
                        problem = false,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            } else if (update is Updater.State.Failed) {
                item(key = "update-failed") {
                    Banner(
                        text = stringResource(R.string.update_failed, update.message),
                        action = stringResource(R.string.try_again),
                        onAction = { Updater.check(ctx) },
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            } else if (notifStatus == UsageNotification.Status.BLOCKED || notifStatus == UsageNotification.Status.NO_PERMISSION) {
                item(key = "notif-banner") {
                    Banner(
                        text = stringResource(R.string.notif_blocked_banner),
                        action = stringResource(R.string.fix),
                        onAction = { openNotificationSettings(ctx) },
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                    )
                }
            }

            when {
                snap != null -> {
                    item(key = "week-header") { SectionHeader(stringResource(R.string.this_week)) }
                    item(key = "week") {
                        val week = snap.week
                        if (week != null) {
                            MeterBlock(meter = week, label = null, now = now, big = true)
                        } else {
                            Text(
                                stringResource(R.string.no_week_meter),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                    if (snap.others.isNotEmpty()) {
                        item(key = "others-header") { SectionHeader(stringResource(R.string.other_limits)) }
                        items(snap.others, key = { "meter-" + it.key }) { m ->
                            MeterBlock(
                                meter = m,
                                label = meterLabel(ctx, m.key),
                                now = now,
                                big = false,
                                note = if (isKnownMeter(m.key)) null else stringResource(R.string.meter_code_name, m.key),
                            )
                        }
                    }
                    if (snap.breakdown.isNotEmpty()) {
                        item(key = "breakdown-header") { SectionHeader(stringResource(R.string.where_week_went)) }
                        item(key = "breakdown") { Breakdown(snap.breakdown) }
                    }
                    item(key = "footer") {
                        Text(
                            text = footerText(ctx, state.fetchedAt, interval),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                        )
                    }
                }
                error != null && !running -> item(key = "error") {
                    ErrorState(
                        title = errorShort(ctx, error),
                        body = errorLong(ctx, error),
                        action = stringResource(if (needsSignIn(error)) R.string.sign_in_again else R.string.try_again),
                        onAction = if (needsSignIn(error)) onSignIn else refresh,
                    )
                }
                else -> item(key = "skeleton") { WeekSkeleton() }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .drawBehind { drawRect(scrim) }
        )
    }
}

// ---------- Hero: the session ring (signature element) ----------

@Composable
private fun Hero(
    session: Meter?,
    hasData: Boolean,
    now: Instant,
    running: Boolean,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
) {
    val ctx = LocalContext.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .background(Gradients.header)
    ) {
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = OnHero.text,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRefresh, enabled = !running) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh), tint = OnHero.text)
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings), tint = OnHero.text)
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Ring(percent = if (hasData) (session?.percent ?: 0.0).toFloat() else null)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.current_session),
                    style = MaterialTheme.typography.titleMedium,
                    color = OnHero.text,
                )
                val resetsAt = session?.resetsAt
                val sub = when {
                    !hasData -> stringResource(R.string.loading_usage)
                    resetsAt == null -> stringResource(R.string.no_session_hint)
                    else -> stringResource(
                        R.string.resets_in_at,
                        UsageFormat.resetIn(ctx, resetsAt, now),
                        UsageFormat.clock(ctx, resetsAt),
                    )
                }
                Text(
                    sub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OnHero.textSoft,
                    textAlign = TextAlign.Center,
                )
                if (hasData && session != null && resetsAt != null) {
                    Surface(color = OnHero.track, contentColor = OnHero.text, shape = CircleShape) {
                        Text(
                            levelWord(session.percent),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Ring(percent: Float?) {
    val reduced = rememberReducedMotion()
    val target = ((percent ?: 0f) / 100f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduced) snap() else tween(700, easing = FastOutSlowInEasing),
        label = "ring",
    )
    Box(Modifier.size(196.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 16.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(OnHero.track, 135f, 270f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            if (sweep > 0.002f) {
                drawArc(OnHero.text, 135f, 270f * sweep, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = percent?.let { UsageFormat.percent(it.toDouble()) } ?: "–",
                style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = OnHero.text,
            )
            Text(
                stringResource(R.string.of_session_used),
                style = MaterialTheme.typography.labelMedium,
                color = OnHero.textSoft,
            )
        }
    }
}

// ---------- Meters ----------

@Composable
private fun MeterBlock(meter: Meter, label: String?, now: Instant, big: Boolean, note: String? = null) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()
    val level = UsageFormat.level(meter.percent)
    val color = LevelColors.of(level, dark)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (big) 0.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            if (label != null) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    UsageFormat.percent(meter.percent),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                )
            } else {
                Text(
                    UsageFormat.percent(meter.percent),
                    style = MaterialTheme.typography.headlineLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    levelWord(meter.percent),
                    style = MaterialTheme.typography.labelLarge,
                    color = color,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
        Bar(fraction = (meter.percent / 100.0).toFloat(), color = color, height = if (big) 12.dp else 6.dp)
        val reset = meter.resetsAt
        Text(
            text = if (reset == null) stringResource(R.string.not_started) else stringResource(
                if (big) R.string.week_resets_caption else R.string.resets_caption,
                UsageFormat.clock(ctx, reset),
                UsageFormat.resetIn(ctx, reset, now),
            ),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (note != null) {
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Dp) {
    val reduced = rememberReducedMotion()
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (reduced) snap() else tween(600, easing = FastOutSlowInEasing),
        label = "bar",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val r = CornerRadius(size.height / 2, size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                if (animated > 0f) {
                    drawRoundRect(
                        color,
                        size = Size((size.width * animated).coerceAtLeast(size.height), size.height),
                        cornerRadius = r,
                    )
                }
            }
    )
}

// ---------- Weekly breakdown ----------

@Composable
private fun Breakdown(shares: List<Share>) {
    val ctx = LocalContext.current
    val colors = remember(shares) {
        var spare = 0
        shares.map { s ->
            when (s.key) {
                "claudecode", "code" -> SourceColors.code
                "chat", "chats", "claudeai", "web" -> SourceColors.chats
                "cowork" -> SourceColors.cowork
                "other", "others" -> SourceColors.other
                else -> SourceColors.spare(spare++)
            }
        }
    }
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // One stacked bar: each kind of use gets its share of the width.
        Box(
            Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .drawBehind {
                    drawRect(track)
                    var x = 0f
                    shares.forEachIndexed { i, s ->
                        val w = size.width * (s.percent / 100.0).toFloat()
                        drawRect(colors[i], topLeft = Offset(x, 0f), size = Size(w, size.height))
                        x += w
                    }
                }
        )
        Text(
            stringResource(R.string.share_caption),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        shares.forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(colors[i]))
                Text(
                    sourceLabel(ctx, s.key, s.label),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    UsageFormat.percent(s.percent),
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

// ---------- States ----------

@Composable
private fun WeekSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(24.dp))
        Box(Modifier.width(96.dp).height(14.dp).skeleton())
        Box(Modifier.width(120.dp).height(36.dp).skeleton())
        Box(Modifier.fillMaxWidth().height(12.dp).skeleton())
        Box(Modifier.width(180.dp).height(12.dp).skeleton())
    }
}

@Composable
private fun ErrorState(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun levelWord(percent: Double): String = stringResource(
    when (UsageFormat.level(percent)) {
        UsageFormat.Level.GOOD -> R.string.level_good
        UsageFormat.Level.WARN -> R.string.level_warn
        UsageFormat.Level.BAD -> R.string.level_bad
    }
)

private fun footerText(ctx: Context, fetchedAt: Long, interval: Int): String =
    if (fetchedAt > 0) {
        ctx.getString(R.string.footer_updated, UsageFormat.time(ctx, fetchedAt), interval)
    } else {
        ctx.getString(R.string.footer_interval, interval)
    }

fun openNotificationSettings(ctx: Context) {
    ctx.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
