package app.khutru.core.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Inclusive range of AD dates. */
data class DateRange(val start: LocalDate, val endInclusive: LocalDate) : Iterable<LocalDate> {
    init {
        require(!endInclusive.isBefore(start)) { "endInclusive $endInclusive is before start $start" }
    }

    /** Number of days in the range, both ends included. */
    val days: Int get() = (ChronoUnit.DAYS.between(start, endInclusive) + 1).toInt()

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(endInclusive)

    fun shiftDays(days: Long): DateRange = DateRange(start.plusDays(days), endInclusive.plusDays(days))

    /** The overlap with [other], or null if they do not overlap. */
    fun intersect(other: DateRange): DateRange? {
        val s = maxOf(start, other.start)
        val e = minOf(endInclusive, other.endInclusive)
        return if (s.isAfter(e)) null else DateRange(s, e)
    }

    override fun iterator(): Iterator<LocalDate> = generateSequence(start) { d ->
        d.plusDays(1).takeIf { !it.isAfter(endInclusive) }
    }.iterator()

    companion object {
        fun single(date: LocalDate) = DateRange(date, date)
    }
}

enum class PeriodType { DAY, WEEK, MONTH, QUARTER, FISCAL_YEAR, YEAR }

/** A calendar bucket (one BS/AD month, one week, ...). */
data class Period(val type: PeriodType, val range: DateRange) {
    val start: LocalDate get() = range.start
    val endInclusive: LocalDate get() = range.endInclusive
    val days: Int get() = range.days
}

enum class RangePreset {
    TODAY, YESTERDAY, THIS_WEEK, LAST_WEEK, THIS_MONTH, LAST_MONTH, THIS_QUARTER, LAST_QUARTER,
    THIS_FISCAL_YEAR, LAST_FISCAL_YEAR, THIS_YEAR, LAST_YEAR,
}

/**
 * Period maths for reports in a given [mode]. Months, quarters and years follow the chosen calendar (a BS month
 * has 29–32 days). Weeks start on [weekStart] (Nepal: Sunday). Fiscal years follow [fiscalYearStart] in both
 * modes. Quarters are 3-month blocks of the mode's calendar aligned to the fiscal-year start month: in BS mode
 * with the Nepal FY they start Shrawan, Kartik, Magh and Baisakh; in AD mode with a Gregorian FY they start in
 * the FY start month (the start day is ignored); in AD mode with the Nepal FY they are calendar quarters.
 */
