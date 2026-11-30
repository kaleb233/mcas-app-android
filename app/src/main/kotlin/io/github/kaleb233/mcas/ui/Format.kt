package io.github.kaleb233.mcas.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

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
