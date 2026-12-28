package com.dartsoutsheet.core

/** Pure filtering helpers shared by the out-sheet browser (and testable without Android). */
object CheckoutSearch {

    /**
     * Filters checkout entries by score fragments and/or dart notation (for example "121", "D16",
     * "T20 T19"). Exact score matches rank first, then prefix matches, then the rest by score.
     * An empty query returns [entries] unchanged.
     */
    fun filter(entries: List<CheckoutInfo>, query: String): List<CheckoutInfo> {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty()) return entries
        return entries
            .filter { info -> matches(info, normalized) }
            .sortedWith(
                compareByDescending<CheckoutInfo> { scoreRank(it, normalized) }
                    .thenByDescending { it.score },
            )
    }

    /**
     * True when the score contains [query], or when one listed route contains the phrase or every
     * dart token (so "T20 T19 Bull" matches 167's route, not just any two unrelated routes).
     */
    fun matches(info: CheckoutInfo, query: String): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return true
        if (info.score.toString().contains(needle)) return true

        val tokens = needle.split(Regex("\\s+")).filter { it.isNotEmpty() }

        fun routeMatches(route: CheckoutRoute): Boolean {
            val label = route.label.lowercase()
            if (label.contains(needle)) return true
            return tokens.all { token ->
                route.darts.any { dart -> dart.label.lowercase() == token }
            }
        }

        if (info.primary?.let(::routeMatches) == true) return true
        return info.routesByDarts.values.any { routes -> routes.any(::routeMatches) }
    }

    private fun scoreRank(info: CheckoutInfo, query: String): Int {
        val scoreText = info.score.toString()
        return when {
            scoreText == query -> 2
            scoreText.startsWith(query) -> 1
            else -> 0
        }
    }
}

/** Small digit buffer shared by the Android Quick Pad and the Wear keypad. */
object ScoreInput {
    const val MAX_DIGITS = 3

    fun append(current: String, digit: Char): String {
        if (!digit.isDigit()) return current
        val digits = current.filter { it.isDigit() }
        if (digits.length >= MAX_DIGITS) return digits
        if (digits.isEmpty() || digits == "0") return if (digit == '0') "0" else digit.toString()
        return digits + digit
    }

    fun append(current: String, digit: Int): String {
        require(digit in 0..9) { "Digit must be 0..9" }
        return append(current, '0' + digit)
    }

    fun backspace(current: String): String = current.filter { it.isDigit() }.dropLast(1)

    fun clear(): String = ""

    fun toScore(current: String): Int? =
        current.filter { it.isDigit() }.takeIf { it.isNotEmpty() }?.toIntOrNull()

    /** Steps a score, clamped to [min]..[max]. Used by the Wear -/+ buttons and rotary input. */
    fun step(score: Int, delta: Int, min: Int = 0, max: Int = 999): Int =
        (score + delta).coerceIn(min, max)
}
