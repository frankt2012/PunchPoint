package com.dartsoutsheet.core

import java.util.concurrent.ConcurrentHashMap

/**
 * Computes double-out checkout routes and miss fallbacks from [rules].
 *
 * Routes are generated from the board geometry rather than hard-coded, then ranked by:
 * 1. number of darts (primary route uses the fewest available darts unless a custom route overrides),
 * 2. finishing double preference ([CheckoutRules.preferredDoubles]),
 * 3. clean setup darts ([CheckoutRules.preferredSetupDarts] and other trebles over singles/doubles),
 * 4. deterministic dart-by-dart tie-breaks.
 *
 * A custom route for a score always becomes that score's primary route, while generated routes
 * remain listed as alternatives.
 */
class CheckoutEngine(val rules: CheckoutRules = CheckoutRules()) {

    private val doublesByScore: Map<Int, Dart> = Dart.ALL_DOUBLES.associateBy { it.score }
    private val generatedCache = ConcurrentHashMap<Int, Map<Int, List<CheckoutRoute>>>()

    /**
     * Looks up [score], optionally limiting the visit to [maxDarts] (1..[CheckoutRules.maxDarts]).
     * Lowering maxDarts is how fallback routes after a miss are constrained.
     */
    fun lookup(score: Int, maxDarts: Int = rules.maxDarts): CheckoutInfo {
        require(maxDarts in 1..rules.maxDarts) {
            "maxDarts must be between 1 and ${rules.maxDarts}"
        }

        val customRoute = rules.customRoutes[score]?.takeIf { it.size <= maxDarts }
        val generatedTiers = generatedFor(score)
        val primary = customRoute?.let(::CheckoutRoute)
            ?: (1..maxDarts).asSequence()
                .mapNotNull { generatedTiers[it]?.firstOrNull() }
                .firstOrNull()

        val routesByDarts = LinkedHashMap<Int, List<CheckoutRoute>>()
        for (dartCount in 1..maxDarts) {
            val customRoutes = listOfNotNull(customRoute?.takeIf { it.size == dartCount }).map(::CheckoutRoute)
            val generatedRoutes = generatedTiers[dartCount].orEmpty()
            val merged = (customRoutes + generatedRoutes).distinctBy { it.darts }
            if (merged.isNotEmpty()) {
                // Always keep every custom route, even when there are more custom routes than the cap.
                val cap = maxOf(rules.alternativesPerTier, customRoutes.size)
                routesByDarts[dartCount] = merged.take(cap)
            }
        }

        val status = statusFor(score, primary)
        val missRoutes = if (primary == null) emptyList() else buildMissRoutes(score, primary)

        return CheckoutInfo(
            score = score,
            status = status,
            primary = primary,
            routesByDarts = routesByDarts,
            missRoutes = missRoutes,
        )
    }

    /** All scores from [CheckoutRules.maxScore] down to 2, including bogey numbers. */
    fun chart(): List<CheckoutInfo> = (rules.maxScore downTo 2).map { lookup(it) }

    /** Scores that have a checkout in the full visit (default three darts). */
    fun checkoutScores(): List<Int> = (rules.maxScore downTo 2).filter { primaryFor(it, rules.maxDarts) != null }

    fun isCheckout(score: Int, maxDarts: Int = rules.maxDarts): Boolean = lookup(score, maxDarts).isCheckout

    fun isBogey(score: Int): Boolean = rules.maxScore >= 170 && score in CheckoutRules.BOGEY_NUMBERS

    val bogeyNumbers: Set<Int> get() = CheckoutRules.BOGEY_NUMBERS

    private fun statusFor(score: Int, primary: CheckoutRoute?): CheckoutStatus = when {
        score < 0 -> CheckoutStatus.INVALID
        score == 0 -> CheckoutStatus.FINISHED
        score == 1 -> CheckoutStatus.NO_CHECKOUT
        score > rules.maxScore -> CheckoutStatus.TOO_HIGH
        primary != null -> CheckoutStatus.CHECKOUT
        score in CheckoutRules.BOGEY_NUMBERS -> CheckoutStatus.BOGEY
        else -> CheckoutStatus.NO_CHECKOUT
    }

