package app.khutru.core.calendar

import java.time.DayOfWeek

enum class CalendarLanguage { EN, NE }

/** Converts between ASCII digits and Devanagari digits (०-९). Other characters pass through unchanged. */
object Devanagari {
    private const val ZERO = '०'

    fun toDevanagariDigits(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in '0'..'9') ZERO + (c - '0') else c)
    }

    fun toLatinDigits(text: String): String = buildString(text.length) {
        for (c in text) append(if (c in ZERO..'९') '0' + (c - ZERO) else c)
    }

    fun format(number: Long): String = toDevanagariDigits(number.toString())

    fun format(number: Int): String = format(number.toLong())
}

/** Month and weekday names. Month index is 1-based (1 = Baisakh). */
object BsNames {
    private val monthsEn = listOf(
        "Baisakh", "Jestha", "Asar", "Shrawan", "Bhadra", "Asoj",
        "Kartik", "Mangsir", "Poush", "Magh", "Falgun", "Chaitra",
    )
    private val monthsEnShort = listOf("Bai", "Jes", "Asa", "Shr", "Bha", "Aso", "Kar", "Man", "Pou", "Mag", "Fal", "Cha")
    private val monthsNe = listOf(
        "बैशाख", "जेठ", "असार", "साउन", "भदौ", "असोज",
        "कात्तिक", "मंसिर", "पुस", "माघ", "फागुन", "चैत",
    )

    // Index 0 = Sunday, the first day of the week in Nepal.
    private val weekdaysEn = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    private val weekdaysEnShort = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    private val weekdaysNe = listOf("आइतबार", "सोमबार", "मङ्गलबार", "बुधबार", "बिहिबार", "शुक्रबार", "शनिबार")
    private val weekdaysNeShort = listOf("आइत", "सोम", "मङ्गल", "बुध", "बिहि", "शुक्र", "शनि")

    fun monthName(month: Int, language: CalendarLanguage = CalendarLanguage.EN, short: Boolean = false): String {
        require(month in 1..12) { "month must be in 1..12, was $month" }
        return when (language) {
            CalendarLanguage.EN -> if (short) monthsEnShort[month - 1] else monthsEn[month - 1]
            CalendarLanguage.NE -> monthsNe[month - 1]
        }
    }

    fun weekdayName(day: DayOfWeek, language: CalendarLanguage = CalendarLanguage.EN, short: Boolean = false): String {
        val i = day.value % 7 // Sunday -> 0
        return when (language) {
            CalendarLanguage.EN -> if (short) weekdaysEnShort[i] else weekdaysEn[i]
            CalendarLanguage.NE -> if (short) weekdaysNeShort[i] else weekdaysNe[i]
        }
    }
}
