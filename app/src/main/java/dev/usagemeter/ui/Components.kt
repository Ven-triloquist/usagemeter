package dev.usagemeter.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.usagemeter.R
import dev.usagemeter.data.RefreshError

/** True when the phone's "Remove animations" accessibility setting is on. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
fun Modifier.skeleton(): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val reduced = rememberReducedMotion()
    val pulse = rememberInfiniteTransition(label = "skeleton")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.45f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha",
    )
    return graphicsLayer { alpha = if (reduced) 0.7f else pulseAlpha }
        .background(color, RoundedCornerShape(8.dp))
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}

/** One-line banner for something that needs Ven's action, with the button that fixes it. */
@Composable
fun Banner(
    text: String,
    action: String?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    problem: Boolean = true,
) {
    Surface(
        color = if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (problem) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                if (problem) Icons.Default.Warning else Icons.Default.Refresh,
                contentDescription = null,
                tint = if (problem) LocalContentColor.current else MaterialTheme.colorScheme.primary,
            )
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}

fun errorShort(ctx: Context, e: RefreshError): String = ctx.getString(
    when (e) {
        RefreshError.SIGNED_OUT -> R.string.err_signed_out
        RefreshError.BLOCKED -> R.string.err_blocked
        RefreshError.RATE_LIMITED -> R.string.err_rate_limited
        RefreshError.NETWORK -> R.string.err_network
        RefreshError.NO_ORG -> R.string.err_no_org
        RefreshError.SERVER -> R.string.err_server
        RefreshError.FORMAT -> R.string.err_format
    }
)

fun errorLong(ctx: Context, e: RefreshError): String = ctx.getString(
    when (e) {
        RefreshError.SIGNED_OUT -> R.string.err_signed_out_long
        RefreshError.BLOCKED -> R.string.err_blocked_long
        RefreshError.RATE_LIMITED -> R.string.err_rate_limited_long
        RefreshError.NETWORK -> R.string.err_network_long
        RefreshError.NO_ORG -> R.string.err_no_org_long
        RefreshError.SERVER -> R.string.err_server_long
        RefreshError.FORMAT -> R.string.err_format_long
    }
)

/** Errors that only a new sign-in fixes. */
/** The fix button for an error. Blocked: the browser fallback failed, so Cloudflare wants a person on claude.ai. */
fun fixAction(e: RefreshError?): Int = when {
    e == RefreshError.BLOCKED -> R.string.open_claude
    needsSignIn(e) -> R.string.sign_in_again
    else -> R.string.try_again
}

fun needsSignIn(e: RefreshError?) = e == RefreshError.SIGNED_OUT || e == RefreshError.BLOCKED || e == RefreshError.NO_ORG

private val knownMeters = mapOf(
    "seven_day_opus" to R.string.meter_opus,
    "seven_day_sonnet" to R.string.meter_sonnet,
    "seven_day_oauth_apps" to R.string.meter_apps,
    "seven_day_cowork" to R.string.meter_cowork,
)

fun isKnownMeter(key: String) = key in knownMeters

/**
 * Name for an extra meter such as seven_day_opus. claude.ai also sends internal code names
 * (seen: "maple_sundial") that say nothing; those show as "Unnamed limit" plus the code name.
 */
fun meterLabel(ctx: Context, key: String): String =
    knownMeters[key]?.let { ctx.getString(it) } ?: ctx.getString(R.string.meter_unknown)

/** Name for a row in the weekly breakdown; unknown rows keep claude.ai's own label. */
fun sourceLabel(ctx: Context, key: String, raw: String): String = when (key) {
    "claudecode", "code" -> ctx.getString(R.string.src_code)
    "chat", "chats", "claudeai", "web" -> ctx.getString(R.string.src_chats)
    "cowork" -> ctx.getString(R.string.src_cowork)
    "other", "others" -> ctx.getString(R.string.src_other)
    else -> raw
}
