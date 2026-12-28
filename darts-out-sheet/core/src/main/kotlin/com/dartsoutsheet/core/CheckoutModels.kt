package com.dartsoutsheet.core

/** How a remaining score relates to a double-out checkout. */
enum class CheckoutStatus {
    /** Score is zero: the leg is already won. */
    FINISHED,

    /** At least one checkout route exists within the requested dart limit. */
    CHECKOUT,

    /** One of the classic impossible three-dart finishes (159, 162, 163, 165, 166, 168, 169). */
    BOGEY,

    /** No checkout with the allowed darts (for example 1, or a score needing more than maxDarts). */
    NO_CHECKOUT,

    /** Above the maximum checkout (170 with three darts). */
    TOO_HIGH,

    /** Negative score. */
    INVALID,
}

/** An ordered sequence of darts that takes a score to zero, finishing on a double. */
data class CheckoutRoute(val darts: List<Dart>) {

    init {
        require(darts.isNotEmpty()) { "A checkout route needs at least one dart" }
    }

    val score: Int get() = darts.sumOf { it.score }
    val dartCount: Int get() = darts.size
    val finishingDart: Dart get() = darts.last()
    val label: String get() = darts.joinToString(" ") { it.label }

    override fun toString(): String = label
}

/**
 * What to do when a setup treble is hit as a single instead.
 *
 * [remaining] is the score left after the single lands, [dartsLeft] is how many darts remain in the
 * visit, and [fallback] is the best route from there (or null when no finish is available).
 */
data class MissRoute(
    val dartIndex: Int,
    val intended: Dart,
    val hitSingle: Dart,
    val remaining: Int,
    val dartsLeft: Int,
    val fallback: CheckoutRoute?,
) {
    init {
        require(dartIndex >= 0) { "dartIndex must not be negative" }
        require(intended.multiplier == DartMultiplier.TREBLE) { "Miss routes only apply to setup trebles" }
        require(intended.asSingle() == hitSingle) { "hitSingle must be the single of the intended treble" }
        require(dartsLeft >= 1) { "A miss must leave at least one dart" }
        require(remaining >= 0) { "remaining must not be negative" }
    }

    val dartNumber: Int get() = dartIndex + 1
    val hasFallback: Boolean get() = fallback != null
}

/** Complete checkout answer for one remaining score. */
data class CheckoutInfo(
    val score: Int,
    val status: CheckoutStatus,
    /** Best route: the first custom route when one applies, otherwise the fewest-dart route. */
    val primary: CheckoutRoute?,
    /** Available routes grouped by exact dart count (1, 2 and/or 3), best first, capped per tier. */
    val routesByDarts: Map<Int, List<CheckoutRoute>>,
    /** Single-instead-of-treble fallbacks for the setup darts in [primary]. */
    val missRoutes: List<MissRoute>,
) {
    val isCheckout: Boolean get() = primary != null
    val isBogey: Boolean get() = status == CheckoutStatus.BOGEY
    val dartCount: Int? get() = primary?.dartCount

    /** Every listed route: [primary] first, then the remaining routes with shorter tiers first. */
    val allRoutes: List<CheckoutRoute>
        get() = buildList {
            val primaryRoute = primary
            val primaryDarts = primaryRoute?.darts
            if (primaryRoute != null) add(primaryRoute)
            routesByDarts.toSortedMap().values.flatten().forEach { route ->
                if (route.darts != primaryDarts) add(route)
            }
        }

    fun routesWithDarts(count: Int): List<CheckoutRoute> = routesByDarts[count].orEmpty()

    /** One-, two- and three-dart paths that are actually listed for this score. */
    val availableDartCounts: List<Int>
        get() = routesByDarts.keys.sorted()
}
