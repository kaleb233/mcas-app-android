package io.github.kaleb233.mcas.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Surfaces exactly as in the web app (`web/src/theme.ts`); the rest follows the Material 3 palette of seed #006B5E. */
internal val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF006B5E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB5FDEE),
    onPrimaryContainer = Color(0xFF003830),
    secondary = Color(0xFF4A635E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCE8E1),
    onSecondaryContainer = Color(0xFF334B47),
    tertiary = Color(0xFF456179),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCCE5FF),
    onTertiaryContainer = Color(0xFF2D4960),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFF5FAF7),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF5FAF7),
    onSurface = Color(0xFF171D1B),
    surfaceVariant = Color(0xFFDAE5E1),
    onSurfaceVariant = Color(0xFF3F4945),
    surfaceTint = Color(0xFF006B5E),
    inverseSurface = Color(0xFF2B3230),
    inverseOnSurface = Color(0xFFECF2EF),
    inversePrimary = Color(0xFF58DBC6),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBFC9C4),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEFF5F1),
    surfaceContainer = Color(0xFFE9EFEC),
    surfaceContainerHigh = Color(0xFFE3EAE6),
    surfaceContainerHighest = Color(0xFFDEE4E1),
    surfaceBright = Color(0xFFF5FAF7),
    surfaceDim = Color(0xFFD5DBD8),
)

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF58DBC6),
    onPrimary = Color(0xFF003830),
    primaryContainer = Color(0xFF001C18),
    onPrimaryContainer = Color(0xFFE6FFF9),
    secondary = Color(0xFFB1CCC5),
    onSecondary = Color(0xFF1C3530),
    secondaryContainer = Color(0xFF334B47),
    onSecondaryContainer = Color(0xFFCCE8E1),
    tertiary = Color(0xFFADCAE5),
    onTertiary = Color(0xFF143349),
    tertiaryContainer = Color(0xFF2D4960),
    onTertiaryContainer = Color(0xFFCCE5FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF141817),
    onBackground = Color(0xFFDEE4E1),
    surface = Color(0xFF141817),
    onSurface = Color(0xFFDEE4E1),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C4),
    surfaceTint = Color(0xFF58DBC6),
    inverseSurface = Color(0xFFDEE4E1),
    inverseOnSurface = Color(0xFF2B3230),
    inversePrimary = Color(0xFF006B5E),
    outline = Color(0xFF89938F),
    outlineVariant = Color(0xFF3F4945),
    surfaceContainerLowest = Color(0xFF0F1312),
    surfaceContainerLow = Color(0xFF1C201F),
    surfaceContainer = Color(0xFF202423),
    surfaceContainerHigh = Color(0xFF2A2F2D),
    surfaceContainerHighest = Color(0xFF353A38),
    surfaceBright = Color(0xFF353A38),
    surfaceDim = Color(0xFF141817),
)

/** Colours outside the Material roles: the card surface and whether the scheme is dark (for [Tone.colors]). */
@Immutable
data class McasExtraColors(
    val card: Color,
    val dark: Boolean,
    val critical: Color,
)

private val LightExtra = McasExtraColors(card = Color.White, dark = false, critical = Tone.Red.shades[7])
private val DarkExtra = McasExtraColors(card = DarkCard, dark = true, critical = Tone.Red.shades[4])

internal val LocalMcasColors = staticCompositionLocalOf { LightExtra }

/** Spacing on a 4 dp grid (the web app uses Mantine's 10/12/16/20/32 px). */
@Immutable
object Spacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

/** Radii of the web app: xs 8, sm 10, md 14 (buttons, fields), lg 20 (cards), xl 28 (dialogs and sheets). */
object Radii {
    val xs = 8.dp
    val sm = 10.dp
    val md = 14.dp
    val lg = 20.dp
    val xl = 28.dp
}

internal val McasShapes = Shapes(
    extraSmall = RoundedCornerShape(Radii.xs),
    small = RoundedCornerShape(Radii.sm),
    medium = RoundedCornerShape(Radii.md),
    large = RoundedCornerShape(Radii.lg),
    extraLarge = RoundedCornerShape(Radii.xl),
)

object McasTheme {
    val extra: McasExtraColors
        @Composable get() = LocalMcasColors.current

    /** The colours of [tone] in the current scheme. */
    @Composable
    fun tone(tone: Tone): ToneColors = tone.colors(LocalMcasColors.current.dark)
}

/** The app theme: teal, Figtree, the radii of the web app; light or dark with the system, never dynamic colours. */
@Composable
fun McasTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMcasColors provides if (darkTheme) DarkExtra else LightExtra) {
        val scheme = if (darkTheme) DarkColors else LightColors
        MaterialTheme(colorScheme = scheme, typography = McasTypography, shapes = McasShapes) {
            // Text and icons outside a Surface (screen headers, labels) need the scheme's colour too.
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}
