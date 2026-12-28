package com.dartsoutsheet.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutRoute
import com.dartsoutsheet.core.CheckoutStatus
import com.dartsoutsheet.core.Dart
import com.dartsoutsheet.core.MissRoute
import com.dartsoutsheet.mobile.ui.theme.Amber
import com.dartsoutsheet.mobile.ui.theme.Chalk
import com.dartsoutsheet.mobile.ui.theme.Cyan
import com.dartsoutsheet.mobile.ui.theme.Ink
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.PanelRaised
import com.dartsoutsheet.mobile.ui.theme.Red
import com.dartsoutsheet.mobile.ui.theme.ScoreMono
import com.dartsoutsheet.mobile.ui.theme.Stroke

enum class DartChipSize { Small, Medium, Large }

@Composable
fun DartChip(
    dart: Dart,
    isFinishing: Boolean,
    modifier: Modifier = Modifier,
    size: DartChipSize = DartChipSize.Medium,
) {
    val shape = when (size) {
        DartChipSize.Small -> RoundedCornerShape(9.dp)
        DartChipSize.Medium -> RoundedCornerShape(12.dp)
        DartChipSize.Large -> RoundedCornerShape(16.dp)
    }
    val minWidth: Dp = when (size) {
        DartChipSize.Small -> 40.dp
        DartChipSize.Medium -> 52.dp
        DartChipSize.Large -> 68.dp
    }
    val minHeight: Dp = when (size) {
        DartChipSize.Small -> 30.dp
        DartChipSize.Medium -> 40.dp
        DartChipSize.Large -> 52.dp
    }
    val fontSize: TextUnit = when (size) {
        DartChipSize.Small -> 13.sp
        DartChipSize.Medium -> 16.sp
        DartChipSize.Large -> 22.sp
    }
    val horizontalPadding: Dp = when (size) {
        DartChipSize.Small -> 8.dp
        DartChipSize.Medium -> 11.dp
        DartChipSize.Large -> 15.dp
    }

    Surface(
        modifier = modifier.defaultMinSize(minWidth = minWidth, minHeight = minHeight),
        shape = shape,
        color = if (isFinishing) Lime else PanelRaised,
        contentColor = if (isFinishing) Ink else Chalk,
        border = if (isFinishing) null else BorderStroke(1.dp, Stroke),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = dart.label,
                fontFamily = ScoreMono,
                fontWeight = FontWeight.Black,
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

@Composable
fun RouteChips(
    route: CheckoutRoute,
    modifier: Modifier = Modifier,
    size: DartChipSize = DartChipSize.Medium,
    spacing: Dp = 6.dp,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        route.darts.forEachIndexed { index, dart ->
            DartChip(
                dart = dart,
                isFinishing = index == route.darts.lastIndex,
                size = size,
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.7.sp,
            maxLines = 1,
        )
    }
}

fun primaryBadgeText(info: CheckoutInfo): String = when {
    info.isBogey -> "BOGEY"
    info.isCheckout -> "${info.dartCount}-DART"
    info.status == CheckoutStatus.FINISHED -> "DONE"
    info.status == CheckoutStatus.TOO_HIGH -> "TOO HIGH"
    info.status == CheckoutStatus.INVALID -> "INVALID"
    else -> "NO OUT"
}

fun primaryBadgeColor(info: CheckoutInfo): Color = when {
    info.isBogey -> Red
    info.isCheckout -> Lime
    info.status == CheckoutStatus.FINISHED -> Cyan
    info.status == CheckoutStatus.TOO_HIGH -> Amber
    info.status == CheckoutStatus.INVALID -> Red
    else -> Muted
}

/** One-line fallback used on cards and the Quick Pad: "If T20 → S20: 101 left → T17 Bull". */
fun missLine(miss: MissRoute): String {
    val afterMiss = "${miss.intended.label} → ${miss.hitSingle.label} · ${miss.remaining} left"
    val fallback = miss.fallback
    return if (fallback != null) {
        "If $afterMiss → ${fallback.label}"
    } else {
        "If $afterMiss · no finish"
    }
}

/** More explicit version for the detail sheet. */
fun missDetailLine(miss: MissRoute): String {
    val darts = if (miss.dartsLeft == 1) "1 dart" else "${miss.dartsLeft} darts"
    val hit = "${miss.intended.label} → ${miss.hitSingle.label} (${miss.hitSingle.score})"
    val fallback = miss.fallback
    return if (fallback != null) {
        "Dart ${miss.dartNumber}: $hit · ${miss.remaining} left with $darts → ${fallback.label}"
    } else {
        "Dart ${miss.dartNumber}: $hit · ${miss.remaining} left with $darts · no finish from here"
    }
}
