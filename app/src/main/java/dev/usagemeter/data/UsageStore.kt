package dev.usagemeter.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The last usage answer from claude.ai and the result of the last refresh. The app screen,
 * the widget and the notification all read from here, so they always agree.
 */
object UsageStore {
    data class State(
        val snapshot: UsageSnapshot? = null,
        /** When [snapshot] was fetched. */
        val fetchedAt: Long = 0,
        /** Error of the last refresh, or null when it worked. */
        val error: RefreshError? = null,
        val errorAt: Long = 0,
        val lastAttemptAt: Long = 0,
        val lastTrigger: String? = null,
        val orgUuid: String? = null,
        val orgName: String? = null,
        val orgs: List<Org> = emptyList(),
    )

    private lateinit var prefs: SharedPreferences
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("usage", Context.MODE_PRIVATE)
        val raw = prefs.getString("raw", null)
        _state.value = State(
            snapshot = raw?.let { runCatching { UsageParser.parse(it) }.getOrNull() },
            fetchedAt = prefs.getLong("fetched_at", 0),
            error = prefs.getString("error", null)?.let { runCatching { RefreshError.valueOf(it) }.getOrNull() },
            errorAt = prefs.getLong("error_at", 0),
            lastAttemptAt = prefs.getLong("attempt_at", 0),
            lastTrigger = prefs.getString("trigger", null),
            orgUuid = prefs.getString("org_uuid", null),
            orgName = prefs.getString("org_name", null),
            orgs = prefs.getString("orgs", null)?.let { runCatching { OrgParser.parse(it) }.getOrNull() } ?: emptyList(),
        )
    }

    @Synchronized
    fun markAttempt(trigger: String) {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("attempt_at", now).putString("trigger", trigger).apply()
        _state.value = _state.value.copy(lastAttemptAt = now, lastTrigger = trigger)
    }

    @Synchronized
    fun saveSuccess(raw: String, snapshot: UsageSnapshot) {
        val now = System.currentTimeMillis()
        prefs.edit().putString("raw", raw).putLong("fetched_at", now).remove("error").remove("error_at").apply()
        _state.value = _state.value.copy(snapshot = snapshot, fetchedAt = now, error = null, errorAt = 0)
    }

    @Synchronized
    fun saveError(error: RefreshError) {
        val now = System.currentTimeMillis()
        prefs.edit().putString("error", error.name).putLong("error_at", now).apply()
        _state.value = _state.value.copy(error = error, errorAt = now)
    }

    @Synchronized
    fun saveOrgs(orgs: List<Org>, chosen: Org?) {
        prefs.edit()
            .putString("orgs", OrgParser.toJson(orgs))
            .putString("org_uuid", chosen?.uuid)
            .putString("org_name", chosen?.name)
            .apply()
        _state.value = _state.value.copy(orgs = orgs, orgUuid = chosen?.uuid, orgName = chosen?.name)
    }

    /** Switching account drops the old numbers so they're never shown under the new name. */
    @Synchronized
    fun chooseOrg(org: Org) {
        prefs.edit()
            .putString("org_uuid", org.uuid).putString("org_name", org.name)
            .remove("raw").remove("fetched_at").remove("error").remove("error_at")
            .apply()
        _state.value = _state.value.copy(
            orgUuid = org.uuid, orgName = org.name, snapshot = null, fetchedAt = 0, error = null, errorAt = 0,
        )
    }

    @Synchronized
    fun forgetOrg() {
        prefs.edit().remove("org_uuid").remove("org_name").apply()
        _state.value = _state.value.copy(orgUuid = null, orgName = null)
    }

    @Synchronized
    fun clear() {
        prefs.edit().clear().apply()
        _state.value = State()
    }
}
