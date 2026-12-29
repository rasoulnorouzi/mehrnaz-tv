package app.bolbol.tv.phone

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolTypography
import app.bolbol.tv.core.designsystem.bidiSafe

private val Colors = darkColorScheme(
    primary = BolbolColors.Accent,
    onPrimary = BolbolColors.OnAccent,
    primaryContainer = BolbolColors.Accent,
    onPrimaryContainer = BolbolColors.OnAccent,
    secondaryContainer = Color(0xFF3A3420),
    onSecondaryContainer = BolbolColors.Accent,
    background = BolbolColors.Background,
    onBackground = BolbolColors.TextPrimary,
    surface = BolbolColors.Background,
    onSurface = BolbolColors.TextPrimary,
    surfaceVariant = BolbolColors.SurfaceHigh,
    onSurfaceVariant = BolbolColors.TextSecondary,
    surfaceContainerLowest = BolbolColors.Background,
    surfaceContainerLow = BolbolColors.Surface,
    surfaceContainer = BolbolColors.Surface,
    surfaceContainerHigh = BolbolColors.SurfaceHigh,
    surfaceContainerHighest = BolbolColors.SurfaceHigh,
    outline = BolbolColors.Outline,
    outlineVariant = BolbolColors.Outline,
    error = BolbolColors.Error,
    onError = BolbolColors.TextPrimary,
)

/** What the user calls this app (2026-12-29); the TV and box apps stay «مهرناز». Same as `app_name`. */
const val APP_NAME = "mei_tv"

/** The TV app's scale and colours, in phone Material. Right-to-left whatever the phone's own language is. */
@Composable
fun PhoneTheme(content: @Composable () -> Unit) {
    val t = BolbolTypography
    val type = Typography(
        t.displayLarge, t.displayMedium, t.displaySmall, t.headlineLarge, t.headlineMedium, t.headlineSmall,
        t.titleLarge, t.titleMedium, t.titleSmall, t.bodyLarge, t.bodyMedium, t.bodySmall, t.labelLarge, t.labelMedium, t.labelSmall,
    )
    MaterialTheme(colorScheme = Colors, typography = type) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalContentColor provides BolbolColors.TextPrimary,
            content = content,
        )
    }
}

/** Text that may be Persian, Latin or mixed: always a right-to-left paragraph, Latin punctuation kept in place. */
@Composable
fun Fa(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) {
    val safe = remember(text) { if (text.startsWith('\u2068')) text else text.bidiSafe() }
    val rtl = remember(style) { style.copy(textDirection = TextDirection.Rtl) }
    Text(safe, modifier, color = color, style = rtl, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align)
}

/** «a · b · c», each part isolated: otherwise a Persian number next to a Latin word trades places with it. */
fun dotted(parts: List<String>): String = parts.joinToString(" · ") { "\u2068$it\u2069" }

fun dotted(vararg parts: String?): String = dotted(parts.filterNotNull())

/** Material Symbols paths (Apache 2.0), like `BolbolIcons`. */
object PhoneIcons {
    val Home by icon("M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val Movie by icon("M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4H18z")
    val Tv by icon("M21,3L3,3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM21,17L3,17L3,5h18v12z")
    val Person by icon("M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z")
    val Cast by icon("M21,3L3,3c-1.1,0 -2,0.9 -2,2v3h2L3,5h18v14h-7v2h7c1.1,0 2,-0.9 2,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM1,18v3h3c0,-1.66 -1.34,-3 -3,-3zM1,14v2c2.76,0 5,2.24 5,5h2c0,-3.87 -3.13,-7 -7,-7zM1,10v2c4.97,0 9,4.03 9,9h2c0,-6.08 -4.93,-11 -11,-11z")
    val CastOn by icon("M1,18v3h3c0,-1.66 -1.34,-3 -3,-3zM1,14v2c2.76,0 5,2.24 5,5h2c0,-3.87 -3.13,-7 -7,-7zM19,7L5,7v1.63c3.96,1.28 7.09,4.41 8.37,8.37L19,17L19,7zM1,10v2c4.97,0 9,4.03 9,9h2c0,-6.08 -4.93,-11 -11,-11zM21,3L3,3c-1.1,0 -2,0.9 -2,2v3h2L3,5h18v14h-7v2h7c1.1,0 2,-0.9 2,-2L23,5c0,-1.1 -0.9,-2 -2,-2z")

    /** Points right: "back" in a right-to-left screen. */
    val Back by icon("M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z")

    /** Points left: "open" in a right-to-left list. */
    val Open by icon("M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z")
    val More by icon("M12,8c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,16c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z")
    val Close by icon("M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z")
    val Pause by icon("M6,19h4L10,5L6,5v14zM14,5v14h4L18,5h-4z")
    val Stop by icon("M6,6h12v12H6z")
    val Previous by icon("M6,6h2v12L6,18zM9.5,12l8.5,6L18,6z")
    val Next by icon("M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z")
    val Settings by icon("M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94l-0.36,-2.54c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41l-0.36,2.54c-0.59,0.24 -1.13,0.57 -1.62,0.94l-2.39,-0.96c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87c-0.12,0.21 -0.08,0.47 0.12,0.61l2.03,1.58c-0.05,0.3 -0.09,0.63 -0.09,0.94s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61l-2.01,-1.58zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z")
    val List by icon("M3,13h2v-2L3,11v2zM3,17h2v-2L3,15v2zM3,9h2L5,7L3,7v2zM7,13h14v-2L7,11v2zM7,17h14v-2L7,15v2zM7,7v2h14L21,7L7,7z")
    val Bookmark by icon("M17,3L7,3c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3L19,5c0,-1.1 -0.9,-2 -2,-2z")
    val Web by icon("M20,4L4,4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2L22,6c0,-1.1 -0.9,-2 -2,-2zM15,18L4,18v-4h11v4zM15,13L4,13L4,9h11v4zM20,18h-4L16,9h4v9z")
    val Mirror by icon("M20,18c1.1,0 1.99,-0.9 1.99,-2L22,6c0,-1.1 -0.9,-2 -2,-2L4,4c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2L0,18v2h24v-2h-4zM4,6h16v10L4,16L4,6z")

    private fun icon(path: String): Lazy<ImageVector> = lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
    }
}
