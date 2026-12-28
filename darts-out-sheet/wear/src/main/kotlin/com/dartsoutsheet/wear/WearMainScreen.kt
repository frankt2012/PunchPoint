package com.dartsoutsheet.wear

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutStatus

/**
 * The glance screen: badge, giant score with large -/+ targets, the recommended dart chips, and a
 * compact footer that opens miss plans. The layout scales from small round watches to large square
 * ones; the root is focusable so the rotating crown steps the score.
 */
@Composable
fun WearMainScreen(
    info: CheckoutInfo,
    onStep: (Int) -> Unit,
    onOpenKeypad: () -> Unit,
    onOpenMisses: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val round = configuration.screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK ==
        Configuration.SCREENLAYOUT_ROUND_YES
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0D1C14), WearBg),
                    radius = 760f,
                ),
            )
            .onRotaryScrollEvent { event ->
                when {
                    event.verticalScrollPixels > 0f -> onStep(1)
                    event.verticalScrollPixels < 0f -> onStep(-1)
                }
                true
            }
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        val tiny = maxWidth < 190.dp || maxHeight < 190.dp
        val compact = maxWidth < 210.dp || maxHeight < 210.dp

        val horizontalPadding = when {
            maxWidth < 190.dp -> 6.dp
            compact -> 10.dp
            else -> 14.dp
        }
        val topPadding = if (compact) 12.dp else 18.dp
        val bottomPadding = if (compact) {
            if (round) 12.dp else 10.dp
        } else {
            16.dp
        }
        val scoreFont = when {
            tiny -> 38.sp
            compact -> 44.sp
            else -> 52.sp
        }
        val hitSize = when {
            tiny -> 38.dp
            compact -> 42.dp
            else -> 48.dp
        }
        val visualSize = hitSize - 4.dp
        val stepFont = when {
            tiny -> 20.sp
            compact -> 23.sp
            else -> 26.sp
        }
        val stepGap = if (tiny) 2.dp else if (compact) 3.dp else 4.dp
        val scoreColor = when {
            info.isBogey -> WearRed
            info.status == CheckoutStatus.TOO_HIGH || info.status == CheckoutStatus.INVALID -> WearAmber
            else -> WearText
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .padding(top = topPadding, bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            WearBadge(info = info, compact = compact)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(stepGap),
            ) {
                WearStepButton(
                    symbol = "−",
                    visualSize = visualSize,
                    hitSize = hitSize,
                    fontSize = stepFont,
                    description = "Decrease score by 1",
                    onClick = { onStep(-1) },
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button, onClick = onOpenKeypad)
                        .semantics { contentDescription = "Score ${info.score}. Tap to type a score." }
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = info.score.toString(),
                        color = scoreColor,
                        fontFamily = WearMono,
                        fontWeight = FontWeight.Black,
                        fontSize = scoreFont,
                        lineHeight = (scoreFont.value * 1.04f).sp,
                        maxLines = 1,
                    )
                }
                WearStepButton(
                    symbol = "+",
                    visualSize = visualSize,
                    hitSize = hitSize,
                    fontSize = stepFont,
                    description = "Increase score by 1",
                    onClick = { onStep(1) },
                )
            }

            val primary = info.primary
            if (info.isCheckout && primary != null) {
                WearRouteChips(
                    route = primary,
                    compact = compact,
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = wearWarningTitle(info),
                        color = wearWarningColor(info),
                        fontSize = if (compact) 15.sp else 18.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.1.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = wearWarningDetail(info),
                        color = WearMuted,
                        fontSize = if (compact) 10.sp else 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }

            if (info.missRoutes.isNotEmpty()) {
                val hasFallback = info.missRoutes.any { it.fallback != null }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onOpenMisses)
                        .semantics { contentDescription = "Open miss plans" }
                        .background(WearSurface)
                        .border(1.dp, WearBorder, RoundedCornerShape(50))
                        .padding(horizontal = if (compact) 11.dp else 13.dp, vertical = if (compact) 4.dp else 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (hasFallback) WearLime else WearMuted),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "MISS PLANS",
                        color = WearText,
                        fontSize = if (compact) 9.sp else 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.0.sp,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "›",
                        color = WearLime,
                        fontSize = if (compact) 13.sp else 15.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                    )
                }
            } else {
                Text(
                    text = "TAP SCORE TO TYPE",
                    color = WearMuted.copy(alpha = 0.7f),
                    fontSize = if (compact) 8.sp else 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.0.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}
