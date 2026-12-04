package app.khutru.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate

/** Which calendar the user sees and in which "month"/"year" buckets are cut. Dates are always stored in AD. */
enum class CalendarMode { AD, BS }

/**
 * A Bikram Sambat date. [month] is 1..12 (1 = Baisakh), [day] is 1..29–32 depending on the month.
 * Only dates inside [BsCalendar.MIN_YEAR]..[BsCalendar.MAX_YEAR] can be constructed.
 */
data class BsDate(val year: Int, val month: Int, val day: Int) : Comparable<BsDate> {
    init {
        require(year in BsCalendar.MIN_YEAR..BsCalendar.MAX_YEAR) {
            "BS year $year outside supported range ${BsCalendar.MIN_YEAR}..${BsCalendar.MAX_YEAR}"
        }
        require(month in 1..12) { "BS month must be in 1..12, was $month" }
        val len = BsCalendar.daysInMonth(year, month)
        require(day in 1..len) { "BS day must be in 1..$len for $year-$month, was $day" }
    }

    fun toLocalDate(): LocalDate = LocalDate.ofEpochDay(toEpochDay())

    fun toEpochDay(): Long = BsCalendar.epochDayOf(year, month, day)

    fun lengthOfMonth(): Int = BsCalendar.daysInMonth(year, month)

    fun lengthOfYear(): Int = BsCalendar.daysInYear(year)

    val dayOfWeek: DayOfWeek get() = toLocalDate().dayOfWeek

    /** 1-based day number within the BS year. */
    val dayOfYear: Int get() = (toEpochDay() - BsCalendar.epochDayOf(year, 1, 1)).toInt() + 1

    fun plusDays(days: Long): BsDate = fromEpochDay(toEpochDay() + days)

    /** Adds BS months; the day is clamped to the target month's length (e.g. 32 Asar + 1 month = 31 Shrawan). */
    fun plusMonths(months: Long): BsDate {
        val total = year.toLong() * 12 + (month - 1) + months
        val y = Math.floorDiv(total, 12L).toInt()
        val m = Math.floorMod(total, 12L).toInt() + 1
        return withClampedDay(y, m, day)
    }

    /** Adds BS years; the day is clamped to the target month's length. */
    fun plusYears(years: Long): BsDate = withClampedDay(Math.addExact(year, years.toInt()), month, day)

    fun withDayOfMonth(day: Int): BsDate = BsDate(year, month, day)

    fun firstDayOfMonth(): BsDate = BsDate(year, month, 1)

    fun lastDayOfMonth(): BsDate = BsDate(year, month, lengthOfMonth())

    override fun compareTo(other: BsDate): Int = compareValuesBy(this, other, BsDate::year, BsDate::month, BsDate::day)

    /** ISO-like "2082-04-15". */
    override fun toString(): String = "%04d-%02d-%02d".format(java.util.Locale.ROOT, year, month, day)

    companion object {
        val MIN: BsDate get() = BsDate(BsCalendar.MIN_YEAR, 1, 1)
        val MAX: BsDate get() = BsDate(BsCalendar.MAX_YEAR, 12, BsCalendar.daysInMonth(BsCalendar.MAX_YEAR, 12))

        fun fromLocalDate(date: LocalDate): BsDate = fromEpochDay(date.toEpochDay())

        fun fromEpochDay(epochDay: Long): BsDate = BsCalendar.fromEpochDay(epochDay)

        /** Builds a date, clamping [day] to the month length (e.g. day 32 in a 30-day month gives day 30). */
        fun withClampedDay(year: Int, month: Int, day: Int): BsDate {
            require(day >= 1) { "day must be >= 1, was $day" }
            return BsDate(year, month, minOf(day, BsCalendar.daysInMonth(year, month)))
        }

        /** Parses "2082-04-15" (also accepts "/" separators and Devanagari digits). */
        fun parse(text: String): BsDate {
            val parts = Devanagari.toLatinDigits(text.trim()).split('-', '/')
            require(parts.size == 3) { "Expected yyyy-MM-dd, was '$text'" }
            val (y, m, d) = parts.map { it.toIntOrNull() ?: throw IllegalArgumentException("Bad BS date '$text'") }
            return BsDate(y, m, d)
        }
    }
}

fun LocalDate.toBsDate(): BsDate = BsDate.fromLocalDate(this)
