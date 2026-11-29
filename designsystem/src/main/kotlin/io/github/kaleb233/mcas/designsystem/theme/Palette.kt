package io.github.kaleb233.mcas.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * The colour families of the web app (Mantine's palette; teal is the app's own Material 3 tonal palette, seed #006B5E).
 * Each family has ten shades, light to dark.
 */
enum class Tone(vararg hex: Long) {
    Teal(0xFFE6FFF9, 0xFFB5FDEE, 0xFF78F8E2, 0xFF58DBC6, 0xFF34BFAB, 0xFF00A391, 0xFF008777, 0xFF006B5E, 0xFF005046, 0xFF003830),
    Red(0xFFFFF5F5, 0xFFFFE3E3, 0xFFFFC9C9, 0xFFFFA8A8, 0xFFFF8787, 0xFFFF6B6B, 0xFFFA5252, 0xFFF03E3E, 0xFFE03131, 0xFFC92A2A),
    Orange(0xFFFFF4E6, 0xFFFFE8CC, 0xFFFFD8A8, 0xFFFFC078, 0xFFFFA94D, 0xFFFF922B, 0xFFFD7E14, 0xFFF76707, 0xFFE8590C, 0xFFD9480F),
    Yellow(0xFFFFF9DB, 0xFFFFF3BF, 0xFFFFEC99, 0xFFFFE066, 0xFFFFD43B, 0xFFFCC419, 0xFFFAB005, 0xFFF59F00, 0xFFF08C00, 0xFFE67700),
    Green(0xFFEBFBEE, 0xFFD3F9D8, 0xFFB2F2BB, 0xFF8CE99A, 0xFF69DB7C, 0xFF51CF66, 0xFF40C057, 0xFF37B24D, 0xFF2F9E44, 0xFF2B8A3E),
    Blue(0xFFE7F5FF, 0xFFD0EBFF, 0xFFA5D8FF, 0xFF74C0FC, 0xFF4DABF7, 0xFF339AF0, 0xFF228BE6, 0xFF1C7ED6, 0xFF1971C2, 0xFF1864AB),
    Cyan(0xFFE3FAFC, 0xFFC5F6FA, 0xFF99E9F2, 0xFF66D9E8, 0xFF3BC9DB, 0xFF22B8CF, 0xFF15AABF, 0xFF1098AD, 0xFF0C8599, 0xFF0B7285),
    Grape(0xFFF8F0FC, 0xFFF3D9FA, 0xFFEEBEFA, 0xFFE599F7, 0xFFDA77F2, 0xFFCC5DE8, 0xFFBE4BDB, 0xFFAE3EC9, 0xFF9C36B5, 0xFF862E9C),
    Violet(0xFFF3F0FF, 0xFFE5DBFF, 0xFFD0BFFF, 0xFFB197FC, 0xFF9775FA, 0xFF845EF7, 0xFF7950F2, 0xFF7048E8, 0xFF6741D9, 0xFF5F3DC4),
    Indigo(0xFFEDF2FF, 0xFFDBE4FF, 0xFFBAC8FF, 0xFF91A7FF, 0xFF748FFC, 0xFF5C7CFA, 0xFF4C6EF5, 0xFF4263EB, 0xFF3B5BDB, 0xFF364FC7),
    Pink(0xFFFFF0F6, 0xFFFFDEEB, 0xFFFCC2D7, 0xFFFAA2C1, 0xFFF783AC, 0xFFF06595, 0xFFE64980, 0xFFD6336C, 0xFFC2255C, 0xFFA61E4D),
    Gray(0xFFF8F9FA, 0xFFF1F3F5, 0xFFE9ECEF, 0xFFDEE2E6, 0xFFCED4DA, 0xFFADB5BD, 0xFF868E96, 0xFF495057, 0xFF343A40, 0xFF212529),
    ;

    val shades: List<Color> = hex.map { Color(it) }
}

/** The colours of one tone for one scheme, derived like the web app's variants (filled, light, outline). */
@Immutable
data class ToneColors(
    val filled: Color,
    val onFilled: Color,
    /** Tinted background (light badge, icon circle, quick-add button). */
    val light: Color,
    val onLight: Color,
    val outline: Color,
    /** Coloured text on the page background. */
    val text: Color,
)

/** The card colour of the dark scheme; tinted backgrounds are mixed onto it. */
internal val DarkCard = Color(0xFF1C201F)
private val DarkBackground = Color(0xFF141817)
private val LightBackground = Color(0xFFF5FAF7)

fun contrastRatio(a: Color, b: Color): Float {
    val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
    return (light + 0.05f) / (dark + 0.05f)
}

/**
 * [color], made darker on light backgrounds (lighter on dark ones) until it reaches [minimum] against [background].
 * The web app's light variants miss WCAG AA for yellow, orange, green and some others; the app does not.
 */
fun ensureContrast(color: Color, background: Color, minimum: Float): Color {
    val target = if (background.luminance() > 0.5f) Color.Black else Color.White
    var result = color
    var step = 0
    while (contrastRatio(result, background) < minimum && step < 25) {
        step++
        result = androidx.compose.ui.graphics.lerp(color, target, step * 0.04f)
    }
    return result
}

fun Tone.colors(dark: Boolean): ToneColors = (if (dark) darkColors else lightColors)

private fun Tone.derive(dark: Boolean): ToneColors {
    val filled = if (dark) shades[3] else shades[7]
    // Dark: a quarter of shade 6 on the card – the same depth for every family (teal's shade 9 is almost black).
    val light = if (dark) shades[6].copy(alpha = 0.25f).compositeOver(DarkCard) else shades[1]
    val card = if (dark) DarkCard else Color.White
    return ToneColors(
        filled = filled,
        onFilled = contrastText(filled),
        light = light,
        onLight = ensureContrast(if (dark) shades[2] else shades[9], light, 4.5f),
        outline = ensureContrast(if (dark) shades[4] else shades[7], card, 3f),
        text = ensureContrast(if (dark) shades[4] else shades[7], if (dark) DarkBackground else LightBackground, 4.5f),
    )
}

private val Tone.lightColors: ToneColors get() = toneCache.getOrPut(this to false) { derive(false) }
private val Tone.darkColors: ToneColors get() = toneCache.getOrPut(this to true) { derive(true) }
private val toneCache = java.util.concurrent.ConcurrentHashMap<Pair<Tone, Boolean>, ToneColors>()

/** Dark text on light colours and white on dark ones (WCAG luminance threshold, as in the web app). */
fun contrastText(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black.copy(alpha = 0.8f) else Color.White

/** Energy −3 … +3 of the check-in; null = not entered. */
object EnergyColors {
    private val light = listOf(0xFFC62828, 0xFFE64A19, 0xFFF9A825, 0xFF9E9E9E, 0xFF9CCC65, 0xFF66BB6A, 0xFF2E7D32).map(::Color)
    private val dark = listOf(0xFFFF8A80, 0xFFFFAB91, 0xFFFFE082, 0xFFBDBDBD, 0xFFC5E1A5, 0xFFA5D6A7, 0xFF81C784).map(::Color)

    fun of(level: Int?, dark: Boolean): Color = when (level) {
        null -> if (dark) Color(0xFF3A3F3D) else Color(0xFFE0E0E0)
        else -> (if (dark) this.dark else light)[level.coerceIn(-3, 3) + 3]
    }
}

/** Urine specific gravity 1.000 … 1.030 in steps of 0.005. */
object SgColors {
    val steps = listOf(1.000, 1.005, 1.010, 1.015, 1.020, 1.025, 1.030)
    private val colors = listOf(0xFF1A1A2E, 0xFF2D4A3E, 0xFF4A8C5C, 0xFF7AB648, 0xFF9EC840, 0xFFC8A83E, 0xFFD4A017).map(::Color)

    fun of(sg: Double): Color = colors[steps.indexOfFirst { kotlin.math.abs(it - sg) < 0.0026 }.coerceAtLeast(0)]
}

/** Colour families of the domain, the same as in the web app (status always with icon and text as well). */
object DomainTones {
    fun grade(grade: Int): Tone = when (grade) {
        1 -> Tone.Yellow
        2 -> Tone.Orange
        3 -> Tone.Red
        else -> Tone.Grape
    }

    fun organ(system: String): Tone = when (system) {
        "SKIN" -> Tone.Pink
        "GI" -> Tone.Orange
        "CARDIO" -> Tone.Red
        "RESPIRATORY" -> Tone.Cyan
        "NEURO" -> Tone.Violet
        "MUSCULOSKELETAL" -> Tone.Yellow
        else -> Tone.Gray
    }

    fun tagCategory(category: String): Tone = when (category) {
        "TRIGGER" -> Tone.Orange
        "ACTIVITY" -> Tone.Blue
        "SYMPTOM" -> Tone.Red
        "ENVIRONMENT" -> Tone.Grape
        else -> Tone.Gray
    }

    fun tolerance(tolerance: String): Tone = when (tolerance) {
        "SAFE" -> Tone.Green
        "DOSE_DEPENDENT" -> Tone.Yellow
        "AVOID" -> Tone.Red
        "TESTING" -> Tone.Blue
        else -> Tone.Gray
    }
}
