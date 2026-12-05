package app.khutru.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.khutru.core.calendar.BsCalendar
import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.BsNames
import app.khutru.core.calendar.CalendarLanguage
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.FiscalYear
import app.khutru.core.calendar.toBsDate
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import app.khutru.ui.i18n.t

/** A month in either calendar, as (year, month). */
private data class Ym(val year: Int, val month: Int)

/** The few calendar operations the picker needs, for BS or AD. */
private class Cal(val bs: Boolean, val lang: CalendarLanguage, val digits: Boolean) {
    fun ym(d: LocalDate): Ym = if (bs) d.toBsDate().let { Ym(it.year, it.month) } else Ym(d.year, d.monthValue)
    fun day(d: LocalDate): Int = if (bs) d.toBsDate().day else d.dayOfMonth
    fun first(m: Ym): LocalDate = if (bs) BsDate(m.year, m.month, 1).toLocalDate() else LocalDate.of(m.year, m.month, 1)
    fun length(m: Ym): Int = if (bs) BsCalendar.daysInMonth(m.year, m.month) else LocalDate.of(m.year, m.month, 1).lengthOfMonth()
    fun plus(m: Ym, delta: Int): Ym? {
        val total = m.year * 12 + (m.month - 1) + delta
        val y = Math.floorDiv(total, 12); val mo = Math.floorMod(total, 12) + 1
        return if (bs && y !in BsCalendar.MIN_YEAR until BsCalendar.MAX_YEAR) null else Ym(y, mo)
    }
    fun monthName(month: Int, short: Boolean = false): String =
        if (bs) BsNames.monthName(month, lang, short)
        else java.time.Month.of(month).getDisplayName(if (short) TextStyle.SHORT else TextStyle.FULL, adLocale)
    /** AD month names in the app's language (Nepali: जनवरी …), as Display has them. */
    private val adLocale: Locale = if (lang == CalendarLanguage.NE) Locale.forLanguageTag("ne-NP") else Locale.ENGLISH
    fun num(n: Int): String = if (digits && bs) app.khutru.core.calendar.Devanagari.format(n.toLong()) else n.toString()
    fun title(m: Ym) = monthName(m.month) + " " + num(m.year)
    /** "Thu, 18 Mangsir 2083". */
    fun long(d: LocalDate): String {
        val m = ym(d)
        return BsNames.weekdayName(d.dayOfWeek, lang, short = true) + ", " + num(day(d)) + " " + monthName(m.month) + " " + num(m.year)
    }
    fun short(d: LocalDate): String = num(day(d)) + " " + monthName(ym(d).month)
    /** "1 – 29 Mangsir 2083", "28 Kartik – 5 Mangsir 2083", or across years with both years. */
    fun range(a: LocalDate, b: LocalDate): String {
        val ma = ym(a); val mb = ym(b)
        return when {
            ma == mb -> num(day(a)) + " – " + num(day(b)) + " " + monthName(mb.month) + " " + num(mb.year)
            ma.year == mb.year -> short(a) + " – " + short(b) + " " + num(mb.year)
            else -> short(a) + " " + num(ma.year) + " – " + short(b) + " " + num(mb.year)
        }
    }
    /** Short form in the other calendar, for the header hint. */
    fun otherShort(d: LocalDate): String = if (bs) "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, adLocale)}"
        else d.toBsDate().let { "${it.day} ${BsNames.monthName(it.month, lang)}" }
    /** The other calendar's name after a date: " AD" / " BS". */
    fun otherEra(): String = if (bs) t(" AD") else t(" BS")
    /** The same day in the other calendar, as a hint. */
    fun other(d: LocalDate): String = if (bs) "${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.SHORT, adLocale)} ${d.year}" + otherEra()
        else d.toBsDate().let { "${it.day} ${BsNames.monthName(it.month, lang)} ${it.year}" + otherEra() }
}

@Composable
private fun rememberCal(calendar: CalendarMode?): Cal {
    val d = LocalDisplay.current
    val bs = (calendar ?: d.settings.calendar) == CalendarMode.BS
    val lang = if (d.settings.nepaliLanguage) CalendarLanguage.NE else CalendarLanguage.EN
    return remember(bs, lang, d.settings.devanagariDigits) { Cal(bs, lang, d.settings.devanagariDigits) }
}

