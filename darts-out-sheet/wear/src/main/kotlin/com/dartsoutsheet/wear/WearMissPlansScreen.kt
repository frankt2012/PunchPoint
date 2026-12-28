package com.dartsoutsheet.wear

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.MissRoute

/** Secondary screen: one compact card per setup treble that can be hit as a single instead. */
@Composable
fun WearMissPlansScreen(
    info: CheckoutInfo,
    onBack: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val round = configuration.screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK ==
        Configuration.SCREENLAYOUT_ROUND_YES

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(WearBg),
    ) {
        val compact = maxWidth < 210.dp || maxHeight < 210.dp
        val horizontalPadding = when {
            round && compact -> 26.dp
            round -> 34.dp
            compact -> 10.dp
            else -> 16.dp
        }
        val topPadding = when {
            round && compact -> 24.dp
            round -> 24.dp
            compact -> 8.dp
            else -> 14.dp
        }
        val bottomPadding = if (compact) 10.dp else 16.dp
        val backSize = if (compact) 32.dp else 36.dp
        val misses = info.missRoutes

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .padding(top = topPadding, bottom = bottomPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(backSize)
                        .clip(CircleShape)
                        .background(WearSurface)
                        .border(1.dp, WearBorder, CircleShape)
                        .clickable(role = Role.Button, onClick = onBack)
                        .semantics { contentDescription = "Back to checkout" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "‹",
                        color = WearText,
                        fontSize = if (compact) 21.sp else 24.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = if (compact) 21.sp else 24.sp,
                    )
                }
                Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    WearKicker(
                        text = "MISS PLANS",
                        color = WearLime,
                        fontSize = if (compact) 9.sp else 10.sp,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = "${info.score} LEFT",
                        color = WearText,
                        fontFamily = WearMono,
                        fontWeight = FontWeight.Black,
                        fontSize = if (compact) 14.sp else 16.sp,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(if (compact) 6.dp else 10.dp))

            if (misses.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = WearSurface,
                    border = BorderStroke(1.dp, WearBorder),
                ) {
                    Text(
                        text = "No treble setup to miss on this out. Throw the finish straight.",
                        modifier = Modifier.padding(if (compact) 9.dp else 12.dp),
                        color = WearMuted,
                        fontSize = if (compact) 11.sp else 13.sp,
                        lineHeight = if (compact) 15.sp else 18.sp,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
                    misses.forEach { miss -> WearMissCard(miss = miss, compact = compact) }
                }
            }
        }
    }
}

@Composable
private fun WearMissCard(
    miss: MissRoute,
    compact: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (compact) 12.dp else 14.dp),
        color = WearSurface,
        border = BorderStroke(1.dp, WearBorder),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 11.dp,
                vertical = if (compact) 6.dp else 9.dp,
            ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WearKicker(
                    text = "DART ${miss.dartNumber}",
                    color = WearAmber,
                    fontSize = if (compact) 8.sp else 9.sp,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "${miss.intended.label} → ${miss.hitSingle.label}",
                    color = WearText,
                    fontFamily = WearMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 11.sp else 12.sp,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(if (compact) 4.dp else 5.dp))

            val fallback = miss.fallback
            if (fallback != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${miss.remaining} left →",
                        color = WearMuted,
                        fontFamily = WearMono,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (compact) 9.sp else 10.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(3.dp))
                    WearRouteChips(
                        route = fallback,
                        compact = compact,
                        mini = true,
                    )
                }
            } else {
                Text(
                    text = wearMissSummary(miss),
                    color = WearRed,
                    fontFamily = WearMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 10.sp else 12.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
