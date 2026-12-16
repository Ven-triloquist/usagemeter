package dev.usagemeter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.work.Refresher
import dev.usagemeter.work.UsageWorker
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/** The app's few screens. Small app, so a plain back stack instead of a navigation library. */
sealed interface Screen {
    data object Login : Screen
    data object Home : Screen
    data object Settings : Screen
    data object Log : Screen
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = remember { mutableStateListOf<Screen>(if (AuthStore.isSignedIn()) Screen.Home else Screen.Login) }
    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceAll(s: Screen) { stack.clear(); stack.add(s) }

    BackHandler(enabled = stack.size > 1) { pop() }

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