class PeriodCalculator(
    val mode: CalendarMode,
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
    val fiscalYearStart: FiscalYearStart =
        if (mode == CalendarMode.BS) FiscalYearStart.NepalBs else FiscalYearStart.Gregorian.CALENDAR_YEAR,
) {
    /** 0-based month of the mode's year where quarters begin. */
    private val quarterOffset: Int = when {
        mode == CalendarMode.BS -> if (fiscalYearStart == FiscalYearStart.NepalBs) FiscalYear.SHRAWAN - 1 else 0
        fiscalYearStart is FiscalYearStart.Gregorian -> fiscalYearStart.start.monthValue - 1
        else -> 0
    }

    fun periodContaining(date: LocalDate, type: PeriodType): Period = Period(
        type,
        when (type) {
            PeriodType.DAY -> DateRange.single(date)
            PeriodType.WEEK -> {
                val back = Math.floorMod(date.dayOfWeek.value - weekStart.value, 7)
                val s = date.minusDays(back.toLong())
                DateRange(s, s.plusDays(6))
            }
            PeriodType.MONTH -> monthRange(monthIndex(date))
            PeriodType.QUARTER -> {
                val first = Math.floorDiv(monthIndex(date) - quarterOffset, 3) * 3 + quarterOffset
                DateRange(monthRange(first).start, monthRange(first + 2).endInclusive)
            }
            PeriodType.YEAR -> {
                val first = Math.floorDiv(monthIndex(date), 12) * 12
                DateRange(monthRange(first).start, monthRange(first + 11).endInclusive)
            }
            PeriodType.FISCAL_YEAR -> FiscalYear.of(date, fiscalYearStart).range
        },
    )

    fun next(period: Period): Period = periodContaining(period.endInclusive.plusDays(1), period.type)

    fun previous(period: Period): Period = periodContaining(period.start.minusDays(1), period.type)

    /** Number of days in [period] (a BS month gives 29–32). */
    fun daysIn(period: Period): Int = period.days

    /**
     * The [type] buckets covering [range], in order. Buckets are whole periods (the first and last may extend
     * past the range) unless [clip] is true, in which case they are cut to the range.
     */
    fun buckets(range: DateRange, type: PeriodType, clip: Boolean = false): List<Period> {
        val out = mutableListOf<Period>()
        var p = periodContaining(range.start, type)
        while (!p.start.isAfter(range.endInclusive)) {
            out += if (clip) Period(type, p.range.intersect(range)!!) else p
            p = next(p)
        }
        return out
    }

    fun resolve(preset: RangePreset, today: LocalDate): DateRange = when (preset) {
        RangePreset.TODAY -> DateRange.single(today)
        RangePreset.YESTERDAY -> DateRange.single(today.minusDays(1))
        RangePreset.THIS_WEEK -> periodContaining(today, PeriodType.WEEK).range
        RangePreset.LAST_WEEK -> previous(periodContaining(today, PeriodType.WEEK)).range
        RangePreset.THIS_MONTH -> periodContaining(today, PeriodType.MONTH).range
        RangePreset.LAST_MONTH -> previous(periodContaining(today, PeriodType.MONTH)).range
        RangePreset.THIS_QUARTER -> periodContaining(today, PeriodType.QUARTER).range
        RangePreset.LAST_QUARTER -> previous(periodContaining(today, PeriodType.QUARTER)).range
        RangePreset.THIS_FISCAL_YEAR -> periodContaining(today, PeriodType.FISCAL_YEAR).range
        RangePreset.LAST_FISCAL_YEAR -> previous(periodContaining(today, PeriodType.FISCAL_YEAR)).range
        RangePreset.THIS_YEAR -> periodContaining(today, PeriodType.YEAR).range
        RangePreset.LAST_YEAR -> previous(periodContaining(today, PeriodType.YEAR)).range
    }

    /** A custom range; [start] and [endInclusive] may be given in either order. */
    fun custom(start: LocalDate, endInclusive: LocalDate): DateRange =
        if (endInclusive.isBefore(start)) DateRange(endInclusive, start) else DateRange(start, endInclusive)

    /**
     * The comparison range immediately before [range]: the previous fiscal year if [range] is a fiscal year,
     * the same number of whole months before it if it is made of whole months of the mode's calendar,
     * otherwise the same number of days before it.
     */
    fun previousPeriod(range: DateRange): DateRange {
        exactFiscalYear(range)?.let { return it.previous().range }
        wholeMonths(range)?.let { (first, last) ->
            val n = last - first + 1
            return DateRange(monthRange(first - n).start, monthRange(last - n).endInclusive)
        }
        return range.shiftDays(-range.days.toLong())
    }

    /**
     * The same period one year earlier in the mode's calendar: previous fiscal year for a fiscal year, the same
     * whole months a year earlier for whole-month ranges (so a 32-day BS month maps to the whole 31-day month),
     * otherwise both ends moved back one year with the day clamped to the month length.
     */
    fun samePeriodLastYear(range: DateRange): DateRange {
        exactFiscalYear(range)?.let { return it.previous().range }
        wholeMonths(range)?.let { (first, last) ->
            return DateRange(monthRange(first - 12).start, monthRange(last - 12).endInclusive)
        }
        return DateRange(minusOneYear(range.start), minusOneYear(range.endInclusive))
    }

    private fun minusOneYear(date: LocalDate): LocalDate = when (mode) {
        CalendarMode.AD -> date.minusYears(1)
        CalendarMode.BS -> date.toBsDate().plusYears(-1).toLocalDate()
    }

    private fun exactFiscalYear(range: DateRange): FiscalYear? {
        val fy = FiscalYear.of(range.start, fiscalYearStart)
        return fy.takeIf { it.start == range.start && it.endInclusive == range.endInclusive }
    }

    /** First and last month index if [range] is exactly a run of whole months, else null. */
    private fun wholeMonths(range: DateRange): Pair<Int, Int>? {
        val first = monthIndex(range.start)
        val last = monthIndex(range.endInclusive)
        val ok = monthRange(first).start == range.start && monthRange(last).endInclusive == range.endInclusive
        return if (ok) first to last else null
    }

    /** Months since year 0 of the mode's calendar: year * 12 + (month - 1). */
    private fun monthIndex(date: LocalDate): Int = when (mode) {
        CalendarMode.AD -> date.year * 12 + date.monthValue - 1
        CalendarMode.BS -> date.toBsDate().let { it.year * 12 + it.month - 1 }
    }

    private fun monthRange(index: Int): DateRange {
        val y = Math.floorDiv(index, 12)
        val m = Math.floorMod(index, 12) + 1
        return when (mode) {
            CalendarMode.AD -> YearMonth.of(y, m).let { DateRange(it.atDay(1), it.atEndOfMonth()) }
            CalendarMode.BS -> {
                val first = BsDate(y, m, 1)
                DateRange(first.toLocalDate(), first.lastDayOfMonth().toLocalDate())
            }
        }
    }
}
