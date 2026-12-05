package app.khutru.ui.home

import app.khutru.core.calendar.BsDate
import java.time.LocalDate
import java.time.LocalTime
import app.khutru.ui.i18n.t

/**
 * Home's greeting. Special days first (Nepali New Year, the new fiscal year, payday), otherwise one for the time of
 * day, alternating day by day between the Nepali and the English way of saying it.
 */
object Greeting {
    fun of(date: LocalDate, time: LocalTime, paydayToday: Boolean): String {
        val bs = runCatching { BsDate.fromLocalDate(date) }.getOrNull()
        if (bs != null && bs.month == 1 && bs.day == 1) return t("Naya barsha {0}", bs.year)
        // Shrawan 1: Nepal's fiscal year starts.
        if (bs != null && bs.month == 4 && bs.day == 1) return t("New fiscal year")
        if (paydayToday) return t("Payday today")
        val nepali = date.toEpochDay() % 2 == 0L
        val h = time.hour
        return t(when {
            h in 4..10 -> if (nepali) "Subha prabhat" else "Good morning"
            h in 11..15 -> if (nepali) "Namaste" else "Good afternoon"
            h in 16..20 -> if (nepali) "Subha sandhya" else "Good evening"
            else -> if (nepali) "Subha ratri" else "Good night"
        })
    }
}
