package app.khutru.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import app.khutru.core.calendar.BsDateFormatter
import app.khutru.core.calendar.CalendarLanguage
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.toBsDate
import app.khutru.core.money.Currencies
import app.khutru.core.money.Currency
import app.khutru.core.money.FormatOptions
import app.khutru.core.money.MoneyFormatter
import app.khutru.settings.DisplaySettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Formatting rules for the whole UI, driven by DisplaySettings. */
class Display(val settings: DisplaySettings) {
    val zone: ZoneId = ZoneId.systemDefault()
    val home: Currency = Currencies.find(settings.homeCurrency) ?: Currencies.NPR
    private val lang = if (settings.nepaliLanguage) CalendarLanguage.NE else CalendarLanguage.EN
    private val digits = settings.devanagariDigits
    private val bsLong = BsDateFormatter.ofPattern("d MMMM yyyy", lang, digits)
    // Full Nepali month names: "16 Man" reads badly, and the names are short anyway.
    private val bsShort = BsDateFormatter.ofPattern("d MMMM", lang, digits)
    private val bsMonth = BsDateFormatter.ofPattern("MMMM yyyy", lang, digits)
    private val bsDay = BsDateFormatter.ofPattern("EEEE, d MMMM", lang, digits)
    // AD dates in Nepali use the phone's Nepali names (जनवरी, आइतबार); digits follow the digits setting.
    private val adLocale = if (settings.nepaliLanguage) Locale.forLanguageTag("ne-NP") else Locale.ENGLISH
    private val adLongF = DateTimeFormatter.ofPattern("d MMM yyyy", adLocale)
    private val adShortF = DateTimeFormatter.ofPattern("d MMM", adLocale)
    private val adMonthF = DateTimeFormatter.ofPattern("MMMM yyyy", adLocale)
    private val adDayF = DateTimeFormatter.ofPattern("EEEE, d MMMM", adLocale)
    private val bsWeekday = BsDateFormatter.ofPattern("EEEE", lang, digits)
    private val adWeekdayF = DateTimeFormatter.ofPattern("EEEE", adLocale)
    private fun DateTimeFormatter.ad(d: LocalDate): String = digitsOf(format(d))
    /** ASCII or Devanagari digits as set (a Nepali-locale formatter may already give Devanagari ones). */
    private fun digitsOf(s: String): String =
        if (digits) app.khutru.core.calendar.Devanagari.toDevanagariDigits(s) else app.khutru.core.calendar.Devanagari.toLatinDigits(s)

    fun currency(code: String?): Currency = code?.let { Currencies.find(it) } ?: home

    fun money(minor: Long, currency: Currency = home, compact: Boolean = false, showSymbol: Boolean = true): String {
        val s = MoneyFormatter.format(minor, currency, FormatOptions(
            showSymbol = showSymbol, hideZeroDecimals = true, compact = compact,
            devanagariDigits = digits, masked = settings.privacyMode,
        ))
        if (!settings.nepaliLanguage) return s
        // In Nepali: रु. for rupees, and short amounts as हजार / लाख / करोड ("रु. १.२ लाख").
        var n = if (currency.code == "NPR") s.replace("Rs.", "रु.") else s
        if (compact) n = n.replace(Regex("(?<=[0-9०-९])(Cr|L|K)\\b")) { m ->
            when (m.value) { "Cr" -> " करोड"; "L" -> " लाख"; else -> " हजार" }
        }
        return n
    }

    /**
     * A share as a whole percentage ("38%", or "+12%" with [signed]), in the app's digits: never the phone's, which in
     * Nepali would mix ३८% with Rs. 25,000.
     */
    fun percent(fraction: Double, signed: Boolean = false): String {
        val v = Math.round(fraction * 100)
        val s = (if (signed && v > 0) "+" else "") + v + "%"
        return if (digits) app.khutru.core.calendar.Devanagari.toDevanagariDigits(s) else s
    }

