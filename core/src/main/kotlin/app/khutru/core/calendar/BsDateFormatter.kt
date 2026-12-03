package app.khutru.core.calendar

import java.time.LocalDate

/**
 * Pattern formatter for [BsDate].
 *
 * Tokens: `yyyy` year, `yy` two-digit year, `MMMM` month name, `MMM` short month name (English only; Nepali
 * uses the full name), `MM` zero-padded month, `M` month, `dd` zero-padded day, `d` day, `EEEE` weekday,
 * `EEE` short weekday. Text in single quotes is literal (`''` is a quote); other characters are copied as-is.
 *
 * Examples: `d MMMM yyyy` -> "15 Shrawan 2082", `yyyy-MM-dd` -> "2082-04-15",
 * `yyyy MMMM d` with [CalendarLanguage.NE] and Devanagari digits -> "२०८२ साउन १५".
 */
class BsDateFormatter private constructor(
    private val parts: List<Part>,
    val language: CalendarLanguage,
    val devanagariDigits: Boolean,
) {
    private sealed interface Part {
        data class Literal(val text: String) : Part
        data class Field(val letter: Char, val width: Int) : Part
    }

    fun format(date: BsDate): String = buildString {
        for (p in parts) {
            when (p) {
                is Part.Literal -> append(p.text)
                is Part.Field -> append(field(date, p))
            }
        }
    }

    fun format(date: LocalDate): String = format(date.toBsDate())

    private fun field(date: BsDate, f: Part.Field): String = when (f.letter) {
        'y' -> number(if (f.width == 2) date.year % 100 else date.year, if (f.width == 2) 2 else f.width)
        'M' -> when {
            f.width >= 4 -> BsNames.monthName(date.month, language)
            f.width == 3 -> BsNames.monthName(date.month, language, short = true)
            else -> number(date.month, f.width)
        }
        'd' -> number(date.day, f.width)
        'E' -> BsNames.weekdayName(date.dayOfWeek, language, short = f.width < 4)
        else -> error("unreachable")
    }

    private fun number(value: Int, width: Int): String {
        val s = value.toString().padStart(width, '0')
        return if (devanagariDigits) Devanagari.toDevanagariDigits(s) else s
    }

    fun withLanguage(language: CalendarLanguage) = BsDateFormatter(parts, language, devanagariDigits)

    fun withDevanagariDigits(enabled: Boolean) = BsDateFormatter(parts, language, enabled)

    companion object {
        private const val LETTERS = "yMdE"

        fun ofPattern(
            pattern: String,
            language: CalendarLanguage = CalendarLanguage.EN,
            devanagariDigits: Boolean = language == CalendarLanguage.NE,
        ): BsDateFormatter = BsDateFormatter(parse(pattern), language, devanagariDigits)

        /** "15 Shrawan 2082" */
        val LONG: BsDateFormatter = ofPattern("d MMMM yyyy")

        /** "2082-04-15" */
        val ISO: BsDateFormatter = ofPattern("yyyy-MM-dd")

        /** "२०८२ साउन १५" */
        val NEPALI_LONG: BsDateFormatter = ofPattern("yyyy MMMM d", CalendarLanguage.NE)

        private fun parse(pattern: String): List<Part> {
            val parts = mutableListOf<Part>()
            val literal = StringBuilder()
            fun flush() {
                if (literal.isNotEmpty()) parts += Part.Literal(literal.toString()).also { literal.clear() }
            }
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                when {
                    c == '\'' -> {
                        if (i + 1 < pattern.length && pattern[i + 1] == '\'') {
                            literal.append('\''); i += 2; continue
                        }
                        i++
                        while (true) {
                            require(i < pattern.length) { "Unterminated quote in pattern '$pattern'" }
                            if (pattern[i] == '\'') {
                                if (i + 1 < pattern.length && pattern[i + 1] == '\'') {
                                    literal.append('\''); i += 2; continue
                                }
                                i++
                                break
                            }
                            literal.append(pattern[i]); i++
                        }
                    }
                    c in LETTERS -> {
                        var j = i
                        while (j < pattern.length && pattern[j] == c) j++
                        val width = j - i
                        require(c != 'y' || width == 2 || width == 4) { "Year must be 'yy' or 'yyyy' in '$pattern'" }
                        require(c != 'E' || width >= 3) { "Weekday must be 'EEE' or 'EEEE' in '$pattern'" }
                        require(c != 'd' || width <= 2) { "Day must be 'd' or 'dd' in '$pattern'" }
                        flush()
                        parts += Part.Field(c, width)
                        i = j
                    }
                    c.isLetter() && c.code < 128 -> throw IllegalArgumentException("Unknown pattern letter '$c' in '$pattern'")
                    else -> {
                        literal.append(c); i++
                    }
                }
            }
            flush()
            return parts
        }
    }
}