    /** Best route for a score using at most [maxDarts], without building the full info object. */
    private fun primaryFor(score: Int, maxDarts: Int): CheckoutRoute? {
        if (score !in 2..rules.maxScore || maxDarts < 1) return null
        val custom = rules.customRoutes[score]?.takeIf { it.size <= maxDarts }
        if (custom != null) return CheckoutRoute(custom)
        val tiers = generatedFor(score)
        for (dartCount in 1..maxDarts.coerceAtMost(rules.maxDarts)) {
            tiers[dartCount]?.firstOrNull()?.let { return it }
        }
        return null
    }

    private fun buildMissRoutes(score: Int, primary: CheckoutRoute): List<MissRoute> {
        val darts = primary.darts
        if (darts.size < 2) return emptyList()

        val misses = mutableListOf<MissRoute>()
        var prefixBefore = 0
        for (index in 0 until darts.lastIndex) {
            val intended = darts[index]
            if (intended.multiplier == DartMultiplier.TREBLE) {
                val single = Dart.single(intended.segment)
                val remaining = score - prefixBefore - single.score
                val dartsLeft = darts.size - 1 - index
                val fallback = if (remaining >= 2) primaryFor(remaining, dartsLeft) else null
                misses += MissRoute(
                    dartIndex = index,
                    intended = intended,
                    hitSingle = single,
                    remaining = remaining,
                    dartsLeft = dartsLeft,
                    fallback = fallback,
                )
            }
            prefixBefore += intended.score
        }
        return misses
    }

    private fun generatedFor(score: Int): Map<Int, List<CheckoutRoute>> {
        if (score !in 2..rules.maxScore) return emptyMap()
        return generatedCache.computeIfAbsent(score, ::generateForScore)
    }

    private fun generateForScore(score: Int): Map<Int, List<CheckoutRoute>> {
        val tiers = HashMap<Int, MutableList<CheckoutRoute>>()

        // One-dart finishes: the remaining score must be a legal double itself.
        doublesByScore[score]?.let { double ->
            tiers.getOrPut(1) { mutableListOf() } += CheckoutRoute(listOf(double))
        }

        // Two-dart finishes: any dart, then a double.
        if (rules.maxDarts >= 2) {
            for (first in Dart.ALL_DARTS) {
                val finish = doublesByScore[score - first.score] ?: continue
                tiers.getOrPut(2) { mutableListOf() } += CheckoutRoute(listOf(first, finish))
            }
        }

        // Three-dart finishes: two setup darts, then a double.
        if (rules.maxDarts >= 3) {
            for (first in Dart.ALL_DARTS) {
                val afterFirst = score - first.score
                if (afterFirst < 2) continue
                for (second in Dart.ALL_DARTS) {
                    val finish = doublesByScore[afterFirst - second.score] ?: continue
                    tiers.getOrPut(3) { mutableListOf() } += CheckoutRoute(listOf(first, second, finish))
                }
            }
        }

        return tiers.mapValues { (_, routes) -> routes.sortedWith(ROUTE_COMPARATOR) }
    }

    private fun costBreakdown(route: CheckoutRoute): List<Int> = buildList {
        for (index in 0 until route.dartCount - 1) add(rules.setupCost(route.darts[index]))
        add(rules.doubleCost(route.finishingDart))
    }

    /**
     * Compares total cost, then the per-dart cost sequence (so cleaner early setup wins ties), then
     * dart order as a final deterministic tie-break.
     */
    private val ROUTE_COMPARATOR: Comparator<CheckoutRoute> = Comparator { left, right ->
        val leftCosts = costBreakdown(left)
        val rightCosts = costBreakdown(right)

        leftCosts.sum().compareTo(rightCosts.sum()).takeIf { it != 0 }?.let { return@Comparator it }

        for (index in 0 until minOf(leftCosts.size, rightCosts.size)) {
            leftCosts[index].compareTo(rightCosts[index]).takeIf { it != 0 }?.let { return@Comparator it }
        }

        for (index in 0 until minOf(left.dartCount, right.dartCount)) {
            compareDarts(left.darts[index], right.darts[index]).takeIf { it != 0 }?.let { return@Comparator it }
        }
        left.dartCount.compareTo(right.dartCount)
    }

    private fun compareDarts(left: Dart, right: Dart): Int {
        val segmentOrder = right.segment.compareTo(left.segment)
        return if (segmentOrder != 0) segmentOrder else left.multiplier.ordinal.compareTo(right.multiplier.ordinal)
    }
}
