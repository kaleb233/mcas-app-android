package io.github.kaleb233.mcas.ui.today

import com.mcas.core.api.DayDetailDto
import com.mcas.core.api.DayUsualMealDto
import com.mcas.core.api.MealDto
import com.mcas.core.api.SeenUsualMealInput
import com.mcas.core.api.UsualMealDto
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.TestData
import io.github.kaleb233.mcas.data.reminder.EveningAnswer
import io.github.kaleb233.mcas.data.reminder.KnownMeal
import io.github.kaleb233.mcas.data.reminder.Ratings
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a day can be asked about, what the form starts with and when a usual meal was eaten. */
class EveningsTest {
    private val day = LocalDate.of(2026, 11, 20)

    private fun at(time: String, date: LocalDate = day) = date.atTime(LocalTime.parse(time)).atZone(TestData.ZONE).toInstant().toEpochMilli()

    private fun meal(id: String, time: String) = UsualMealDto(id, id, time, listOf("food"), "LARGE", null, 1, 0, 0)

    private fun day(ratings: Ratings, vararg usual: DayUsualMealDto, meals: List<MealDto> = emptyList()) = DayDetailDto(
        "$day", if (ratings == Ratings()) null else TestData.dailyLog("$day", ratings = ratings), emptyList(), meals, emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), usualMeals = usual.toList(),
    )

    @Test
    fun `today is asked about from five o'clock on, or from the time of the reminder if that is earlier`() {
        fun begun(time: String, reminder: String? = null) = Evenings.hasBegun(at(time), TestData.ZONE, reminder?.let(LocalTime::parse))
        assertFalse(begun("16:59"))
        assertTrue(begun("17:00"))
        assertTrue(begun("17:00", reminder = "21:00"))
        assertFalse(begun("15:00", reminder = "15:30"))
        assertTrue(begun("15:30", reminder = "15:30"))
        assertFalse(begun("09:00", reminder = "08:00"), "a reminder in the morning is about the day before")
    }

    @Test
    fun `the form starts with as usual and the meals whose time has come`() {
        val usual = arrayOf(
            DayUsualMealDto(meal("breakfast", "08:00"), "entry"), DayUsualMealDto(meal("lunch", "12:30"), null, removed = true),
            DayUsualMealDto(meal("dinner", "18:30"), null), DayUsualMealDto(meal("late", "22:00"), null),
        )
        fun form(ratings: Ratings, time: String, waiting: EveningAnswer? = null) = EveningForm.of(day, day(ratings, *usual), emptyList(), waiting, at(time), TestData.ZONE, inCheckIn = false)
        val open = form(Ratings(), "20:00")
        assertEquals(Ratings(0, 0, 0), open.ratings)
        assertEquals(listOf("dinner", "late"), open.meals.map { it.id })
        assertEquals(setOf("dinner"), open.eaten)
        assertFalse(open.canClear)
        val part = form(Ratings(thirst = 1), "20:00")
        assertEquals(Ratings(1, 0, 0), part.ratings, "what was said already stays")
        val answered = form(Ratings(1, 0, 0), "23:00")
        assertEquals(emptySet(), answered.eaten, "left out when it was answered")
        assertTrue(answered.canClear)
        // Said already, but not saved yet: the form goes on from there.
        val waiting = form(Ratings(), "23:00", EveningAnswer("$day", Ratings(0, 1, 0), listOf(SeenUsualMealInput("late", 1)), listOf(Ratings()), 0))
        assertEquals(Triple(Ratings(0, 1, 0), Ratings(0, 1, 0), setOf("late")), Triple(waiting.seen, waiting.ratings, waiting.eaten))
        assertFalse(waiting.canClear, "nothing is stored that could be taken back")
    }

    @Test
    fun `without a connection the form has the meals the phone knows`() {
        val known = listOf(KnownMeal("breakfast", "Breakfast", "08:00", 1), KnownMeal("dinner", "Dinner", "18:30", 1))
        val form = EveningForm.of(day, null, known, null, at("12:00"), TestData.ZONE, inCheckIn = false)
        assertEquals(Triple(Ratings(), Ratings(0, 0, 0), known), Triple(form.seen, form.ratings, form.meals))
        assertEquals(setOf("breakfast"), form.eaten)
    }

    @Test
    fun `one tap enters a usual meal now, or at its usual time`() {
        val dinner = meal("dinner", "18:30")
        fun eaten(now: Long, date: LocalDate = day) = Evenings.eatenAt(dinner, date, now, TestData.ZONE)
        assertEquals(at("18:00"), eaten(at("18:00")))
        assertEquals(at("20:29"), eaten(at("20:29")))
        assertEquals(at("18:30"), eaten(at("20:30")), "entered long after it")
        assertEquals(at("18:30"), eaten(at("18:40", day.plusDays(1))), "another day")
    }

    @Test
    fun `an entry that stands for a usual meal says when it was`() {
        val entry = MealDto("entry", "$day", at("08:20"), "LARGE", null, null, listOf("food"), 1, 0, 0)
        val usual = arrayOf(DayUsualMealDto(meal("breakfast", "08:00"), "entry"), DayUsualMealDto(meal("dinner", "18:30"), null))
        assertEquals(mapOf("breakfast" to at("08:20")), Evenings.entries(day(Ratings(), *usual, meals = listOf(entry))))
    }

    @Test
    fun `only what was different is named`() {
        assertEquals(emptyList(), Ratings(0, 0, 0).differences())
        assertEquals(emptyList(), Ratings().differences())
        assertEquals(listOf(R.string.evening_more_thirst, R.string.evening_better_night, R.string.evening_more_complaints), Ratings(1, -1, 1).differences())
    }
}
