package com.daex.android.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Text tones from DesignTokens.Text, brightest first in dark mode. In light mode the list is
 * mirrored (white takes faint's value and so on), following the tokens' rule that light is the
 * dark ramp reversed. Roles: Icarus speaks in [white], you in [soft], work and system lines in [dim].
 */
@Immutable
data class DaexTones(
    val white: Color,
    val body: Color,
    val soft: Color,
    val tool: Color,
    val dim: Color,
    val hint: Color,
    val meta: Color,
    val faint: Color
)

private val UnspecifiedTones = DaexTones(
    white = Color.Unspecified,
    body = Color.Unspecified,
    soft = Color.Unspecified,
    tool = Color.Unspecified,
    dim = Color.Unspecified,
    hint = Color.Unspecified,
    meta = Color.Unspecified,
    faint = Color.Unspecified
)

@Immutable
data class DaexColors(
    val primary: Color,
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val onBackground: Color,
    val onSurface: Color,
    val onPrimary: Color,
    val error: Color,
    val warning: Color,
    val success: Color,
    /** The scheme's 4-tone ramp, darkest-on-screen first (already reversed in light mode). */
    val ramp: List<Color> = emptyList(),
    /** For Icarus only: his name, his live line, the caret. Never a general accent. */
    val icarus: Color = Color.Unspecified,
    /** The scheme's burn: overexposure and embers in the figure. */
    val burn: Color = Color.Unspecified,
    val tones: DaexTones = UnspecifiedTones,
    val schemeName: String = DesignTokens.DEFAULT_SCHEME
)

@Immutable
data class DaexTypography(
    val h1: TextStyle,
    val h2: TextStyle,
    val body1: TextStyle,
    val body2: TextStyle,
    val caption: TextStyle,
    val mono: TextStyle
)

val LocalDaexColors = staticCompositionLocalOf {
    DaexColors(
        primary = Color.Unspecified,
        background = Color.Unspecified,
        surface = Color.Unspecified,
        surfaceVariant = Color.Unspecified,
        onBackground = Color.Unspecified,
        onSurface = Color.Unspecified,
        onPrimary = Color.Unspecified,
        error = Color.Unspecified,
        warning = Color.Unspecified,
        success = Color.Unspecified
    )
}

val LocalDaexTypography = staticCompositionLocalOf {
    DaexTypography(
        h1 = TextStyle.Default,
        h2 = TextStyle.Default,
        body1 = TextStyle.Default,
        body2 = TextStyle.Default,
        caption = TextStyle.Default,
        mono = TextStyle.Default
    )
}

private val defaultDaexTypography = DaexTypography(
    h1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = 2.sp
    ),
    h2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        letterSpacing = 1.sp
    ),
    body1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp
    ),
    body2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    caption = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    ),
    mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    )
)

object DaexTheme {
    val colors: DaexColors
        @Composable
        get() = LocalDaexColors.current
    val typography: DaexTypography
        @Composable
        get() = LocalDaexTypography.current

    private val darkTones = DaexTones(
        white = DesignTokens.Text.white,
        body = DesignTokens.Text.body,
        soft = DesignTokens.Text.soft,
        tool = DesignTokens.Text.tool,
        dim = DesignTokens.Text.dim,
        hint = DesignTokens.Text.hint,
        meta = DesignTokens.Text.meta,
        faint = DesignTokens.Text.faint
    )

    private val lightTones = DaexTones(
        white = darkTones.faint,
        body = darkTones.meta,
        soft = darkTones.hint,
        tool = darkTones.dim,
        dim = darkTones.tool,
        hint = darkTones.soft,
        meta = darkTones.body,
        faint = darkTones.white
    )

    /** Builds the app palette from a tokens.json scheme. Light mode reverses the ramp. */
    fun colorsFor(schemeName: String?, isDark: Boolean): DaexColors {
        val scheme = DesignTokens.scheme(schemeName)
        return if (isDark) {
            val ramp = scheme.ramp
            DaexColors(
                primary = ramp[2],
                background = DesignTokens.Surface.void,
                surface = DesignTokens.Surface.panel,
                surfaceVariant = ramp[0],
                onBackground = darkTones.white,
                onSurface = darkTones.body,
                onPrimary = DesignTokens.Surface.void,
                error = DesignTokens.Surface.red,
                warning = DesignTokens.Surface.warn,
                success = ramp[2],
                ramp = ramp,
                icarus = scheme.icarus,
                burn = scheme.burn,
                tones = darkTones,
                schemeName = scheme.name
            )
        } else {
            val ramp = scheme.ramp.reversed()
            DaexColors(
                primary = ramp[2],
                background = ramp[0],
                surface = lerp(ramp[0], Color.White, 0.55f),
                surfaceVariant = lerp(ramp[0], ramp[1], 0.25f),
                onBackground = lightTones.white,
                onSurface = lightTones.body,
                onPrimary = ramp[0],
                error = DesignTokens.Surface.red,
                warning = lerp(DesignTokens.Surface.warn, Color.Black, 0.3f),
                success = ramp[2],
                ramp = ramp,
                // The light-mode Icarus colour is the scheme's own icarus deepened toward the
                // reversed ramp's ink, so his name stays legible on a pale background.
                icarus = lerp(scheme.icarus, ramp[3], 0.55f),
                burn = lerp(scheme.burn, ramp[3], 0.5f),
                tones = lightTones,
                schemeName = scheme.name
            )
        }
    }
}

@Composable
fun DaexAppTheme(
    schemeName: String = DesignTokens.DEFAULT_SCHEME,
    isDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val colors = DaexTheme.colorsFor(schemeName, isDark)
    val typography = defaultDaexTypography

    val materialColors = if (isDark) {
        darkColorScheme(
            primary = colors.primary,
            background = colors.background,
            surface = colors.surface,
            onPrimary = colors.onPrimary,
            onBackground = colors.onBackground,
            onSurface = colors.onSurface,
            error = colors.error
        )
    } else {
        lightColorScheme(
            primary = colors.primary,
            background = colors.background,
            surface = colors.surface,
            onPrimary = colors.onPrimary,
            onBackground = colors.onBackground,
            onSurface = colors.onSurface,
            error = colors.error
        )
    }

    CompositionLocalProvider(
        LocalDaexColors provides colors,
        LocalDaexTypography provides typography
    ) {
        MaterialTheme(
            colorScheme = materialColors
        ) {
            // Inside, because MaterialTheme sets its ripple.
            CompositionLocalProvider(LocalIndication provides PressTint(colors.onSurface), content = content)
        }
    }
}
