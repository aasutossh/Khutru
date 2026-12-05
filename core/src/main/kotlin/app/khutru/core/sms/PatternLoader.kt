package app.khutru.core.sms

import kotlinx.serialization.json.Json

object PatternLoader {
    const val SUPPORTED_VERSION = 1
    const val BUNDLED_RESOURCE = "/sms/patterns.json"

    private val json = Json { ignoreUnknownKeys = true }

    fun parseFile(text: String): PatternFile {
        val file = json.decodeFromString<PatternFile>(text)
        require(file.version <= SUPPORTED_VERSION) { "Unsupported pattern file version ${file.version}" }
        return file
    }

    fun loadBundled(): PatternFile {
        val stream = PatternLoader::class.java.getResourceAsStream(BUNDLED_RESOURCE)
            ?: error("Missing bundled resource $BUNDLED_RESOURCE")
        return parseFile(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    /** Bundled patterns merged with an optional user override JSON; only enabled patterns are returned. */
    fun load(overrideJson: String? = null): List<SmsPattern> =
        merge(loadBundled(), overrideJson?.let(::parseFile))

    /**
     * The user's own patterns (taught from their messages) first, so they win over bundled ones for the same sender,
     * then the bundled patterns with the user's switches applied. Disabled user patterns are left out.
     */
    fun userFirst(bundled: PatternFile, user: PatternFile?): List<SmsPattern> {
        if (user == null) return merge(bundled, null)
        val userIds = user.patterns.mapTo(HashSet()) { it.id }
        return user.patterns.filter { it.enabled } + merge(bundled, user).filter { it.id !in userIds }
    }

    /**
     * Override entries replace bundled ones with the same id (keeping the bundled position); unknown ids are
     * appended. `enabled = false` or `disabledIds` switches a pattern off.
     */
    fun merge(bundled: PatternFile, override: PatternFile?): List<SmsPattern> {
        if (override == null) return bundled.patterns.filter { it.enabled }
        val byId = LinkedHashMap<String, SmsPattern>()
        bundled.patterns.forEach { byId[it.id] = it }
        override.patterns.forEach { byId[it.id] = it }
        override.disabledIds.forEach { id -> byId[id]?.let { byId[id] = it.copy(enabled = false) } }
        return byId.values.filter { it.enabled }
    }
}