/** Date picker in the BS/AD display setting, or in [calendar] when given (e.g. a rule that follows AD months). */
@Composable
fun KDatePickerDialog(initial: LocalDate, onDismiss: () -> Unit, calendar: CalendarMode? = null, onPick: (LocalDate) -> Unit) {
    val cal = rememberCal(calendar)
    val today = LocalDate.now()
    var selected by remember { mutableStateOf(initial) }
    PickerShell(
        cal, initialMonth = cal.ym(initial), onDismiss = onDismiss, onOk = { onPick(selected) },
        label = t("Select date"), headline = cal.long(selected), sub = cal.other(selected),
        quick = listOf(t("Today") to { selected = today }, t("Yesterday") to { selected = today.minusDays(1) }),
        isSelected = { it == selected }, inRange = { false }, onDay = { selected = it },
        jumpTo = { selected },
    )
}

/**
 * Picks a range: tap the first day, then the last (tapping before the start restarts). Tapping one day twice picks
 * that single day. Presets cover the usual reporting periods.
 */
@Composable
fun KDateRangePickerDialog(
    initialStart: LocalDate, initialEnd: LocalDate, onDismiss: () -> Unit, calendar: CalendarMode? = null,
    onPick: (LocalDate, LocalDate) -> Unit,
) {
    val cal = rememberCal(calendar)
    val today = LocalDate.now()
    var start by remember { mutableStateOf(initialStart) }
    var end by remember { mutableStateOf<LocalDate?>(initialEnd) }
    fun set(a: LocalDate, b: LocalDate) { start = a; end = b }
    val thisMonth = cal.ym(today)
    val lastMonth = cal.plus(thisMonth, -1) ?: thisMonth
    val fy = FiscalYear.of(today)
    val days = end?.let { ChronoUnit.DAYS.between(start, it) + 1 }
    PickerShell(
        cal, initialMonth = cal.ym(initialEnd), onDismiss = onDismiss, onOk = { onPick(start, end ?: start) },
        label = if (end == null) t("Now tap the last day") else t("Select dates"),
        headline = when {
            end == null || end == start -> cal.long(start)
            else -> cal.range(start, end!!)
        },
        sub = when {
            days == null -> t("From {0}", cal.long(start))
            days == 1L -> cal.other(start)
            else -> t("{0} days", days) + " · " + cal.otherShort(start) + " – " + cal.otherShort(end!!) + cal.otherEra()
        },
        quick = listOf(
            t("Today") to { set(today, today) },
            t("Last 7 days") to { set(today.minusDays(6), today) },
            t("This month") to { set(cal.first(thisMonth), cal.first(thisMonth).plusDays(cal.length(thisMonth) - 1L)) },
            t("Last month") to { set(cal.first(lastMonth), cal.first(lastMonth).plusDays(cal.length(lastMonth) - 1L)) },
            t("Last 30 days") to { set(today.minusDays(29), today) },
            t("This FY {0}", fy.label) to { set(fy.start, minOf(today, fy.endInclusive)) },
        ),
        isSelected = { it == start || it == end },
        inRange = { d -> end?.let { e -> d.isAfter(start) && d.isBefore(e) } ?: false },
        onDay = { d ->
            val e = end
            when {
                e != null -> { start = d; end = null }      // start a new range
                d.isBefore(start) -> start = d               // tapped before the start: move the start
                else -> end = d
            }
        },
        rangeStart = { start }, rangeEnd = { end },
        jumpTo = { end ?: start },
    )
}

