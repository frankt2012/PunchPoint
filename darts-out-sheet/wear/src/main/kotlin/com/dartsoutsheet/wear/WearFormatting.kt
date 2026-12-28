package com.dartsoutsheet.wear

import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutStatus
import com.dartsoutsheet.core.MissRoute
import com.dartsoutsheet.core.ScoreInput

/** Compact header pill text for the glance screen. */
fun wearBadgeText(info: CheckoutInfo): String = when {
    info.isBogey -> "BOGEY"
    info.isCheckout -> "${info.dartCount}-DART OUT"
    info.status == CheckoutStatus.FINISHED -> "FINISHED"
    info.status == CheckoutStatus.TOO_HIGH -> "TOO HIGH"
    info.status == CheckoutStatus.NO_CHECKOUT -> "NO OUT"
    info.status == CheckoutStatus.INVALID -> "INVALID"
    else -> "NO OUT"
}

/** Short status line shown where route chips would go when there is no checkout. */
fun wearWarningTitle(info: CheckoutInfo): String = when {
    info.isBogey -> "NO 3-DART OUT"
    info.status == CheckoutStatus.TOO_HIGH -> "ABOVE 170"
    info.status == CheckoutStatus.FINISHED -> "GAME SHOT"
    info.status == CheckoutStatus.INVALID -> "INVALID SCORE"
    else -> "NO OUT"
}

fun wearWarningDetail(info: CheckoutInfo): String = when {
    info.isBogey -> "Avoid leaving ${info.score}"
    info.status == CheckoutStatus.TOO_HIGH -> "Max out: T20 T20 Bull"
    info.status == CheckoutStatus.FINISHED -> "That leg is already won"
    info.status == CheckoutStatus.INVALID -> "Enter 0 to 999"
    info.score == 1 -> "Lowest finish is D1 (2)"
    else -> "No double-out in three darts"
}

/** Brief fallback summary for a miss card: "101 left → T17 Bull" or "46 left · no finish". */
fun wearMissSummary(miss: MissRoute): String {
    val fallback = miss.fallback
    return if (fallback != null) {
        "${miss.remaining} left → ${fallback.label}"
    } else {
        "${miss.remaining} left · no finish"
    }
}

/** Step the remaining score by [delta], clamped to the 0..999 range the display supports. */
fun wearStep(score: Int, delta: Int): Int = ScoreInput.step(score, delta)
