package app.khutru.capture

import app.khutru.core.sms.PatternFile
import app.khutru.core.sms.PatternLoader
import app.khutru.core.sms.SmsPattern
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * The bank SMS formats the user taught ("Teach this SMS"), kept as one PatternFile JSON in settings. The capture
 * parser reads them before the bundled patterns (see [CaptureRepository]), so a taught format wins for its sender.
 * Order is priority: the newest taught pattern comes first.
 */
class SmsPatternStore(private val settings: SettingsRepository) {

    val patterns: Flow<List<SmsPattern>> = settings.smsPatternsJson.map { decode(it).patterns }

    /** Ids of built-in formats the user switched off. */
    val disabledBundled: Flow<Set<String>> = settings.smsPatternsJson.map { decode(it).disabledIds.toSet() }

    suspend fun current(): List<SmsPattern> = patterns.first()

    /** Switches a built-in format on or off (stored in the override file's disabledIds; the parser refreshes). */
    suspend fun setBundledEnabled(id: String, on: Boolean) = edit { f ->
        f.copy(disabledIds = if (on) f.disabledIds - id else (f.disabledIds - id) + id)
    }

    suspend fun add(p: SmsPattern) = edit { it.copy(patterns = listOf(p) + it.patterns.filter { q -> q.id != p.id }) }

    suspend fun setEnabled(id: String, on: Boolean) = edit { f -> f.copy(patterns = f.patterns.map { if (it.id == id) it.copy(enabled = on) else it }) }

    /** Removes [id]; returns it and where it was, for Undo. */
    suspend fun remove(id: String): Pair<SmsPattern, Int>? {
        var removed: Pair<SmsPattern, Int>? = null
        edit { f ->
            val i = f.patterns.indexOfFirst { it.id == id }
            if (i < 0) f else { removed = f.patterns[i] to i; f.copy(patterns = f.patterns.filterIndexed { j, _ -> j != i }) }
        }
        return removed
    }

    suspend fun restore(p: SmsPattern, index: Int) = edit { f ->
        val rest = f.patterns.filter { it.id != p.id }
        f.copy(patterns = rest.toMutableList().apply { add(index.coerceIn(0, size), p) })
    }

    private suspend fun edit(change: (PatternFile) -> PatternFile) {
        settings.updateSmsPatternsJson { old ->
            val next = change(decode(old))
            if (next.patterns.isEmpty() && next.disabledIds.isEmpty()) null else encode(next)
        }
    }

    /** For backups: the patterns without the sample message (it holds account digits and a balance). */
    suspend fun exportJson(): String? {
        val f = decode(settings.smsPatternsJson.first())
        if (f.patterns.isEmpty() && f.disabledIds.isEmpty()) return null
        return encode(f.copy(patterns = f.patterns.map { it.copy(source = null) }))
    }

    /** Replaces the taught patterns with a backup's; an unreadable value is ignored (returns false). */
    suspend fun importJson(text: String): Boolean {
        val f = runCatching { PatternLoader.parseFile(text) }.getOrNull() ?: return false
        settings.updateSmsPatternsJson { if (f.patterns.isEmpty() && f.disabledIds.isEmpty()) null else encode(f) }
        return true
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun decode(text: String?): PatternFile =
            text?.let { runCatching { PatternLoader.parseFile(it) }.getOrNull() } ?: PatternFile()
        fun encode(f: PatternFile): String = json.encodeToString(PatternFile.serializer(), f)
    }
}
