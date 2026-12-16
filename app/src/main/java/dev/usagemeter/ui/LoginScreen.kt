package dev.usagemeter.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.usagemeter.AppLog
import dev.usagemeter.R
import dev.usagemeter.auth.AuthStore
import dev.usagemeter.net.ClaudeClient
import kotlinx.coroutines.delay

private const val CLAUDE_HOST = "claude.ai"

/**
 * Ven signs in on claude.ai's own page inside the app. Afterwards the website's session cookie
 * is stored (encrypted) and used to read the usage numbers. The password never passes
 * through the app's code; it's typed into claude.ai's page.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(canClose: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val userAgent = remember { browserUserAgent(ctx) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(CLAUDE_HOST) }
    var loading by remember { mutableStateOf(true) }
    var hasSession by remember { mutableStateOf(false) }
    var noCookie by remember { mutableStateOf(false) }

    // Watch for the session cookie, so the screen can say when sign-in has worked.
    LaunchedEffect(Unit) {
        while (true) {
            hasSession = AuthStore.hasSessionKey(CookieManager.getInstance().getCookie(ClaudeClient.BASE))
            delay(1000)
        }
    }

    // Back steps back inside the sign-in pages first (declared in MOBILE-DESIGN.md).
    BackHandler(enabled = canGoBack) { webView?.goBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sign_in_title)) },
                navigationIcon = {
                    if (canClose) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (host.isNotEmpty() && !host.endsWith(CLAUDE_HOST)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.sign_in_elsewhere, host),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { webView?.loadUrl("${ClaudeClient.BASE}/login") }) {
                                Text(stringResource(R.string.back_to_claude))
                            }
                        }
                    }
                    Text(
                        text = stringResource(
                            when {
                                noCookie -> R.string.sign_in_no_cookie
                                hasSession -> R.string.sign_in_ready
                                else -> R.string.sign_in_hint
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val onContinue: () -> Unit = {
                        val cm = CookieManager.getInstance()
                        cm.flush()
                        val cookie = cm.getCookie(ClaudeClient.BASE)
                        if (cookie.isNullOrBlank()) {
                            noCookie = true
                        } else {
                            AuthStore.saveSession(cookie, userAgent)
                            AppLog.add("Signed in, session cookie ${if (AuthStore.hasSessionKey(cookie)) "found" else "not found"}")
                            onDone()
                        }
                    }
                    if (hasSession) {
                        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.sign_in_continue))
                        }
                    } else {
                        OutlinedButton(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.sign_in_done_anyway))
                        }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = userAgent
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                                host = url?.let { Uri.parse(it).host } ?: ""
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                canGoBack = view.canGoBack()
                                CookieManager.getInstance().flush()
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                canGoBack = view.canGoBack()
                                host = url?.let { Uri.parse(it).host } ?: host
                            }
                        }
                        webChromeClient = WebChromeClient()
                        loadUrl("${ClaudeClient.BASE}/login")
                        webView = this
                    }
                },
                onRelease = { it.destroy() },
            )
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

/**
 * The phone's own Chrome identity without the "this is an in-app WebView" markers. The same
 * value is used for the background requests, because claude.ai's bot check ties its cookie to it.
 */
private fun browserUserAgent(ctx: Context): String =
    WebSettings.getDefaultUserAgent(ctx)
        .replace("; wv", "")
        .replace(Regex(" Version/[0-9.]+"), "")

/** Signs out everywhere: the stored cookie and the sign-in page's own cookies and storage. */
fun clearWebSession() {
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    android.webkit.WebStorage.getInstance().deleteAllData()
}
