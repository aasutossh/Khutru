package app.khutru.core.recurrence

import app.khutru.core.calendar.BsCalendar
import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.toBsDate
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY, CUSTOM_DAYS }

/**
 * A repeat rule. Every occurrence is computed from [anchor] (never from the previous occurrence), so clamping a
 * day to a short month does not drift: Jan 31 -> Feb 28 -> Mar 31.
 *
 * - DAILY / CUSTOM_DAYS: every [interval] days.
 * - WEEKLY: every [interval] weeks on [weekdays] (empty = the anchor's weekday). Weeks start on [weekStart] and
 *   are counted from the week containing the anchor; days before the anchor are skipped.
 * - MONTHLY: every [interval] months on the anchor's day of month, clamped to the month end. With
 *   [calendar] = BS the months are BS months (a 32 Asar anchor gives 31 Shrawan, then 32 Asar again).
 * - YEARLY: every [interval] years on the anchor's month and day (clamped), in the rule's calendar.
 *
 * [endDate] (inclusive) and [count] (total occurrences counting the anchor) both limit the series.
 * [calendar] only matters for MONTHLY and YEARLY.
 */
data class RecurrenceRule(
    val freq: Frequency,
    val anchor: LocalDate,
    val interval: Int = 1,
    val calendar: CalendarMode = CalendarMode.AD,
    val endDate: LocalDate? = null,
    val count: Int? = null,
    val weekdays: Set<DayOfWeek> = emptySet(),
    val weekStart: DayOfWeek = DayOfWeek.SUNDAY,
) {
    init {
        require(interval >= 1) { "interval must be >= 1, was $interval" }
        require(count == null || count >= 1) { "count must be >= 1, was $count" }
        require(endDate == null || !endDate.isBefore(anchor)) { "endDate $endDate is before anchor $anchor" }
        require(weekdays.isEmpty() || freq == Frequency.WEEKLY) { "weekdays only apply to WEEKLY rules" }
        if (calendar == CalendarMode.BS) anchor.toBsDate() // fails fast if the anchor is outside the BS table
    }
}

object Recurrence {
    /** All occurrences in [from]..[to] (inclusive), in order. */
    fun occurrences(rule: RecurrenceRule, from: LocalDate, to: LocalDate): List<LocalDate> {
        if (to.isBefore(from)) return emptyList()
        return series(rule, from).takeWhile { !it.isAfter(to) }.toList()
    }

    /** The first occurrence strictly after [date], or null if the series has ended. */
    fun nextAfter(rule: RecurrenceRule, date: LocalDate): LocalDate? = series(rule, date.plusDays(1)).firstOrNull()

    /** Occurrences on or after [from], in order, respecting end date and count. */
    fun series(rule: RecurrenceRule, from: LocalDate = rule.anchor): Sequence<LocalDate> {
        val all = when (rule.freq) {
            Frequency.DAILY, Frequency.CUSTOM_DAYS -> everyNDays(rule, from)
            Frequency.WEEKLY -> weekly(rule)
            Frequency.MONTHLY -> byIndex(rule) { k -> addMonths(rule, k.toLong() * rule.interval) }
            Frequency.YEARLY -> byIndex(rule) { k -> addMonths(rule, k.toLong() * rule.interval * 12) }
        }
        val bounded = rule.endDate?.let { end -> all.takeWhile { !it.isAfter(end) } } ?: all
        return bounded.dropWhile { it.isBefore(from) }
    }

    // DAILY with no count can skip straight to `from`; with a count we must count from the anchor.
    private fun everyNDays(rule: RecurrenceRule, from: LocalDate): Sequence<LocalDate> {
        val step = rule.interval.toLong()
        val startK = if (rule.count == null && from.isAfter(rule.anchor)) {
            Math.floorDiv(ChronoUnit.DAYS.between(rule.anchor, from) + step - 1, step)
        } else {
            0L
        }
        val seq = generateSequence(startK) { it + 1 }.map { rule.anchor.plusDays(it * step) }
        return rule.count?.let { seq.take(it) } ?: seq
    }

    private fun weekly(rule: RecurrenceRule): Sequence<LocalDate> {
        val days = rule.weekdays.ifEmpty { setOf(rule.anchor.dayOfWeek) }
        val back = Math.floorMod(rule.anchor.dayOfWeek.value - rule.weekStart.value, 7)
        val firstWeek = rule.anchor.minusDays(back.toLong())
        val seq = generateSequence(0L) { it + 1 }.flatMap { w ->
            val weekStart = firstWeek.plusWeeks(w * rule.interval)
            (0L until 7L).asSequence().map { weekStart.plusDays(it) }.filter { it.dayOfWeek in days }
        }.filter { !it.isBefore(rule.anchor) }
        return rule.count?.let { seq.take(it) } ?: seq
    }

    /** Occurrence k = [at] (k), stopping silently once a BS date would leave the supported table. */
    private fun byIndex(rule: RecurrenceRule, at: (Int) -> LocalDate?): Sequence<LocalDate> {
        val seq = generateSequence(0) { it + 1 }.map(at).takeWhile { it != null }.map { it!! }
        return rule.count?.let { seq.take(it) } ?: seq
    }

    private fun addMonths(rule: RecurrenceRule, months: Long): LocalDate? = when (rule.calendar) {
        CalendarMode.AD -> rule.anchor.plusMonths(months)
        CalendarMode.BS -> {
            val a = rule.anchor.toBsDate()
            val total = a.year.toLong() * 12 + (a.month - 1) + months
            val y = Math.floorDiv(total, 12L)
            if (y > BsCalendar.MAX_YEAR) null else BsDate.withClampedDay(y.toInt(), Math.floorMod(total, 12L).toInt() + 1, a.day).toLocalDate()
        }
    }
}
