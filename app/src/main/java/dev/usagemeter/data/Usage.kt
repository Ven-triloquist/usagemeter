package dev.usagemeter.data

import android.content.Context
import dev.usagemeter.R
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** One limit meter, e.g. the 5-hour session or the 7-day week. percent is 0-100. */
data class Meter(val key: String, val percent: Double, val resetsAt: Instant?)

/** One slice of the week, e.g. Claude Code. percent is its share of all listed rows (0-100). */
data class Share(val key: String, val label: String, val percent: Double)

data class UsageSnapshot(
    val session: Meter?,
    val week: Meter?,
    val others: List<Meter>,
    val breakdown: List<Share>,
)

enum class RefreshError { SIGNED_OUT, BLOCKED, RATE_LIMITED, NETWORK, NO_ORG, SERVER, FORMAT }

/**
 * Reads claude.ai's usage JSON. Parsing is lenient on purpose: unknown fields are skipped and
 * any other `{ "utilization": …, "resets_at": … }` object becomes an extra meter, so a small
 * change on claude.ai's side doesn't blank the app. The raw answer goes into the log.
 */
object UsageParser {
    private const val SESSION = "five_hour"
    private const val WEEK = "seven_day"

    fun parse(body: String): UsageSnapshot {
        val o = JSONObject(body)
        val others = mutableListOf<Meter>()
        for (k in o.keys()) {
            if (k == SESSION || k == WEEK) continue
            meter(o, k)?.let { others.add(it) }
        }
        return UsageSnapshot(
            session = meter(o, SESSION),
            week = meter(o, WEEK),
            others = others.sortedBy { it.key },
            breakdown = breakdown(o),
        )
    }

    private fun meter(o: JSONObject, key: String): Meter? {
        val m = o.optJSONObject(key) ?: return null
        if (!m.has("utilization") || m.isNull("utilization")) return null
        val p = m.optDouble("utilization")
        if (p.isNaN()) return null
        val resets = if (m.isNull("resets_at")) null else parseTime(m.optString("resets_at"))
        return Meter(key, p.coerceIn(0.0, 999.0), resets)
    }

    fun parseTime(s: String?): Instant? {
        if (s.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(s) }.getOrNull()
    }

    private val labelFields = listOf("label", "name", "title", "category", "product", "surface", "source", "type", "key", "id")
    private val valueFields = listOf("utilization", "percent", "percentage", "share", "fraction", "value", "usage", "amount")

    private fun breakdown(o: JSONObject): List<Share> {
        val rows: JSONArray = when (val b = o.opt("seven_day_breakdown")) {
            is JSONObject -> b.optJSONArray("rows")
            is JSONArray -> b
            else -> null
        } ?: return emptyList()
        val raw = mutableListOf<Pair<String, Double>>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val label = labelFields.firstNotNullOfOrNull { f ->
                if (row.isNull(f)) null else row.optString(f).takeIf { it.isNotBlank() }
            } ?: continue
            val value = valueFields.firstNotNullOfOrNull { f ->
                if (row.isNull(f)) null else row.optDouble(f).takeIf { !it.isNaN() }
            } ?: continue
            raw.add(label to value)
        }
        val total = raw.sumOf { it.second }
        if (total <= 0.0) return raw.map { Share(normalize(it.first), it.first, 0.0) }
        return raw.map { Share(normalize(it.first), it.first, it.second / total * 100.0) }
    }

    private fun normalize(label: String) = label.lowercase().filter { it in 'a'..'z' }
}

/** Organisation (account) on claude.ai. */
data class Org(val uuid: String, val name: String, val capabilities: List<String>)

object OrgParser {
    fun parse(body: String): List<Org> {
        val arr = JSONArray(body)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val uuid = o.optString("uuid").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val caps = o.optJSONArray("capabilities")?.let { c -> (0 until c.length()).map { c.optString(it) } } ?: emptyList()
            Org(uuid, o.optString("name"), caps)
        }
    }

    /** The plan account first (Max, then Pro), then any chat account, else the first one. */
    fun pick(orgs: List<Org>): Org? =
        orgs.firstOrNull { "claude_max" in it.capabilities }
            ?: orgs.firstOrNull { "claude_pro" in it.capabilities }
            ?: orgs.firstOrNull { "chat" in it.capabilities }
            ?: orgs.firstOrNull()

    fun toJson(orgs: List<Org>): String = JSONArray().apply {
        orgs.forEach { o ->
            put(JSONObject().put("uuid", o.uuid).put("name", o.name).put("capabilities", JSONArray(o.capabilities)))
        }
    }.toString()
}

object UsageFormat {
    fun percent(p: Double): String = "${p.roundToInt()}%"

    /** "2h 14m", "3d 4h", "45m"; null resetsAt means no session is running. */
    fun resetIn(ctx: Context, at: Instant?, now: Instant = Instant.now()): String {
        if (at == null) return ctx.getString(R.string.no_active_session)
        val d = Duration.between(now, at)
        if (d.isNegative || d.toMinutes() < 1) return ctx.getString(R.string.resets_any_moment)
        val mins = d.toMinutes()
        return when {
            mins < 60 -> ctx.getString(R.string.dur_m, mins.toInt())
            mins < 24 * 60 -> ctx.getString(R.string.dur_hm, (mins / 60).toInt(), (mins % 60).toInt())
            else -> ctx.getString(R.string.dur_dh, (mins / (24 * 60)).toInt(), ((mins / 60) % 24).toInt())
        }
    }

    /** "17:30" today, "Fri 09:00" on another day. */
    fun clock(ctx: Context, at: Instant): String {
        val zone = ZoneId.systemDefault()
        val locale = ctx.resources.configuration.locales[0]
        val local = at.atZone(zone)
        val pattern = if (local.toLocalDate() == LocalDate.now(zone)) "HH:mm" else "EEE HH:mm"
        return local.format(DateTimeFormatter.ofPattern(pattern, locale))
    }

    fun time(ctx: Context, epochMillis: Long): String = clock(ctx, Instant.ofEpochMilli(epochMillis))

    fun level(p: Double): Level = when {
        p >= 90 -> Level.BAD
        p >= 70 -> Level.WARN
        else -> Level.GOOD
    }

    enum class Level { GOOD, WARN, BAD }
}
