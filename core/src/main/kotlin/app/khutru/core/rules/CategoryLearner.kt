package app.khutru.core.rules

data class CategorySuggestion(val categoryId: String, val confidence: Double, val basis: Basis) {
    enum class Basis { EXACT, TOKEN }
}

/**
 * Learns title/merchant -> category from history. An exact normalized match beats a token-overlap match:
 * exact confidence is in 0.7..1.0, token confidence never exceeds 0.6.
 */
class CategoryLearner(history: List<Pair<String, String>> = emptyList()) {

    private val exact = HashMap<String, MutableMap<String, Int>>()
    private val tokenSets = ArrayList<Pair<Set<String>, String>>()

    init {
        history.forEach { (text, categoryId) -> learn(text, categoryId) }
    }

    fun learn(text: String, categoryId: String) {
        val norm = normalize(text)
        if (norm.isEmpty()) return
        exact.getOrPut(norm) { HashMap() }.merge(categoryId, 1, Int::plus)
        tokenSets += tokens(norm) to categoryId
    }

    fun suggest(text: String): CategorySuggestion? {
        val norm = normalize(text)
        if (norm.isEmpty()) return null

        exact[norm]?.let { votes ->
            val total = votes.values.sum()
            val best = votes.maxBy { it.value }
            val confidence = 0.7 + 0.3 * (best.value.toDouble() / total) * minOf(total, 3) / 3.0
            return CategorySuggestion(best.key, confidence, CategorySuggestion.Basis.EXACT)
        }

        val query = tokens(norm)
        if (query.isEmpty()) return null
        val score = HashMap<String, Double>()
        val maxJaccard = HashMap<String, Double>()
        for ((set, category) in tokenSets) {
            val common = set.intersect(query).size
            if (common == 0) continue
            val j = common.toDouble() / set.union(query).size
            score.merge(category, j, Double::plus)
            maxJaccard.merge(category, j, ::maxOf)
        }
        if (score.isEmpty()) return null
        val best = score.maxBy { it.value }
        val confidence = 0.6 * maxJaccard.getValue(best.key) * (best.value / score.values.sum())
        return if (confidence < MIN_TOKEN_CONFIDENCE) null
        else CategorySuggestion(best.key, confidence, CategorySuggestion.Basis.TOKEN)
    }

    companion object {
        const val MIN_TOKEN_CONFIDENCE = 0.1

        private val STOP = setOf(
            "to", "for", "from", "the", "of", "and", "in", "at", "by", "on", "a", "c", "ac", "qr", "payment", "pay",
            "paid", "fund", "trf", "transfer", "dear", "customer", "your", "remarks", "ibft", "ibf", "fon", "npr", "rs",
        )

        /** Lower-cases, drops any word containing a digit (refs, ids, phone numbers) and all punctuation. */
        fun normalize(text: String): String =
            text.lowercase()
                .replace(Regex("""[\p{L}\p{N}_#@*-]*\d[\p{L}\p{N}_#@*-]*"""), " ")
                .replace(Regex("""[^\p{L}\s]"""), " ")
                .trim().split(Regex("""\s+""")).filter { it.length > 1 }
                .joinToString(" ")

        private fun tokens(normalized: String): Set<String> =
            normalized.split(' ').filter { it.isNotEmpty() && it !in STOP }.toSet()
    }
}
