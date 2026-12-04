package app.khutru.ui.home

import app.khutru.core.calendar.BsDate
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GreetingTest {
    private val even = LocalDate.ofEpochDay(20_000) // epoch day even: the Nepali greeting
    private val odd = even.plusDays(1)

    @Test fun timeOfDayAlternatesNepaliAndEnglish() {
        val plain = generateSequence(even) { it.plusDays(2) }.first { val b = BsDate.fromLocalDate(it); !(b.day == 1 && b.month in setOf(1, 4)) }
        assertEquals("Subha prabhat", Greeting.of(plain, LocalTime.of(7, 0), false))
        assertEquals("Namaste", Greeting.of(plain, LocalTime.of(13, 0), false))
        assertEquals("Subha sandhya", Greeting.of(plain, LocalTime.of(18, 0), false))
        assertEquals("Subha ratri", Greeting.of(plain, LocalTime.of(23, 0), false))
        val next = plain.plusDays(1)
        assertEquals("Good morning", Greeting.of(next, LocalTime.of(7, 0), false))
        assertEquals("Good night", Greeting.of(next, LocalTime.of(2, 0), false))
        assertTrue(even.toEpochDay() % 2 == 0L && odd.toEpochDay() % 2 == 1L)
    }

    @Test fun specialDaysComeFirst() {
        val newYear = BsDate(2083, 1, 1).toLocalDate()
        assertEquals("Naya barsha 2083", Greeting.of(newYear, LocalTime.of(9, 0), paydayToday = true))
        assertEquals("New fiscal year", Greeting.of(BsDate(2083, 4, 1).toLocalDate(), LocalTime.of(9, 0), false))
        val plain = BsDate(2083, 8, 18).toLocalDate()
        assertEquals("Payday today", Greeting.of(plain, LocalTime.of(9, 0), paydayToday = true))
    }
}
