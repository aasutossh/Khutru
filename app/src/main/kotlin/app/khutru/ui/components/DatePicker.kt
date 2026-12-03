package app.khutru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.khutru.core.calendar.BsCalendar
import app.khutru.core.calendar.BsDate
import app.khutru.core.calendar.BsDateFormatter
import app.khutru.core.calendar.CalendarLanguage
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.toBsDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Date picker in the BS/AD display setting, or in [calendar] when given (e.g. a rule that follows AD months). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KDatePickerDialog(initial: LocalDate, onDismiss: () -> Unit, calendar: CalendarMode? = null, onPick: (LocalDate) -> Unit) {
    val d = LocalDisplay.current
    if ((calendar ?: d.settings.calendar) == CalendarMode.BS) {
        BsDatePickerDialog(initial, onDismiss, onPick)
    } else {
        val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

@Composable
private fun BsDatePickerDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val d = LocalDisplay.current
    val lang = if (d.settings.nepaliLanguage) CalendarLanguage.NE else CalendarLanguage.EN
    val digits = d.settings.devanagariDigits
    val header = remember(lang, digits) { BsDateFormatter.ofPattern("MMMM yyyy", lang, digits) }
    val selectedFmt = remember(lang, digits) { BsDateFormatter.ofPattern("EEE, d MMMM yyyy", lang, digits) }
    val start = initial.toBsDate()
    var selected by remember { mutableStateOf(start) }
    var shown by remember { mutableStateOf(start.firstDayOfMonth()) }
    val today = LocalDate.now().toBsDate()
    val weekdays = if (lang == CalendarLanguage.NE) listOf("आ", "सो", "मं", "बु", "बि", "शु", "श") else listOf("S", "M", "T", "W", "T", "F", "S")
    fun num(n: Int) = if (digits) app.khutru.core.calendar.Devanagari.format(n.toLong()) else n.toString()

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(selected.toLocalDate()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = {
            Column {
                Text(selectedFmt.format(selected), style = MaterialTheme.typography.headlineSmall)
                Text(selected.toLocalDate().toString() + " AD", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = canMove(shown, -1), onClick = { shown = shown.plusMonths(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month")
                    }
                    Text(header.format(shown), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconButton(enabled = canMove(shown, 1), onClick = { shown = shown.plusMonths(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    weekdays.forEach { w ->
                        Text(w, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                // Sunday-first grid. java DayOfWeek: MONDAY=1..SUNDAY=7 → column index with Sunday=0.
                val lead = shown.toLocalDate().dayOfWeek.value % 7
                val days = shown.lengthOfMonth()
                val cells = lead + days
                val rows = (cells + 6) / 7
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (c in 0 until 7) {
                            val day = r * 7 + c - lead + 1
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                                if (day in 1..days) {
                                    val date = BsDate(shown.year, shown.month, day)
                                    val isSel = date == selected
                                    val isToday = date == today
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape)
                                            .background(if (isSel) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                                            .clickable { selected = date },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(num(day),
                                            color = when {
                                                isSel -> MaterialTheme.colorScheme.onPrimary
                                                isToday -> MaterialTheme.colorScheme.primary
                                                c == 6 -> MaterialTheme.colorScheme.error // Saturday holiday
                                                else -> MaterialTheme.colorScheme.onSurface
                                            },
                                            fontWeight = if (isToday || isSel) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = { selected = today; shown = today.firstDayOfMonth() }) { Text("Today") }
            }
        },
    )
}

private fun canMove(month: BsDate, delta: Long): Boolean {
    // Compute the target year arithmetically: plusMonths() would throw outside the supported range.
    val total = month.year.toLong() * 12 + (month.month - 1) + delta
    return Math.floorDiv(total, 12L).toInt() in BsCalendar.MIN_YEAR..BsCalendar.MAX_YEAR
}
