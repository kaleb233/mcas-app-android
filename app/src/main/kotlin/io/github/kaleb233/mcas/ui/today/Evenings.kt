package io.github.kaleb233.mcas.ui.today

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.mcas.core.Rules
import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.UsualMealDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.data.reminder.DailyEvening
import io.github.kaleb233.mcas.data.reminder.EveningAnswer
import io.github.kaleb233.mcas.data.reminder.Filled
import io.github.kaleb233.mcas.data.reminder.KnownMeal
import io.github.kaleb233.mcas.data.reminder.Ratings
import io.github.kaleb233.mcas.designsystem.icon.TablerIcons
import io.github.kaleb233.mcas.designsystem.theme.Tone
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A day the card on top asks "everything else as usual?" about (ADR 0024), or one that got its answer since the person came
 * to the screen.
 */
data class EveningDay(
    val date: LocalDate,
    /** What "yes" enters; once answered, what was entered with the answer. */
    val meals: List<KnownMeal> = emptyList(),
    /** What is stored: some of it may have been said elsewhere. */
    val seen: Ratings = Ratings(),
    /** What the person said here; null while it is a question. */
    val answer: Ratings? = null,
    val saving: Boolean = false,
    /** What the person should know: the answer waits for the server, there was another one already, or it was not saved. */
    val filled: Filled<Ratings>? = null,
    /** Answered in the check-in of the day, which says what became of it. */
    val inCheckIn: Boolean = false,
    /** Asked without a look at the day, as the server cannot be reached: it may be answered already. */
    val unseen: Boolean = false,
)

/** "What was different?", for a day the card on top asks about or, from the check-in, for the day on the screen. */
data class EveningForm(
    val date: LocalDate,
    /** What is stored; the answer replaces only that. */
    val seen: Ratings,
    val ratings: Ratings,
    /** Usual meals the day does not have yet, and those of them the person had. */
    val meals: List<KnownMeal>,
    val eaten: Set<String>,
    /** Shown in the check-in, not on top. */
    val inCheckIn: Boolean = false,
    /** What is changed here still waits for the server. */
    val waits: Boolean = false,
    /** The person has said something here that is not saved yet. */
    val changed: Boolean = false,
    val saving: Boolean = false,
    val failed: Filled.Failed? = null,
) {
    /** There is an answer to take back. */
    val canClear: Boolean get() = seen != Ratings() && !waits

    companion object {
        /**
         * The form for [date], a day as it is stored. Null without a connection: then the usual meals [known] to the phone have
         * to do, and what was [told] there before is the last that is known. An answer that is still [waiting] is what the
         * person goes on from.
         */
        fun of(
            date: LocalDate, day: DayDetailDto?, known: List<KnownMeal>, waiting: EveningAnswer?, now: Long, zone: ZoneId, inCheckIn: Boolean, told: EveningDay? = null,
        ): EveningForm {
            val seen = waiting?.ratings ?: if (day == null) told?.answer ?: Ratings() else Ratings.of(day.dailyLog)
            // What was taken out of the day was not eaten; what was left out of an answer is not offered as if it were new.
            val open = day?.usualMeals?.filter { it.mealEntryId == null && !it.removed }?.map { KnownMeal.of(it.meal) }
                ?: known.filter { meal -> told?.answer == null || told.meals.none { it.id == meal.id } }
            val eaten = when {
                waiting != null -> waiting.meals.map { it.id }
                seen.answered -> emptyList()
                else -> DailyEvening.over(open, date, now, zone).map { it.id }
            }
            return EveningForm(date, seen, seen.elseAsUsual(), open, eaten.toSet(), inCheckIn, waits = waiting != null)
        }
    }
}

/** The three questions of the evening in the order of the form, with the words for less, as usual and more of each. */
enum class Rating(
    val icon: ImageVector,
    val tone: Tone,
    @StringRes val label: Int,
    @StringRes private val less: Int,
    @StringRes private val more: Int,
    @StringRes private val lessThanUsual: Int,
    @StringRes private val moreThanUsual: Int,
) {
    Thirst(TablerIcons.Droplet, Tone.Blue, R.string.evening_thirst, R.string.evening_less, R.string.evening_more, R.string.evening_less_thirst, R.string.evening_more_thirst),
    Night(TablerIcons.Moon, Tone.Indigo, R.string.evening_night, R.string.evening_better, R.string.evening_worse, R.string.evening_better_night, R.string.evening_worse_night),
    Complaints(
        TablerIcons.Stethoscope, Tone.Pink, R.string.evening_complaints, R.string.evening_fewer, R.string.evening_more, R.string.evening_fewer_complaints,
        R.string.evening_more_complaints,
    );

    /** The answers of the picker. */
    val values: List<Pair<Int, Int>> get() = Rules.DAY_RATING.map { it.toInt() }.map { it to answer(it) }

    fun of(ratings: Ratings): Int? = when (this) {
        Thirst -> ratings.thirst
        Night -> ratings.night
        Complaints -> ratings.complaints
    }

    fun with(ratings: Ratings, value: Int): Ratings = when (this) {
        Thirst -> ratings.copy(thirst = value)
        Night -> ratings.copy(night = value)
        Complaints -> ratings.copy(complaints = value)
    }

    /** "more" */
    @StringRes
    fun answer(value: Int): Int = if (value < 0) less else if (value > 0) more else R.string.evening_same

    /** "More thirst"; null when it was as usual or nothing was said. */
    @StringRes
    fun difference(value: Int?): Int? = if (value == null || value == Ratings.AS_USUAL) null else if (value < 0) lessThanUsual else moreThanUsual
}

/** What was not as usual, in words. */
fun Ratings.differences(): List<Int> = Rating.entries.mapNotNull { it.difference(it.of(this)) }

object Evenings {
    /** Before that, today has too much ahead of it to be summed up – unless the person wants to be asked earlier. */
    private val STARTS: LocalTime = LocalTime.of(17, 0)

    /** Whether today can be asked about at [now]; [reminder] is when the person is reminded. */
    fun hasBegun(now: Long, zone: ZoneId, reminder: LocalTime?): Boolean {
        val time = Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
        return time >= listOfNotNull(STARTS, reminder?.takeIf { it >= LocalTime.NOON }).min()
    }

    /**
     * When a usual meal was eaten that is entered with one tap: just now, up to two hours after its usual time; later than
     * that, or on another day, at its usual time.
     */
    fun eatenAt(meal: UsualMealDto, date: LocalDate, now: Long, zone: ZoneId): Long {
        val usual = date.atTime(LocalTime.parse(meal.time)).atZone(zone)
        val moment = Instant.ofEpochMilli(now).atZone(zone)
        return if (date == moment.toLocalDate() && moment < usual.plusHours(2)) now else usual.toInstant().toEpochMilli()
    }

    /** The entries of the usual meals of a day, by the id of the usual meal. */
    fun entries(day: DayDetailDto): Map<String, Long> {
        val times = day.meals.associate { it.id to it.timestamp }
        return day.usualMeals.mapNotNull { usual: DayUsualMealDto -> usual.mealEntryId?.let(times::get)?.let { usual.meal.id to it } }.toMap()
    }
}
