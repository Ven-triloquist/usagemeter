package dev.usagemeter.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Ven's settings, as state the screens redraw from. */
object AppPrefs {
    val INTERVALS = listOf(15, 30, 60)

    private lateinit var prefs: SharedPreferences
    private val _interval = MutableStateFlow(30)
    private val _unlockRefresh = MutableStateFlow(true)
    private val _notify = MutableStateFlow(false)
    val interval: StateFlow<Int> = _interval
    val unlockRefresh: StateFlow<Boolean> = _unlockRefresh
    val notify: StateFlow<Boolean> = _notify

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        _interval.value = prefs.getInt("interval", 30).takeIf { it in INTERVALS } ?: 30
        _unlockRefresh.value = prefs.getBoolean("unlock_refresh", true)
        _notify.value = prefs.getBoolean("notify", false)
    }

    fun setInterval(minutes: Int) {
        prefs.edit().putInt("interval", minutes).apply()
        _interval.value = minutes
    }

    fun setUnlockRefresh(on: Boolean) {
        prefs.edit().putBoolean("unlock_refresh", on).apply()
        _unlockRefresh.value = on
    }

    fun setNotify(on: Boolean) {
        prefs.edit().putBoolean("notify", on).apply()
        _notify.value = on
    }
}
