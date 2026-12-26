package io.github.kaleb233.mcas.ui

import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

/** The language and region the UI is shown in (app setting or system). */
val currentLocale: Locale
    @Composable @ReadOnlyComposable
    get() = LocalConfiguration.current.locales[0]

/** Formats with the locale's own order and punctuation for the given fields (Android's ICU "skeleton"). */
private fun formatSkeleton(date: LocalDate, skeleton: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)

/** "Freitag, 20. November" – the year only when it is not the current one. */
fun formatDayHeader(date: LocalDate, today: LocalDate, locale: Locale): String =
    formatSkeleton(date, if (date.year == today.year) "EEEEdMMMM" else "EEEEdMMMMy", locale)

/** "Fr., 20. Nov." / "Fri 20 Nov" – lists and cards. */
fun formatDateShort(date: LocalDate, locale: Locale): String = formatSkeleton(date, "EEEdMMM", locale)

fun formatDate(date: LocalDate, locale: Locale): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)

/** Whether the phone shows times on a 24-hour clock (its own setting, not the language's habit). */
val LocalClock24 = staticCompositionLocalOf { true }

fun formatTime(time: LocalTime, is24: Boolean = true, locale: Locale = Locale.ROOT): String =
    if (is24) DateTimeFormatter.ofPattern("HH:mm").format(time) else DateTimeFormatter.ofPattern("h:mm a", locale).format(time)

/** A time as the phone shows it (12 or 24 hours). */
@Composable
@ReadOnlyComposable
fun timeText(time: LocalTime): String = formatTime(time, LocalClock24.current, currentLocale)

fun formatMonth(year: Int, month: Int, locale: Locale): String =
    formatSkeleton(LocalDate.of(year, month, 1), "LLLLy", locale).replaceFirstChar { it.titlecase(locale) }

fun formatInt(value: Int, locale: Locale): String = NumberFormat.getIntegerInstance(locale).format(value)

fun formatDecimal(value: Double, locale: Locale, digits: Int = 1): String =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(value)

/** "−1,3", "+0,3", "0": a mean on the scale of the energy. */
fun formatSigned(value: Double, locale: Locale): String {
    val text = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(abs(value))
    return if (text.none { it in '1'..'9' }) text else if (value > 0) "+$text" else "−$text"
}

/** "3. Nov." / "3 Nov" – below a chart. */
fun formatDayMonth(date: LocalDate, locale: Locale): String = formatSkeleton(date, "dMMM", locale)

/** "Nov." / "Nov" – below a chart of several months. */
fun formatMonthShort(date: LocalDate, locale: Locale): String = formatSkeleton(date, "LLL", locale)

/** "9.–13. Nov." / "9–13 Nov", with the years if it does not lie in the year of [today]. */
fun formatRange(first: LocalDate, last: LocalDate, today: LocalDate, locale: Locale): String {
    val skeleton = if (first.year == today.year && last.year == today.year) "dMMM" else "dMMMy"
    fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val format = DateIntervalFormat.getInstance(skeleton, locale).apply { timeZone = TimeZone.GMT_ZONE }
    return format.format(DateInterval(millis(first), millis(last)))
}
