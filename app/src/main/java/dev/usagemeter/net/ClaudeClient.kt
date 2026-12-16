package dev.usagemeter.net

import dev.usagemeter.auth.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpResult(val code: Int, val body: String, val contentType: String?, val millis: Long) {
    val ok get() = code in 200..299

    /** Cloudflare's "checking your browser" page instead of claude.ai's JSON. */
    val looksLikeChallenge: Boolean
        get() = (contentType?.contains("html", ignoreCase = true) == true || body.trimStart().startsWith("<")) &&
            (body.contains("Just a moment", ignoreCase = true) ||
                body.contains("cf-chl", ignoreCase = true) ||
                body.contains("challenge-platform", ignoreCase = true) ||
                body.contains("cloudflare", ignoreCase = true))
}

class NotSignedInException : IOException("not signed in")

/**
 * Plain HTTPS GETs to claude.ai with the session cookie and the same browser identity
 * (user agent) the sign-in page used. These are the website's own, undocumented endpoints.
 */
object ClaudeClient {
    const val BASE = "https://claude.ai"

    suspend fun get(path: String): HttpResult = withContext(Dispatchers.IO) {
        val cookie = AuthStore.cookie() ?: throw NotSignedInException()
        val started = System.currentTimeMillis()
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("User-Agent", AuthStore.userAgent())
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            conn.setRequestProperty("Referer", "$BASE/settings/usage")
            conn.setRequestProperty("anthropic-client-platform", "web_claude_ai")
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val setCookies = conn.headerFields.entries
                .filter { it.key?.equals("Set-Cookie", ignoreCase = true) == true }
                .flatMap { it.value }
            AuthStore.mergeSetCookies(setCookies)
            HttpResult(code, body, conn.contentType, System.currentTimeMillis() - started)
        } finally {
            conn.disconnect()
        }
    }
}