    /** Clock time, e.g. "2:05 PM" (in the app's digits). */
    fun time(t: java.time.LocalTime): String {
        val s = t.format(timeFmt).let { if (settings.nepaliLanguage) it.replace("AM", "बिहान").replace("PM", "बेलुका") else it }
        return if (digits) app.khutru.core.calendar.Devanagari.toDevanagariDigits(s) else s
    }
    fun time(epochMs: Long): String = time(Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime())
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    fun localDate(epochMs: Long): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    fun date(epochMs: Long): String = date(localDate(epochMs))
    fun date(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) bsLong.format(d.toBsDate()) else adLongF.ad(d)
    fun shortDate(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) bsShort.format(d.toBsDate()) else adShortF.ad(d)
    fun month(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) bsMonth.format(d.toBsDate()) else adMonthF.ad(d)
    /** The year [d] falls in ("2082" BS or "2025" AD), in the app's digits. */
    fun year(d: LocalDate): String = (if (settings.calendar == CalendarMode.BS) d.toBsDate().year else d.year).toString()
        .let { if (digits) app.khutru.core.calendar.Devanagari.toDevanagariDigits(it) else it }

    private val bsDayMonth = BsDateFormatter.ofPattern("d MMMM", lang, digits)
    private val bsDayOnly = BsDateFormatter.ofPattern("d", lang, digits)
    private val adDayMonth = DateTimeFormatter.ofPattern("d MMMM", adLocale)

    /** "10 – 25 Mangsir 2083", "28 Kartik – 5 Mangsir 2083", or the single date. */
    fun range(a: LocalDate, b: LocalDate): String {
        if (a == b) return date(a)
        val bs = settings.calendar == CalendarMode.BS
        val sameMonth = month(a) == month(b)
        val sameYear = if (bs) a.toBsDate().year == b.toBsDate().year else a.year == b.year
        val first = when {
            sameMonth -> if (bs) bsDayOnly.format(a.toBsDate()) else a.dayOfMonth.toString()
            sameYear -> if (bs) bsDayMonth.format(a.toBsDate()) else adDayMonth.ad(a)
            else -> date(a)
        }
        return "$first – " + date(b)
    }

    /** First and last day of the month containing [d], in the display calendar. */
    fun monthBounds(d: LocalDate): Pair<LocalDate, LocalDate> =
        if (settings.calendar == CalendarMode.BS) d.toBsDate().let { it.firstDayOfMonth().toLocalDate() to it.lastDayOfMonth().toLocalDate() }
        else d.withDayOfMonth(1) to d.withDayOfMonth(d.lengthOfMonth())
    fun dayHeader(d: LocalDate): String {
        val today = LocalDate.now(zone)
        return when (d) {
            today -> app.khutru.ui.i18n.t("Today")
            today.minusDays(1) -> app.khutru.ui.i18n.t("Yesterday")
            else -> if (settings.calendar == CalendarMode.BS) bsDay.format(d.toBsDate()) else adDayF.ad(d)
        }
    }

    /** Today, Yesterday or Tomorrow for those days, else null. */
    fun relativeDay(d: LocalDate): String? {
        val today = LocalDate.now(zone)
        return when (d) {
            today -> app.khutru.ui.i18n.t("Today")
            today.minusDays(1) -> app.khutru.ui.i18n.t("Yesterday")
            today.plusDays(1) -> app.khutru.ui.i18n.t("Tomorrow")
            else -> null
        }
    }
    /** The day of the week ("Sunday"), in the display language. */
    fun weekday(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) bsWeekday.format(d.toBsDate()) else adWeekdayF.ad(d)
    /** The other calendar's short date ("15 Dec" beside a BS date, "29 Mangsir" beside an AD one). */
    fun altShortDate(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) adShortF.ad(d) else bsShort.format(d.toBsDate())

    /** The other calendar, shown as a hint under dates ("2025-07-31 AD"). */
    fun altDate(d: LocalDate): String = if (settings.calendar == CalendarMode.BS) adLongF.ad(d) + app.khutru.ui.i18n.t(" AD") else bsLong.format(d.toBsDate()) + app.khutru.ui.i18n.t(" BS")
}

val LocalDisplay = staticCompositionLocalOf { Display(DisplaySettings()) }

/** Income/expense colours that stay readable in light and dark themes. */
object MoneyColors {
    @Composable fun income(): Color = if (MaterialTheme.colorScheme.isDark()) Color(0xFF7BD88F) else Color(0xFF1B7F3B)
    @Composable fun expense(): Color = if (MaterialTheme.colorScheme.isDark()) Color(0xFFFF8A80) else Color(0xFFC62828)
    @Composable fun transfer(): Color = MaterialTheme.colorScheme.primary
}

private fun androidx.compose.material3.ColorScheme.isDark(): Boolean {
    val c = background
    return (0.299 * c.red + 0.587 * c.green + 0.114 * c.blue) < 0.5
}
