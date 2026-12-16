package dev.usagemeter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.usagemeter.R
import dev.usagemeter.Updater
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker
import kotlinx.coroutines.launch

/** The app's few screens. Small app, so a plain back stack instead of a navigation library. */
sealed interface Screen {
    data object Login : Screen
    data object Home : Screen
    data object Settings : Screen
    data object Log : Screen
}

@Composable
fun App(openUpdates: Boolean, onUpdatesOpened: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<Screen>(if (AuthStore.isSignedIn()) Screen.Home else Screen.Login) }
    fun push(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceAll(s: Screen) { stack.clear(); stack.add(s) }

    // Opened from the update notification: Settings shows the update card at the top.
    var fromNotification by remember { mutableStateOf(false) }
    LaunchedEffect(openUpdates) {
        if (openUpdates) {
            fromNotification = true
            if (stack.last() != Screen.Login) push(Screen.Settings)
            if (Updater.state.value !is Updater.State.Available) Updater.check(ctx)
            onUpdatesOpened()
        }
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    // The Surface sets the text colour for every screen (onBackground); without it, plain Text
    // fell back to black, which made the numbers unreadable in dark mode (0.1.0).
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = stack.last(),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Login -> LoginScreen(
                    canClose = stack.size > 1,
                    onClose = { pop() },
                    onDone = {
                        replaceAll(Screen.Home)
                        UsageWorker.schedule(ctx)
                        scope.launch { Refresher.refresh(ctx, "sign-in") }
                    },
                )
                Screen.Home -> HomeScreen(
                    onSettings = { push(Screen.Settings) },
                    onSignIn = { push(Screen.Login) },
                )
                Screen.Settings -> SettingsScreen(
                    onBack = { pop() },
                    onLog = { push(Screen.Log) },
                    onSignIn = { push(Screen.Login) },
                    onSignedOut = { replaceAll(Screen.Login) },
                )
                Screen.Log -> LogScreen(onBack = { pop() })
            }
        }
    }

    // Update pop-up: only on the home screen, once per version, never right after the
    // notification already brought Ven to Settings. Tapping outside only closes it for now.
    // "Update now" starts the download right here; the home banner shows the progress.
    val up = Updater.state.value
    var closed by remember { mutableStateOf(false) }
    if (up is Updater.State.Available && !closed && !fromNotification && stack.last() == Screen.Home &&
        Updater.dismissedVersion(ctx) != up.release.version
    ) {
        LaunchedEffect(up.release.version) { Updater.popupShown(ctx, up.release.version) }
        val notes = up.release.notes.lines().map { it.replace("**", "").removePrefix("- ").trim() }
            .filter { it.isNotBlank() }.take(3).joinToString("\n")
        AlertDialog(
            onDismissRequest = { closed = true },
            title = { Text(stringResource(R.string.update_dialog_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.update_dialog_text, up.release.version))
                    if (notes.isNotBlank()) {
                        Text(notes, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    closed = true
                    Updater.start(ctx, up.release)
                }) { Text(stringResource(R.string.update_now)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    closed = true
                    Updater.dismiss(ctx, up.release.version)
                }) { Text(stringResource(R.string.later)) }
            },
        )
    }
}
