package dev.usagemeter.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Holds the claude.ai session cookie, encrypted with an AES-256-GCM key that lives in the
 * phone's Android Keystore and never leaves it. The cookie is what the claude.ai website
 * itself uses; it is not an API key. Sign out wipes it.
 */
object AuthStore {
    private const val ALIAS = "usagemeter_session"
    private const val PREFS = "auth"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_UA = "user_agent"

    private lateinit var prefs: SharedPreferences
    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _signedIn.value = prefs.contains(KEY_COOKIE)
    }

    fun isSignedIn(): Boolean = _signedIn.value

    @Synchronized
    fun cookie(): String? {
        val stored = prefs.getString(KEY_COOKIE, null) ?: return null
        return runCatching { decrypt(stored) }.getOrNull()
    }

    @Synchronized
    fun saveSession(cookieHeader: String, userAgent: String) {
        prefs.edit()
            .putString(KEY_COOKIE, encrypt(cookieHeader))
            .putString(KEY_UA, userAgent)
            .apply()
        _signedIn.value = true
    }

    fun userAgent(): String = prefs.getString(KEY_UA, null) ?: FALLBACK_UA

    /** Applies Set-Cookie headers from claude.ai, so a refreshed session keeps working. */
    @Synchronized
    fun mergeSetCookies(setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val current = cookie() ?: return
        val jar = parse(current)
        for (header in setCookies) {
            val first = header.substringBefore(';')
            val name = first.substringBefore('=').trim()
            if (name.isEmpty() || !first.contains('=')) continue
            val value = first.substringAfter('=').trim()
            val expired = header.contains("Max-Age=0", ignoreCase = true) ||
                header.contains("expires=Thu, 01 Jan 1970", ignoreCase = true)
            if (expired || value.isEmpty()) jar.remove(name) else jar[name] = value
        }
        prefs.edit().putString(KEY_COOKIE, encrypt(jar.entries.joinToString("; ") { "${it.key}=${it.value}" })).apply()
    }

    /** True when the cookie looks like a signed-in claude.ai session. */
    fun hasSessionKey(cookieHeader: String?): Boolean =
        cookieHeader != null && parse(cookieHeader).keys.any { it.equals("sessionKey", ignoreCase = true) }

    @Synchronized
    fun clear() {
        prefs.edit().clear().apply()
        _signedIn.value = false
    }

    private fun parse(header: String): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        header.split(';').forEach { part ->
            val p = part.trim()
            if (p.contains('=')) map[p.substringBefore('=').trim()] = p.substringAfter('=').trim()
        }
        return map
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    private const val FALLBACK_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9a) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"
}
