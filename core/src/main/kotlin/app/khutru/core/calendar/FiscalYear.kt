package app.khutru.core.calendar

import java.time.LocalDate
import java.time.MonthDay

/** When a fiscal year starts. */
sealed interface FiscalYearStart {
    /** Nepal: 1 Shrawan (BS month 4). Label "2082/83". */
    data object NepalBs : FiscalYearStart

    /**
     * Gregorian start day, e.g. `MonthDay.of(1, 1)` (calendar year, label "2025") or `MonthDay.of(4, 1)`
     * (label "2025/26"). Feb 29 is not allowed. The year in the label is the AD year the fiscal year starts in.
     */
    data class Gregorian(val start: MonthDay) : FiscalYearStart {
        init {
            require(start != MonthDay.of(2, 29)) { "A fiscal year cannot start on Feb 29" }
        }

        companion object {
            val CALENDAR_YEAR = Gregorian(MonthDay.of(1, 1))
        }
    }
}

/**
 * One fiscal year. [startYear] is the BS year (Nepal) or AD year (Gregorian) in which it starts.
 * [start] and [endInclusive] are AD dates.
 */
data class FiscalYear(val startYear: Int, val config: FiscalYearStart) {
    val start: LocalDate
    val endInclusive: LocalDate

    init {
        when (config) {
            FiscalYearStart.NepalBs -> {
                require(startYear in BsCalendar.MIN_YEAR until BsCalendar.MAX_YEAR) {
                    "Nepal FY $startYear outside supported range ${BsCalendar.MIN_YEAR}..${BsCalendar.MAX_YEAR - 1}"
                }
                start = BsDate(startYear, SHRAWAN, 1).toLocalDate()
                endInclusive = BsDate(startYear + 1, SHRAWAN, 1).toLocalDate().minusDays(1)
            }
            is FiscalYearStart.Gregorian -> {
                start = config.start.atYear(startYear)
                endInclusive = config.start.atYear(startYear + 1).minusDays(1)
            }
        }
    }

    /** "2082/83" (Nepal), "2025" (Gregorian starting Jan 1) or "2025/26" (other Gregorian starts). */
    val label: String
        get() = if (config == FiscalYearStart.Gregorian.CALENDAR_YEAR) {
            startYear.toString()
        } else {
            "$startYear/${((startYear + 1) % 100).toString().padStart(2, '0')}"
        }

    val range: DateRange get() = DateRange(start, endInclusive)

    val lengthInDays: Int get() = range.days

    operator fun contains(date: LocalDate): Boolean = date in range

    fun next(): FiscalYear = FiscalYear(startYear + 1, config)

    fun previous(): FiscalYear = FiscalYear(startYear - 1, config)

    override fun toString(): String = "FY $label ($start..$endInclusive)"

    companion object {
        const val SHRAWAN = 4

        /** The fiscal year containing [date]. Nepal FYs are supported for BS 1970/71 .. 2099/00. */
        fun of(date: LocalDate, config: FiscalYearStart = FiscalYearStart.NepalBs): FiscalYear = when (config) {
            FiscalYearStart.NepalBs -> {
                val bs = date.toBsDate()
                FiscalYear(if (bs.month >= SHRAWAN) bs.year else bs.year - 1, config)
            }
            is FiscalYearStart.Gregorian -> {
                val startThisYear = config.start.atYear(date.year)
                FiscalYear(if (date >= startThisYear) date.year else date.year - 1, config)
            }
        }

        fun of(date: BsDate): FiscalYear = of(date.toLocalDate(), FiscalYearStart.NepalBs)
    }
}
