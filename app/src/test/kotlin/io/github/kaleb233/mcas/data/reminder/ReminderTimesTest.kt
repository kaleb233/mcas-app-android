package io.github.kaleb233.mcas.data.reminder

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReminderTimesTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val friday = LocalDate.of(2026, 11, 20)
    private val evening = LocalTime.of(21, 0)

    private fun at(date: LocalDate, time: String) = LocalDateTime.of(date, LocalTime.parse(time)).atZone(zone).toInstant().toEpochMilli()

    private fun due(date: LocalDate, now: String, time: LocalTime = evening) = ReminderTimes.due(at(date, now), time, zone)

    private fun next(date: LocalDate, now: String, time: LocalTime = evening) = ReminderTimes.next(at(date, now), time, zone)

    @Test
    fun `asks in the evening and once more the next morning`() {
        assertEquals(Question(friday.minusDays(1), again = true), due(friday, "20:59"))
        assertEquals(at(friday, "21:00"), next(friday, "20:59"))
        assertEquals(Question(friday), due(friday, "21:00"))
        assertEquals(at(friday.plusDays(1), "09:00"), next(friday, "21:00"))
        assertEquals(Question(friday), due(friday.plusDays(1), "08:59"))
        assertEquals(Question(friday, again = true), due(friday.plusDays(1), "09:00"))
        assertEquals(at(friday.plusDays(1), "21:00"), next(friday.plusDays(1), "09:00"))
    }

    @Test
    fun `a time after midnight asks about the day that is over`() {
        val late = LocalTime.of(0, 30)
        assertEquals(Question(friday), due(friday.plusDays(1), "00:30", late))
        assertEquals(Question(friday, again = true), due(friday.plusDays(1), "09:00", late))
        assertEquals(at(friday.plusDays(2), "00:30"), next(friday.plusDays(1), "09:00", late))
    }

    @Test
    fun `a time in the morning asks about the day before, once`() {
        val morning = LocalTime.of(8, 0)
        assertFalse(ReminderTimes.asksAgain(morning))
        assertEquals(Question(friday), due(friday.plusDays(1), "08:00", morning))
        assertEquals(Question(friday), due(friday.plusDays(1), "23:59", morning))
        assertEquals(at(friday.plusDays(2), "08:00"), next(friday.plusDays(1), "08:00", morning))
    }

    @Test
    fun `whatever the time, one question follows the other`() {
        // Around both changes of the clock, too.
        for (start in listOf(friday, LocalDate.of(2026, 10, 24), LocalDate.of(2027, 3, 27))) {
            for (minutes in 0 until 24 * 60 step 15) {
                val time = LocalTime.of(minutes / 60, minutes % 60)
                var now = at(start, "12:00")
                val asked = mutableListOf<Question>()
                while (now < at(start.plusDays(4), "12:00")) {
                    now = ReminderTimes.next(now, time, zone)
                    asked += ReminderTimes.due(now, time, zone)
                }
                assertEquals(asked.sorted().distinct(), asked, "at $time from $start")
                assertEquals(if (ReminderTimes.asksAgain(time)) setOf(false, true) else setOf(false), asked.map { it.again }.toSet(), "at $time")
                assertTrue(asked.map { it.day }.distinct().zipWithNext().all { (a, b) -> b == a.plusDays(1) }, "every day at $time from $start")
            }
        }
    }

    @Test
    fun `the notification goes before its words are wrong`() {
        assertEquals(at(friday.plusDays(1), "05:00"), ReminderTimes.expires(friday, at(friday, "21:00"), zone), "today")
        assertEquals(at(friday.plusDays(2), "00:00"), ReminderTimes.expires(friday, at(friday.plusDays(1), "09:00"), zone), "yesterday")
    }
}
