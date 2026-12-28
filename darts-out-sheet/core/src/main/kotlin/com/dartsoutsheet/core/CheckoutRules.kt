package com.dartsoutsheet.core

/**
 * Tunable rules for checkout generation.
 *
 * Change [preferredDoubles] to make a different finishing double the favourite, change
 * [preferredSetupDarts] to reward other setup rings, or add explicit [customRoutes] that always win
 * for a score. Custom routes are validated on construction so a bad edit fails loudly in tests.
 */
data class CheckoutRules(
    val preferredDoubles: List<Dart> = DEFAULT_PREFERRED_DOUBLES,
    val preferredSetupDarts: List<Dart> = DEFAULT_PREFERRED_SETUP_DARTS,
    val customRoutes: Map<Int, List<Dart>> = emptyMap(),
    val alternativesPerTier: Int = 6,
    val maxDarts: Int = 3,
    val maxScore: Int = 170,
) {
    init {
        require(maxDarts in 1..3) { "maxDarts must be between 1 and 3" }
        require(maxScore >= 2) { "maxScore must be at least 2" }
        require(alternativesPerTier >= 1) { "alternativesPerTier must be at least 1" }
        preferredDoubles.forEach { dart ->
            require(dart.isDouble && (dart.segment in 1..20 || dart == Dart.BULL)) {
                "Preferred finishing darts must be doubles (D1..D20 or Bull), got $dart"
            }
        }
        preferredSetupDarts.forEach { dart ->
            require(dart.multiplier == DartMultiplier.TREBLE && dart.segment in 1..20) {
                "Preferred setup darts must be trebles (T1..T20), got $dart"
            }
        }
        customRoutes.forEach { (score, darts) -> validateCustomRoute(score, darts) }
    }

    /** Impossible three-dart finishes for this rule set. */
    val bogeyNumbers: Set<Int> get() = BOGEY_NUMBERS

    /** Preferred doubles first, then the secondary preference order, then everything else. */
    val rankedDoubles: List<Dart> = buildList {
        addAll(preferredDoubles.distinct())
        addAll(SECONDARY_DOUBLE_ORDER.filterNot { it in this })
        addAll(Dart.ALL_DOUBLES.filterNot { it in this })
    }

    /** Lower is better. A 1-dart finish uses only the double cost. */
    fun doubleCost(dart: Dart): Int = doubleCosts[dart]
        ?: throw IllegalArgumentException("$dart is not a legal finishing double")

    /** Lower is better for non-finishing darts. */
    fun setupCost(dart: Dart): Int = setupCosts[dart]
        ?: throw IllegalArgumentException("$dart is not a legal dart")

    private val doubleCosts: Map<Dart, Int> = buildMap {
        val preferred = preferredDoubles.distinct()
        preferred.forEachIndexed { index, dart -> put(dart, index) }
        val secondaryBase = preferred.size + NON_PREFERRED_DOUBLE_OFFSET
        rankedDoubles.drop(preferred.size).forEachIndexed { index, dart ->
            put(dart, secondaryBase + index)
        }
    }

    private val setupCosts: Map<Dart, Int> = buildMap {
        val preferred = preferredSetupDarts.distinct()
        preferred.forEachIndexed { index, dart -> put(dart, index) }
        // With the default three setup darts, T20/T19/T18 cost 0/1/2 and T17..T1 cost 3..19.
        // Extra preferred setup darts still outrank every non-preferred treble.
        val nonPreferredTrebleOffset = (preferred.size - 3).coerceAtLeast(0)
        for (segment in 20 downTo 1) {
            val treble = Dart.treble(segment)
            if (treble !in this) put(treble, nonPreferredTrebleOffset + (20 - segment))
        }
        for (segment in 20 downTo 1) {
            put(Dart.single(segment), SINGLE_SETUP_BASE + (20 - segment))
        }
        put(Dart.OUTER_BULL, OUTER_BULL_SETUP_BASE + 20)
        for (double in Dart.ALL_DOUBLES) {
            put(double, DOUBLE_SETUP_BASE + (doubleCosts[double] ?: 0))
        }
    }

    private fun validateCustomRoute(score: Int, darts: List<Dart>) {
        require(score in 2..maxScore) { "Custom route score $score is outside 2..$maxScore" }
        require(darts.isNotEmpty()) { "Custom route for $score is empty" }
        require(darts.size <= maxDarts) { "Custom route for $score uses ${darts.size} darts (max $maxDarts)" }
        require(darts.last().isDouble) { "Custom route for $score must finish on a double, got ${darts.last()}" }

        var remaining = score
        darts.forEachIndexed { index, dart ->
            require(remaining >= 2) {
                "Custom route for $score leaves $remaining before dart ${index + 1} (${dart.label})"
            }
            remaining -= dart.score
            require(remaining >= 0) { "Custom route for $score goes below zero on ${dart.label}" }
        }
        require(remaining == 0) {
            "Custom route for $score totals ${score - remaining}; it must total exactly $score"
        }
        require(!isBogey(score)) { "Custom route for $score is impossible: it is a bogey number" }
    }

    companion object {
        /** Impossible three-dart double-out finishes. */
        val BOGEY_NUMBERS: Set<Int> = linkedSetOf(169, 168, 166, 165, 163, 162, 159)

        val DEFAULT_PREFERRED_SETUP_DARTS: List<Dart> = listOf(
            Dart.treble(20),
            Dart.treble(19),
            Dart.treble(18),
        )

        /**
         * Headline finishing doubles, best first. Every other double gets a larger, fixed cost from
         * [SECONDARY_DOUBLE_ORDER], so adding a double here is the easy way to promote it.
         */
        val DEFAULT_PREFERRED_DOUBLES: List<Dart> = listOf(
            Dart.double(20),
            Dart.double(16),
            Dart.double(8),
            Dart.BULL,
        )

        private val SECONDARY_DOUBLE_ORDER: List<Dart> = listOf(
            Dart.double(18),
            Dart.double(12),
            Dart.double(10),
            Dart.double(14),
            Dart.double(19),
            Dart.double(17),
            Dart.double(15),
            Dart.double(2),
            Dart.double(5),
            Dart.double(6),
            Dart.double(4),
            Dart.double(3),
            Dart.double(7),
            Dart.double(9),
            Dart.double(11),
            Dart.double(13),
        )

        private const val NON_PREFERRED_DOUBLE_OFFSET = 10
        private const val SINGLE_SETUP_BASE = 9
        private const val OUTER_BULL_SETUP_BASE = 5
        private const val DOUBLE_SETUP_BASE = 60

        fun isBogey(score: Int): Boolean = score in BOGEY_NUMBERS

        /** True when a score can be taken out in at most three darts on a standard board. */
        fun isThreeDartCheckout(score: Int): Boolean = score in 2..170 && !isBogey(score)
    }
}
