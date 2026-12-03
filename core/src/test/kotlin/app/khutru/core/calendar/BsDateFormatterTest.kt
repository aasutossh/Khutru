package app.khutru.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BsDateFormatterTest {
    private val date = BsDate(2082, 4, 15) // AD 2025-07-31, Thursday

    @Test fun presets() {
        assertEquals("15 Shrawan 2082", BsDateFormatter.LONG.format(date))
        assertEquals("2082-04-15", BsDateFormatter.ISO.format(date))
        assertEquals("२०८२ साउन १५", BsDateFormatter.NEPALI_LONG.format(date))
        assertEquals("15 Shrawan 2082", BsDateFormatter.LONG.format(LocalDate.parse("2025-07-31")))
    }

    @Test fun tokens() {
        assertEquals("Thursday, 15 Shr 82", BsDateFormatter.ofPattern("EEEE, d MMM yy").format(date))
        assertEquals("Mon 4/5", BsDateFormatter.ofPattern("EEE M/d").format(BsDate(2082, 4, 5)))
        assertEquals("05.04.2082", BsDateFormatter.ofPattern("dd.MM.yyyy").format(BsDate(2082, 4, 5)))
        assertEquals("बिहिबार, साउन १५", BsDateFormatter.ofPattern("EEEE, MMMM d", CalendarLanguage.NE).format(date))
        assertEquals("साउन 15", BsDateFormatter.ofPattern("MMMM d", CalendarLanguage.NE, devanagariDigits = false).format(date))
        assertEquals("१५ Shrawan", BsDateFormatter.ofPattern("d MMMM", devanagariDigits = true).format(date))
        assertEquals("Day 15 o'clock", BsDateFormatter.ofPattern("'Day' d 'o''clock'").format(date))
        assertEquals("२०८२-०४-१५", BsDateFormatter.ISO.withDevanagariDigits(true).format(date))
        assertEquals("15 साउन 2082", BsDateFormatter.LONG.withLanguage(CalendarLanguage.NE).format(date))
    }

    @Test fun badPatterns() {
        assertFailsWith<IllegalArgumentException> { BsDateFormatter.ofPattern("yyy") }
        assertFailsWith<IllegalArgumentException> { BsDateFormatter.ofPattern("EE") }
        assertFailsWith<IllegalArgumentException> { BsDateFormatter.ofPattern("ddd") }
        assertFailsWith<IllegalArgumentException> { BsDateFormatter.ofPattern("'open") }
        assertFailsWith<IllegalArgumentException> { BsDateFormatter.ofPattern("yyyy-MM-dd HH") }
    }

    @Test fun monthNames() {
        assertEquals(
            listOf("Baisakh", "Jestha", "Asar", "Shrawan", "Bhadra", "Asoj", "Kartik", "Mangsir", "Poush", "Magh", "Falgun", "Chaitra"),
            (1..12).map { BsNames.monthName(it) },
        )
        assertEquals("बैशाख", BsNames.monthName(1, CalendarLanguage.NE))
        assertEquals("चैत", BsNames.monthName(12, CalendarLanguage.NE))
        assertFailsWith<IllegalArgumentException> { BsNames.monthName(13) }
    }

    @Test fun weekdayNames() {
        assertEquals("Sunday", BsNames.weekdayName(DayOfWeek.SUNDAY))
        assertEquals("Sat", BsNames.weekdayName(DayOfWeek.SATURDAY, short = true))
        assertEquals("आइतबार", BsNames.weekdayName(DayOfWeek.SUNDAY, CalendarLanguage.NE))
        assertEquals("शनि", BsNames.weekdayName(DayOfWeek.SATURDAY, CalendarLanguage.NE, short = true))
    }

    @Test fun devanagariDigits() {
        assertEquals("०१२३४५६७८९", Devanagari.toDevanagariDigits("0123456789"))
        assertEquals("Rs. १,२३४.५०", Devanagari.toDevanagariDigits("Rs. 1,234.50"))
        assertEquals("0123456789", Devanagari.toLatinDigits("०१२३४५६७८९"))
        assertEquals("-२०८२", Devanagari.format(-2082))
    }
}
