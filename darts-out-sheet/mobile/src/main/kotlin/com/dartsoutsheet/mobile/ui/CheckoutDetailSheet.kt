package com.dartsoutsheet.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutRoute
import com.dartsoutsheet.core.CheckoutRules
import com.dartsoutsheet.core.CheckoutStatus
import com.dartsoutsheet.core.MissRoute
import com.dartsoutsheet.mobile.ui.theme.Amber
import com.dartsoutsheet.mobile.ui.theme.Chalk
import com.dartsoutsheet.mobile.ui.theme.Cyan
import com.dartsoutsheet.mobile.ui.theme.Ink
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.Panel
import com.dartsoutsheet.mobile.ui.theme.PanelRaised
import com.dartsoutsheet.mobile.ui.theme.Red
import com.dartsoutsheet.mobile.ui.theme.ScoreMono
import com.dartsoutsheet.mobile.ui.theme.Stroke

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutDetailSheet(
    engine: CheckoutEngine,
    score: Int,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    onDismiss: () -> Unit,
    onSelectScore: (Int) -> Unit,
) {
    val info = remember(engine, score) { engine.lookup(score) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Panel,
        contentColor = Chalk,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Stroke) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CHECKOUT DETAIL",
                        color = Lime,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = score.toString(),
                            color = if (info.isBogey) Red else Chalk,
                            fontFamily = ScoreMono,
                            fontWeight = FontWeight.Black,
                            fontSize = 52.sp,
                            lineHeight = 54.sp,
                        )
                        Spacer(Modifier.width(10.dp))
                        StatusPill(
                            text = primaryBadgeText(info),
                            color = primaryBadgeColor(info),
                            modifier = Modifier.padding(bottom = 9.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onTogglePin,
                    enabled = score in 2..170,
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = if (isPinned) "Unpin $score" else "Pin $score",
                        tint = when {
                            score !in 2..170 -> Muted.copy(alpha = 0.2f)
                            isPinned -> Lime
                            else -> Muted.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = Muted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            val primary = info.primary
            when {
                info.isCheckout && primary != null -> {
                    RecommendedOutCard(primary)
                    Spacer(Modifier.height(18.dp))

                    SectionLabel("IF YOU MISS THE TREBLE")
                    Spacer(Modifier.height(8.dp))
                    if (info.missRoutes.isEmpty()) {
                        InfoCard(
                            title = "Nothing to miss on this route",
                            body = "There is no treble setup dart here — throw the finish straight.",
                            color = Cyan,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            info.missRoutes.forEach { miss -> MissRouteCard(miss) }
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    SectionLabel("OTHER WAYS OUT")
                    Spacer(Modifier.height(8.dp))
                    OtherRoutesSection(info)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Ranked for double-out darts, preferring D20, D16, D8 and Bull finishes with clean T20/T19/T18 setups.",
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                    )
                }

                else -> {
                    StatusBody(info)
                    val nearby = remember(engine, score) { nearbyCheckouts(engine, score) }
                    if (nearby.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        SectionLabel(if (info.isBogey) "NEAREST OUTS TO LEAVE INSTEAD" else "NEAREST CHECKOUTS")
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            nearby.forEach { candidate ->
                                NearbyOutCard(
                                    candidate = candidate,
                                    onClick = { onSelectScore(candidate.score) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendedOutCard(route: CheckoutRoute) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Ink,
        border = BorderStroke(1.dp, Lime.copy(alpha = 0.32f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "RECOMMENDED OUT",
                    color = Lime,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.3.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${route.dartCount} ${if (route.dartCount == 1) "dart" else "darts"} · ${route.score} pts",
                    color = Muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(14.dp))
            RouteChips(
                route = route,
                size = DartChipSize.Large,
                spacing = 8.dp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Finish on ${route.finishingDart.label} (${route.finishingDart.score}).",
                color = Muted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun MissRouteCard(miss: MissRoute) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PanelRaised,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(text = "DART ${miss.dartNumber}", color = Amber)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${miss.intended.label} → ${miss.hitSingle.label}",
                    color = Chalk,
                    fontFamily = ScoreMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${miss.remaining} left",
                    color = Chalk,
                    fontFamily = ScoreMono,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                )
            }
            Spacer(Modifier.height(9.dp))

            val fallback = miss.fallback
            if (fallback != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "FALLBACK · ${if (miss.dartsLeft == 1) "1 DART" else "${miss.dartsLeft} DARTS"} LEFT",
                            color = Cyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.0.sp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${miss.remaining} is still out.",
                            color = Muted,
                            fontSize = 12.sp,
                        )
                    }
                    RouteChips(
                        route = fallback,
                        size = DartChipSize.Small,
                        spacing = 5.dp,
                    )
                }
            } else {
                Text(
                    text = "NO FINISH FROM HERE",
                    color = Red,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.0.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (miss.dartsLeft == 1) {
                        "A single instead of the treble leaves ${miss.remaining}, which is not a one-dart double-out."
                    } else {
                        "A single instead of the treble leaves ${miss.remaining}; that is not a finish in ${miss.dartsLeft} darts."
                    },
                    color = Muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun OtherRoutesSection(info: CheckoutInfo) {
    val otherTiers = info.availableDartCounts.mapNotNull { dartCount ->
        val routes = info.routesWithDarts(dartCount).filterNot { it.darts == info.primary?.darts }
        if (routes.isEmpty()) null else dartCount to routes
    }

    if (otherTiers.isEmpty()) {
        InfoCard(
            title = "No other listed routes",
            body = "That is the only checkout for this score in the top ${CheckoutRules().alternativesPerTier} routes.",
            color = Muted,
        )
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        otherTiers.forEach { (dartCount, routes) ->
            Column {
                Text(
                    text = "$dartCount ${if (dartCount == 1) "DART" else "DARTS"}",
                    color = Muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    routes.forEach { route ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(13.dp),
                            color = Panel,
                            border = BorderStroke(1.dp, Stroke),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RouteChips(
                                    route = route,
                                    size = DartChipSize.Small,
                                    spacing = 5.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBody(info: CheckoutInfo) {
    val (title, body, color) = when (info.status) {
        CheckoutStatus.BOGEY -> Triple(
            "Bogey number",
            "${info.score} cannot be finished in three darts. Every other score from 2 to 170 can — avoid leaving this one.",
            Red,
        )

        CheckoutStatus.TOO_HIGH -> Triple(
            "Too high",
            "${info.score} is above the maximum three-dart checkout of 170 (T20 T20 Bull).",
            Amber,
        )

        CheckoutStatus.NO_CHECKOUT -> Triple(
            "No checkout",
            if (info.score == 1) {
                "A double is worth at least 2, so 1 cannot be finished. Leave a checkout number instead."
            } else {
                "No double-out is available in three darts from ${info.score}."
            },
            Muted,
        )

        CheckoutStatus.FINISHED -> Triple(
            "Game shot!",
            "Score is zero — that leg is already finished.",
            Cyan,
        )

        CheckoutStatus.INVALID -> Triple(
            "Not a valid score",
            "Enter a remaining score from 0 to 999.",
            Red,
        )

        CheckoutStatus.CHECKOUT -> Triple("Checkout", "Pick a route below.", Lime)
    }

    InfoCard(title = title, body = body, color = color)

    if (info.isBogey) {
        Spacer(Modifier.height(12.dp))
        SectionLabel("ALL SEVEN BOGEY NUMBERS")
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CheckoutRules.BOGEY_NUMBERS.sorted().forEach { bogey ->
                StatusPill(
                    text = bogey.toString(),
                    color = if (bogey == info.score) Red else Muted,
                )
            }
        }
    }
}

@Composable
private fun NearbyOutCard(
    candidate: CheckoutInfo,
    onClick: () -> Unit,
) {
    val primary = candidate.primary ?: return
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = PanelRaised,
        border = BorderStroke(1.dp, Stroke),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = candidate.score.toString(),
                color = Chalk,
                fontFamily = ScoreMono,
                fontWeight = FontWeight.Black,
                fontSize = 22.sp,
                modifier = Modifier.width(54.dp),
            )
            RouteChips(
                route = primary,
                size = DartChipSize.Small,
                spacing = 5.dp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "View →",
                color = Cyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.3.sp,
    )
}

@Composable
private fun InfoCard(
    title: String,
    body: String,
    color: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = color,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = body,
                color = Chalk,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

/** Closest higher and lower checkouts around [score], useful when a score is a bogey or too high. */
private fun nearbyCheckouts(engine: CheckoutEngine, score: Int, maxScore: Int = 170): List<CheckoutInfo> {
    val below = (score - 1 downTo 2).asSequence()
        .map(engine::lookup)
        .firstOrNull { it.isCheckout }
    val above = (score + 1..maxScore).asSequence()
        .map(engine::lookup)
        .firstOrNull { it.isCheckout }
    return listOfNotNull(above, below)
}
