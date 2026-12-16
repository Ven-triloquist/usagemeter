package dev.usagemeter.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.usagemeter.data.UsageFormat

/**
 * UsageMeter's own colours (not the phone's dynamic colours): deep teal into ocean blue for
 * the header, and a fixed colour per kind of use, the same on every screen.
 */
object Brand {
    val Primary = Color(0xFF00A389)
    val PrimaryLight = Color(0xFF2EE6C5)
    val Secondary = Color(0xFF1565C0)
    val SecondaryLight = Color(0xFF6EA8FF)
    val Accent = Color(0xFFFFB547)
    val Error = Color(0xFFFF6B6B)

    private val dark = darkColorScheme(
        primary = PrimaryLight, onPrimary = Color(0xFF00382F),
        secondary = SecondaryLight, tertiary = Accent, error = Error,
        background = Color(0xFF0B1020), onBackground = Color(0xFFE7ECF7),
        surface = Color(0xFF0B1020), onSurface = Color(0xFFE7ECF7),
        onSurfaceVariant = Color(0xFFA9B3C7),
        surfaceContainer = Color(0xFF141B2E), surfaceContainerHigh = Color(0xFF1A2238),
        errorContainer = Color(0xFF4A1C24), onErrorContainer = Color(0xFFFFD9DC),
        outlineVariant = Color(0xFF2A3350),
    )
    private val light = lightColorScheme(
        primary = Color(0xFF00897B), onPrimary = Color.White,
        secondary = Secondary, tertiary = Color(0xFFE68A00), error = Color(0xFFD32F2F),
        background = Color(0xFFF5F7FC), onBackground = Color(0xFF111827),
        surface = Color(0xFFF5F7FC), onSurface = Color(0xFF111827),
        onSurfaceVariant = Color(0xFF4B5567),
        surfaceContainer = Color(0xFFEAF0F8), surfaceContainerHigh = Color(0xFFE2E9F4),
        errorContainer = Color(0xFFFFE3E3), onErrorContainer = Color(0xFF5F1016),
        outlineVariant = Color(0xFFD3DBE8),
    )

    fun scheme(darkTheme: Boolean) = if (darkTheme) dark else light
}

/** The one header gradient. Text on it is white. */
object Gradients {
    val header = Brush.linearGradient(listOf(Color(0xFF00897B), Color(0xFF1565C0)))
}

/** On-gradient colours for the hero ring and the widget. */
object OnHero {
    val text = Color.White
    val textSoft = Color.White.copy(alpha = 0.82f)
    val track = Color.White.copy(alpha = 0.22f)
}

object WidgetColors {
    val text = Color.White
    val textSoft = Color.White.copy(alpha = 0.82f)
    val track = Color.White.copy(alpha = 0.28f)
}

/** How full a meter is: the same three colours everywhere, always with a word next to them. */
object LevelColors {
    private val good = Color(0xFF00A389)
    private val warn = Color(0xFFE68A00)
    private val bad = Color(0xFFE5484D)
    private val goodDark = Color(0xFF2EE6C5)
    private val warnDark = Color(0xFFFFB547)
    private val badDark = Color(0xFFFF6B6B)

    fun of(level: UsageFormat.Level, dark: Boolean): Color = when (level) {
        UsageFormat.Level.GOOD -> if (dark) goodDark else good
        UsageFormat.Level.WARN -> if (dark) warnDark else warn
        UsageFormat.Level.BAD -> if (dark) badDark else bad
    }
}

/** A colour per kind of use in the weekly breakdown. */
object SourceColors {
    val code = Color(0xFFFF7A59)
    val chats = Color(0xFF14B8A6)
    val cowork = Color(0xFFFFB547)
    val other = Color(0xFF8A94A6)
    private val spare = listOf(Color(0xFF6EA8FF), Color(0xFFE879A6), Color(0xFF9CCC65))

    fun spare(i: Int) = spare[i % spare.size]
}

private val shapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun UsageMeterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Brand.scheme(isSystemInDarkTheme()), shapes = shapes, content = content)
}
