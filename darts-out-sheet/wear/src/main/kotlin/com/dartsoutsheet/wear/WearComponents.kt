package com.dartsoutsheet.wear

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutRoute
import com.dartsoutsheet.core.CheckoutStatus
import com.dartsoutsheet.core.Dart

fun wearBadgeColor(info: CheckoutInfo): Color = when {
    info.isBogey -> WearRed
    info.isCheckout -> WearLime
    info.status == CheckoutStatus.FINISHED -> WearCyan
    info.status == CheckoutStatus.TOO_HIGH -> WearAmber
    info.status == CheckoutStatus.INVALID -> WearRed
    else -> WearMuted
}

fun wearWarningColor(info: CheckoutInfo): Color = when {
    info.isBogey -> WearRed
    info.status == CheckoutStatus.TOO_HIGH -> WearAmber
    info.status == CheckoutStatus.FINISHED -> WearCyan
    else -> WearMuted
}

@Composable
fun WearBadge(
    info: CheckoutInfo,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val color = wearBadgeColor(info)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Text(
            text = wearBadgeText(info),
            modifier = Modifier.padding(horizontal = if (compact) 9.dp else 11.dp, vertical = if (compact) 3.dp else 4.dp),
            color = color,
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.1.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun WearDartChip(
    dart: Dart,
    isFinishing: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    mini: Boolean = false,
) {
    val shape = RoundedCornerShape(if (mini) 7.dp else if (compact) 9.dp else 11.dp)
    val minWidth: Dp = if (mini) 28.dp else if (compact) 42.dp else 46.dp
    val minHeight: Dp = if (mini) 22.dp else if (compact) 32.dp else 36.dp
    val fontSize: TextUnit = if (mini) 11.sp else if (compact) 15.sp else 17.sp
    val horizontalPadding: Dp = if (mini) 4.dp else if (compact) 9.dp else 10.dp

    Surface(
        modifier = modifier.defaultMinSize(minWidth = minWidth, minHeight = minHeight),
        shape = shape,
        color = if (isFinishing) WearLime else WearSurfaceRaised,
        contentColor = if (isFinishing) WearBg else WearText,
        border = if (isFinishing) null else BorderStroke(1.dp, WearBorder),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = dart.label,
                fontFamily = WearMono,
                fontWeight = FontWeight.Black,
                fontSize = fontSize,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun WearRouteChips(
    route: CheckoutRoute,
    compact: Boolean,
    modifier: Modifier = Modifier,
    mini: Boolean = false,
    spacing: Dp = if (mini) 3.dp else if (compact) 5.dp else 6.dp,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        route.darts.forEachIndexed { index, dart ->
            WearDartChip(
                dart = dart,
                isFinishing = index == route.darts.lastIndex,
                compact = compact,
                mini = mini,
            )
        }
    }
}

@Composable
fun WearStepButton(
    symbol: String,
    visualSize: Dp,
    hitSize: Dp,
    fontSize: TextUnit,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(hitSize)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(visualSize)
                .clip(CircleShape)
                .background(WearSurface)
                .border(1.dp, WearBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                color = WearText,
                fontSize = fontSize,
                lineHeight = fontSize,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Tiny label above a route row; used on the miss-plans cards. */
@Composable
fun WearKicker(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 9.sp,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.9.sp,
        maxLines = 1,
    )
}

