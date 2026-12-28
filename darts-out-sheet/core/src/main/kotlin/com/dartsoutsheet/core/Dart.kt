package com.dartsoutsheet.core

/** The three scoring rings on a dartboard. */
enum class DartMultiplier(val value: Int, val prefix: String) {
    SINGLE(1, "S"),
    DOUBLE(2, "D"),
    TREBLE(3, "T"),
}

/**
 * A single dart on a standard board.
 *
 * Segments are 1..20, or 25 for the bull. The outer bull is [Dart.OUTER_BULL] (25 points) and the
 * inner bull is [Dart.BULL] (50 points, a valid finishing double). A "triple bull" is not legal.
 */
data class Dart(val segment: Int, val multiplier: DartMultiplier) {

    val score: Int = segment * multiplier.value

    val isDouble: Boolean get() = multiplier == DartMultiplier.DOUBLE

    /** The finishing double for [score] when this dart is a double, otherwise null. */
    val label: String = when {
        segment == 25 && multiplier == DartMultiplier.DOUBLE -> "Bull"
        segment == 25 -> "25"
        else -> "${multiplier.prefix}$segment"
    }

    init {
        val legalSegment = segment in 1..20 || (segment == 25 && multiplier != DartMultiplier.TREBLE)
        require(legalSegment) { "Illegal dart: $segment x ${multiplier.prefix}" }
    }

    /** The single of the same segment, which is what a player hits when they miss the treble ring. */
    fun asSingle(): Dart? =
        if (multiplier == DartMultiplier.TREBLE) Dart(segment, DartMultiplier.SINGLE) else null

    override fun toString(): String = label

    companion object {
        val BULL: Dart = Dart(25, DartMultiplier.DOUBLE)
        val OUTER_BULL: Dart = Dart(25, DartMultiplier.SINGLE)

        fun single(segment: Int): Dart = Dart(segment, DartMultiplier.SINGLE)
        fun double(segment: Int): Dart = Dart(segment, DartMultiplier.DOUBLE)
        fun treble(segment: Int): Dart = Dart(segment, DartMultiplier.TREBLE)

        /** Every legal dart, including singles, doubles, trebles, 25 and Bull. */
        val ALL_DARTS: List<Dart> = buildList {
            for (segment in 1..20) {
                for (multiplier in DartMultiplier.entries) add(Dart(segment, multiplier))
            }
            add(OUTER_BULL)
            add(BULL)
        }

        /** Every legal finishing double: D1..D20 and Bull. */
        val ALL_DOUBLES: List<Dart> = (1..20).map { double(it) } + BULL
    }
}

/** Parses compact darts notation: "T20", "D16", "S5", "5", "25", "Bull". */
object DartNotation {

    fun parse(token: String): Dart {
        val text = token.trim()
        require(text.isNotEmpty()) { "Empty dart token" }

        when (text.lowercase()) {
            "bull", "b", "dbull", "d25", "bullseye", "50" -> return Dart.BULL
            "25", "s25", "ob", "outerbull", "outer_bull", "singlebull" -> return Dart.OUTER_BULL
        }

        if (text.length >= 2) {
            val prefix = text[0].uppercaseChar()
            val number = text.substring(1).toIntOrNull()
            if (number != null) {
                return when (prefix) {
                    'S' -> Dart.single(number.requireBoardSegment(text))
                    'D' -> Dart.double(number.requireBoardSegment(text))
                    'T' -> Dart.treble(number.requireBoardSegment(text))
                    else -> throw IllegalArgumentException("Unknown dart '$token'")
                }
            }
        }

        val bare = text.toIntOrNull()
        if (bare != null) return Dart.single(bare.requireBoardSegment(text))

        throw IllegalArgumentException("Unknown dart '$token'")
    }

    /** Parses whitespace- or comma-separated notation, e.g. "T20 T19 D20". */
    fun parseRoute(notation: String): List<Dart> =
        notation.trim()
            .split(Regex("[\\s,]+"))
            .filter { it.isNotBlank() }
            .map(::parse)

    /** Convenience vararg form for custom routes: `DartNotation.route("T20", "T19", "D20")`. */
    fun route(vararg tokens: String): List<Dart> = tokens.flatMap { parseRoute(it) }

    private fun Int.requireBoardSegment(token: String): Int {
        require(this in 1..20) { "Segment $this is out of range in '$token'" }
        return this
    }
}