@Composable
private fun PickerShell(
    cal: Cal,
    initialMonth: Ym,
    onDismiss: () -> Unit,
    onOk: () -> Unit,
    label: String,
    headline: String,
    sub: String,
    quick: List<Pair<String, () -> Unit>>,
    isSelected: (LocalDate) -> Boolean,
    inRange: (LocalDate) -> Boolean,
    onDay: (LocalDate) -> Unit,
    jumpTo: () -> LocalDate,
    rangeStart: () -> LocalDate? = { null },
    rangeEnd: () -> LocalDate? = { null },
) {
    var shown by remember { mutableStateOf(initialMonth) }
    var choosingMonth by remember { mutableStateOf(false) }
    var dir by remember { mutableStateOf(1) }
    fun go(delta: Int) { cal.plus(shown, delta)?.let { dir = delta; shown = it } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp,
            modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column {
                // Header: what is picked, and the same day in the other calendar.
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 16.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(headline, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 2)
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quick.forEach { (name, act) ->
                        AssistChip(onClick = { act(); val j = cal.ym(jumpTo()); dir = if (j.year * 12 + j.month >= shown.year * 12 + shown.month) 1 else -1; shown = j; choosingMonth = false },
                            label = { Text(name) })
                    }
                }
                // Month bar: tap the title to jump to any month or year.
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).clickable { choosingMonth = !choosingMonth }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(cal.title(shown), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Icon(if (choosingMonth) Icons.Filled.ArrowDropUp else Icons.Filled.ArrowDropDown, t("Choose month"))
                    }
                    if (!choosingMonth) {
                        IconButton(enabled = cal.plus(shown, -1) != null, onClick = { go(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Previous month")) }
                        IconButton(enabled = cal.plus(shown, 1) != null, onClick = { go(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Next month")) }
                    }
                }
                Box(Modifier.fillMaxWidth().height(300.dp).padding(horizontal = 12.dp)) {
                    if (choosingMonth) MonthYearGrid(cal, shown) { shown = it; choosingMonth = false }
                    else AnimatedContent(
                        targetState = shown,
                        transitionSpec = {
                            (slideInHorizontally { w -> dir * w / 3 } + fadeIn()) togetherWith (slideOutHorizontally { w -> -dir * w / 3 } + fadeOut())
                        },
                        label = "month",
                    ) { m ->
                        var drag by remember { mutableStateOf(0f) }
                        Column(Modifier.fillMaxSize().pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = { if (drag > 80) go(-1) else if (drag < -80) go(1); drag = 0f },
                                onDragCancel = { drag = 0f },
                            ) { _, dx -> drag += dx }
                        }) {
                            MonthGrid(cal, m, isSelected, inRange, onDay, rangeStart(), rangeEnd())
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(t("Cancel")) }
                    TextButton(onClick = onOk) { Text(t("OK")) }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(
    cal: Cal, m: Ym, isSelected: (LocalDate) -> Boolean, inRange: (LocalDate) -> Boolean, onDay: (LocalDate) -> Unit,
    rangeStart: LocalDate?, rangeEnd: LocalDate?,
) {
    val today = LocalDate.now()
    val weekdays = if (cal.lang == CalendarLanguage.NE) listOf("आ", "सो", "मं", "बु", "बि", "शु", "श")
        else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    Row(Modifier.fillMaxWidth()) {
        weekdays.forEachIndexed { i, w ->
            Text(w, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                color = if (i == 6) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val first = cal.first(m)
    val lead = first.dayOfWeek.value % 7 // Sunday first
    val days = cal.length(m)
    val rows = (lead + days + 6) / 7
    val band = MaterialTheme.colorScheme.secondaryContainer
    for (r in 0 until rows) {
        Row(Modifier.fillMaxWidth()) {
            for (c in 0 until 7) {
                val n = r * 7 + c - lead + 1
                Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                    if (n in 1..days) {
                        val date = first.plusDays(n - 1L)
                        val sel = isSelected(date)
                        val hasRange = rangeStart != null && rangeEnd != null && rangeEnd != rangeStart
                        // The range band runs behind the days, joining the two ends.
                        if (inRange(date)) Box(Modifier.fillMaxWidth().height(36.dp).background(band))
                        else if (hasRange && date == rangeStart) Row(Modifier.fillMaxWidth().height(36.dp)) { Spacer(Modifier.weight(1f)); Box(Modifier.weight(1f).fillMaxSize().background(band)) }
                        else if (hasRange && date == rangeEnd) Row(Modifier.fillMaxWidth().height(36.dp)) { Box(Modifier.weight(1f).fillMaxSize().background(band)); Spacer(Modifier.weight(1f)) }
                        val isToday = date == today
                        Box(
                            Modifier.height(36.dp).aspectRatio(1f).clip(CircleShape)
                                .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .then(if (isToday && !sel) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                .clickable { onDay(date) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(cal.num(n),
                                color = when {
                                    sel -> MaterialTheme.colorScheme.onPrimary
                                    isToday -> MaterialTheme.colorScheme.primary
                                    c == 6 -> MaterialTheme.colorScheme.error // Saturday holiday
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = if (isToday || sel) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

/** Year arrows and a 3×4 grid of months, to jump far quickly. */
@Composable
private fun MonthYearGrid(cal: Cal, current: Ym, onPick: (Ym) -> Unit) {
    var year by remember { mutableStateOf(current.year) }
    val nowYm = cal.ym(LocalDate.now())
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = cal.plus(Ym(year, 1), -12) != null, onClick = { year-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t("Previous year")) }
            Text(cal.num(year), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            IconButton(enabled = cal.plus(Ym(year, 12), 12) != null, onClick = { year++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t("Next year")) }
        }
        for (r in 0 until 4) Row(Modifier.fillMaxWidth()) {
            for (c in 0 until 3) {
                val mo = r * 3 + c + 1
                val ym = Ym(year, mo)
                val sel = ym == current
                Box(Modifier.weight(1f).padding(4.dp).height(48.dp).clip(RoundedCornerShape(50))
                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .then(if (ym == nowYm && !sel) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(50)) else Modifier)
                    .clickable { onPick(ym) }, contentAlignment = Alignment.Center) {
                    Text(cal.monthName(mo), color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
            }
        }
    }
}
