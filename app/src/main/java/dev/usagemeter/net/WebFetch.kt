package dev.usagemeter.net

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.usagemeter.auth.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * Plan B for when Cloudflare puts its "checking your browser" page in front of claude.ai: load
 * the same address in an invisible WebView. That's a real Chromium with the sign-in page's
 * cookies, so it passes the check the plain HTTP client can't. Its fresh cookies are copied back,
 * so the next plain request often gets through again by itself.
 */
object WebFetch {
    private const val TIMEOUT_MS = 30_000L

    /** The JSON at [path], or null when even the browser didn't get past the check in time. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun get(ctx: Context, path: String): HttpResult? = withContext(Dispatchers.Main) {
        val started = System.currentTimeMillis()
        var view: WebView? = null
        try {
            val body = withTimeoutOrNull(TIMEOUT_MS) {
                suspendCancellableCoroutine<String> { cont ->
                    val wv = WebView(ctx.applicationContext)
                    view = wv
                    wv.settings.javaScriptEnabled = true
                    wv.settings.domStorageEnabled = true
                    wv.settings.userAgentString = AuthStore.userAgent()
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(v: WebView, url: String?) {
                            v.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
                                val text = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty().trim()
                                // The check page also finishes loading; keep waiting until the JSON arrives.
                                if ((text.startsWith("{") || text.startsWith("[")) && cont.isActive) cont.resume(text)
                            }
                        }
                    }
                    wv.loadUrl(ClaudeClient.BASE + path, mapOf("anthropic-client-platform" to "web_claude_ai"))
                }
            } ?: return@withContext null
            val cm = CookieManager.getInstance()
            cm.flush()
            cm.getCookie(ClaudeClient.BASE)?.takeIf { AuthStore.hasSessionKey(it) }
                ?.let { AuthStore.saveSession(it, AuthStore.userAgent()) }
            // The browser shows claude.ai's error answers as plain JSON too; treat those as "signed out".
            val code = if (body.contains("\"type\":\"error\"")) 401 else 200
            HttpResult(code, body, "application/json", System.currentTimeMillis() - started)
        } finally {
            view?.destroy()
        }
    }
}
