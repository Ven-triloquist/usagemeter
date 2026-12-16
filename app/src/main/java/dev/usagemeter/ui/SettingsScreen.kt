package dev.usagemeter.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.usagemeter.AppLog
import dev.usagemeter.R
import dev.usagemeter.Updater
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.data.AppPrefs
import dev.usagemeter.data.UsageFormat
import dev.usagemeter.data.UsageStore
import dev.usagemeter.notify.UsageNotification
import dev.usagemeter.widget.UsageWidgetReceiver
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker
import kotlinx.coroutines.launch


@Suppress("DEPRECATION") // LocalLifecycleOwner moved packages; this one ships with the Compose BOM in use.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onLog: () -> Unit, onSignIn: () -> Unit, onSignedOut: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by UsageStore.state.collectAsState()
    val interval by AppPrefs.interval.collectAsState()
    val unlock by AppPrefs.unlockRefresh.collectAsState()
    val notify by AppPrefs.notify.collectAsState()

    // Re-read Android's own settings (notifications, battery) when Ven comes back from them.
    var resumeTick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumeTick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val notifStatus = remember(notify, resumeTick) { UsageNotification.status(ctx) }
    val batteryFree = remember(resumeTick) {
        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    }

    // Read the background job back from WorkManager, so the interval setting proves it's planned.
    val work by remember { WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(UsageWorker.PERIODIC) }
        .collectAsState(initial = emptyList())
    val job = work.firstOrNull { !it.state.isFinished }

    var permissionDenied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        AppLog.add("Notification permission ${if (granted) "granted" else "denied"}")
        if (granted) {
            AppPrefs.setNotify(true)
            scope.launch { Refresher.publish(ctx) }
        } else {
            permissionDenied = true
        }
    }

    var chooseAccount by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        // Decided once per visit: an update already waiting when Settings opens goes to the top, so
        // the notification lands on it. It never moves while you're here; before 0.2.2 a check from the
        // bottom moved the section up and the whole list jumped along with it.
        val updateFirst = remember {
            val s = Updater.state.value
            s is Updater.State.Available || s is Updater.State.Downloading || s == Updater.State.Installing
        }
        LazyColumn(contentPadding = pad) {
            // A waiting update goes to the top, so "Update now" from the pop-up or notification lands on it.
            if (updateFirst) {
                item(key = "updates-header") { SectionHeader(stringResource(R.string.updates)) }
                item(key = "updates") { UpdateSection(appVersion(ctx), resumeTick) }
                item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            }

            // ---- Account ----
            item { SectionHeader(stringResource(R.string.section_account)) }
            item {
                val many = state.orgs.size > 1
                ListItem(
                    headlineContent = {
                        Text(
                            state.orgName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.account_unknown),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = {
                        Text(
                            if (many) stringResource(R.string.account_switch, state.orgs.size)
                            else stringResource(R.string.account_in_use)
                        )
                    },
                    modifier = if (many) Modifier.clickable { chooseAccount = true } else Modifier,
                )
            }
            item {
                val failed = state.error != null && state.errorAt >= state.fetchedAt
                val at = state.lastAttemptAt
                val err = state.error
                ListItem(
                    headlineContent = { Text(stringResource(R.string.last_refresh)) },
                    supportingContent = {
                        Text(
                            when {
                                at == 0L -> stringResource(R.string.never)
                                failed && err != null -> stringResource(
                                    R.string.last_refresh_failed,
                                    UsageFormat.time(ctx, at), triggerLabel(ctx, state.lastTrigger), errorShort(ctx, err),
                                )
                                else -> stringResource(
                                    R.string.last_refresh_ok,
                                    UsageFormat.time(ctx, at), triggerLabel(ctx, state.lastTrigger),
                                )
                            }
                        )
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.sign_in_again)) },
                    supportingContent = { Text(stringResource(R.string.sign_in_again_desc)) },
                    modifier = Modifier.clickable(onClick = onSignIn),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.sign_out), color = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.clickable { confirmSignOut = true },
                )
            }

            // ---- Refreshing ----
            item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            item { SectionHeader(stringResource(R.string.section_refresh)) }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.refresh_every), style = MaterialTheme.typography.bodyLarge)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        AppPrefs.INTERVALS.forEachIndexed { i, m ->
                            SegmentedButton(
                                selected = interval == m,
                                onClick = {
                                    if (interval != m) {
                                        AppPrefs.setInterval(m)
                                        if (AuthStore.isSignedIn()) UsageWorker.schedule(ctx)
                                        AppLog.add("Refresh interval set to $m min")
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(i, AppPrefs.INTERVALS.size),
                            ) { Text(stringResource(R.string.minutes_short, m)) }
                        }
                    }
                    val planned = job?.let { info ->
                        val every = (info.periodicityInfo?.repeatIntervalMillis ?: 0L) / 60_000L
                        val next = info.nextScheduleTimeMillis
                        if (info.state == WorkInfo.State.RUNNING) {
                            stringResource(R.string.job_running, every.toInt())
                        } else if (next > 0 && next != Long.MAX_VALUE) {
                            stringResource(R.string.job_planned, every.toInt(), UsageFormat.time(ctx, next))
                        } else {
                            stringResource(R.string.job_planned_no_time, every.toInt())
                        }
                    } ?: stringResource(R.string.job_not_planned)
                    Text(
                        planned,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.unlock_refresh)) },
                    supportingContent = { Text(stringResource(R.string.unlock_refresh_desc)) },
                    trailingContent = { Switch(checked = unlock, onCheckedChange = null) },
                    modifier = Modifier.selectable(selected = unlock, role = Role.Switch) {
                        AppPrefs.setUnlockRefresh(!unlock)
                        AppLog.add("Refresh on unlock ${if (!unlock) "on" else "off"}")
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.battery_title)) },
                    supportingContent = {
                        Text(stringResource(if (batteryFree) R.string.battery_ok else R.string.battery_limited))
                    },
                    modifier = if (batteryFree) Modifier else Modifier.clickable {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                        )
                    },
                )
            }

            // ---- Notification ----
            item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            item { SectionHeader(stringResource(R.string.section_notification)) }
            item {
                val blocked = notifStatus == UsageNotification.Status.BLOCKED ||
                    notifStatus == UsageNotification.Status.NO_PERMISSION || (permissionDenied && !notify)
                ListItem(
                    headlineContent = { Text(stringResource(R.string.notify_title)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                when {
                                    blocked -> R.string.notify_blocked
                                    notify -> R.string.notify_showing
                                    else -> R.string.notify_desc
                                }
                            ),
                            color = if (blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = { Switch(checked = notify, onCheckedChange = null) },
                    modifier = Modifier.selectable(selected = notify, role = Role.Switch) {
                        if (notify) {
                            AppPrefs.setNotify(false)
                            UsageNotification.cancel(ctx)
                            AppLog.add("Usage notification off")
                        } else if (permissionDenied) {
                            openNotificationSettings(ctx)
                        } else if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                            AppPrefs.setNotify(true)
                            AppLog.add("Usage notification on")
                            scope.launch { Refresher.publish(ctx) }
                        } else {
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
            if (notifStatus == UsageNotification.Status.BLOCKED || notifStatus == UsageNotification.Status.NO_PERMISSION) {
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.open_notification_settings)) },
                        modifier = Modifier.clickable { openNotificationSettings(ctx) },
                    )
                }
            }

            // ---- Widget ----
            item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            item { SectionHeader(stringResource(R.string.section_widget)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_widget)) },
                    supportingContent = { Text(stringResource(R.string.add_widget_desc)) },
                    modifier = Modifier.clickable {
                        val ok = pinWidget(ctx)
                        if (!ok) scope.launch { snackbar.showSnackbar(ctx.getString(R.string.add_widget_manual)) }
                    },
                )
            }

            // ---- App ----
            item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
            item { SectionHeader(stringResource(R.string.section_app)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.language)) },
                    supportingContent = { Text(stringResource(R.string.language_desc)) },
                    modifier = Modifier.clickable {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                        )
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.log_title)) },
                    supportingContent = { Text(stringResource(R.string.log_desc)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onLog),
                )
            }
            if (!updateFirst) {
                item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
                item(key = "updates-header") { SectionHeader(stringResource(R.string.updates)) }
                item(key = "updates") { UpdateSection(appVersion(ctx), resumeTick) }
            }
            item {
                Text(
                    stringResource(R.string.about_endpoints),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(
                            stringResource(R.string.version, appVersion(ctx)),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    colors = ListItemDefaults.colors(),
                )
            }
        }
    }

    if (chooseAccount) {
        AlertDialog(
            onDismissRequest = { chooseAccount = false },
            title = { Text(stringResource(R.string.choose_account)) },
            text = {
                Column {
                    state.orgs.forEach { org ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(selected = org.uuid == state.orgUuid, role = Role.RadioButton) {
                                    chooseAccount = false
                                    if (org.uuid != state.orgUuid) {
                                        UsageStore.chooseOrg(org)
                                        AppLog.add("Account switched to ${org.uuid.take(8)}")
                                        scope.launch { Refresher.refresh(ctx, "account") }
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = org.uuid == state.orgUuid, onClick = null)
                            Text(
                                org.name.ifBlank { org.uuid.take(8) },
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseAccount = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.sign_out_confirm_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    signOut(ctx)
                    scope.launch { Refresher.publish(ctx) }
                    onSignedOut()
                }) { Text(stringResource(R.string.sign_out), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Signs out and stops everything that would use the old session. */
private fun signOut(ctx: Context) {
    UsageWorker.cancel(ctx)
    UsageNotification.cancel(ctx)
    AuthStore.clear()
    UsageStore.clear()
    clearWebSession()
    AppLog.add("Signed out")
}

private fun pinWidget(ctx: Context): Boolean {
    val mgr = AppWidgetManager.getInstance(ctx)
    if (!mgr.isRequestPinAppWidgetSupported) return false
    return mgr.requestPinAppWidget(ComponentName(ctx, UsageWidgetReceiver::class.java), null, null)
}

private fun appVersion(ctx: Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

private fun triggerLabel(ctx: Context, trigger: String?): String = ctx.getString(
    when (trigger) {
        "unlock" -> R.string.trigger_unlock
        "widget" -> R.string.trigger_widget
        "background" -> R.string.trigger_background
        "pull", "button", "open" -> R.string.trigger_app
        "account" -> R.string.trigger_account
        else -> R.string.trigger_app
    }
)
