package app.khutru.core.sms

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Parses the AD dates found in bank messages (Nepal time). BS dates are not recognised. */
object DateParser {
    val NEPAL: ZoneId = ZoneId.of("Asia/Kathmandu")

    private fun fmt(p: String): DateTimeFormatter =
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p).toFormatter(Locale.ENGLISH)

    private val dateTime = listOf("dd/MM/yyyy HH:mm:ss", "dd-MMM-yyyy HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "dd-MM-yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "ddMMMyy HH:mm:ss")
        .map(::fmt)
    private val dateOnly = listOf("dd/MM/yyyy", "dd/MM/yy", "dd-MMM-yyyy", "dd-MMM-yy", "yyyy-MM-dd", "dd-MM-yyyy", "dd-MM-yy")
        .map(::fmt)

    /**
     * Epoch millis for [text], or null if unparseable or more than a day after [receivedAt].
     * A date without time on the same day as [receivedAt] resolves to [receivedAt]; otherwise to noon.
     */
    fun parse(text: String, receivedAt: Long): Long? {
        val s = text.trim().replace(Regex("""\s+"""), " ")
        val result: Long = dateTime.firstNotNullOfOrNull { f ->
            runCatching { LocalDateTime.parse(s, f).atZone(NEPAL).toInstant().toEpochMilli() }.getOrNull()
        } ?: dateOnly.firstNotNullOfOrNull { f ->
            runCatching { LocalDate.parse(s, f) }.getOrNull()
        }?.let { d ->
            val recvDay = Instant.ofEpochMilli(receivedAt).atZone(NEPAL).toLocalDate()
            if (d == recvDay) receivedAt else d.atTime(12, 0).atZone(NEPAL).toInstant().toEpochMilli()
        } ?: return null
        return if (result > receivedAt + 24 * 3_600_000L) null else result
    }
}
