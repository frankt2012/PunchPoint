package com.dartsoutsheet.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutStatus
import com.dartsoutsheet.core.ScoreInput
import com.dartsoutsheet.mobile.ui.theme.Amber
import com.dartsoutsheet.mobile.ui.theme.Chalk
import com.dartsoutsheet.mobile.ui.theme.Cyan
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.Panel
import com.dartsoutsheet.mobile.ui.theme.PanelRaised
import com.dartsoutsheet.mobile.ui.theme.Red
import com.dartsoutsheet.mobile.ui.theme.ScoreMono
import com.dartsoutsheet.mobile.ui.theme.Stroke

private val KEYPAD_ROWS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("C", "0", "⌫"),
)

@Composable
fun QuickPadScreen(
    engine: CheckoutEngine,
    favorites: List<Int>,
    onToggleFavorite: (Int) -> Unit,
    onOpenScore: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var digits by rememberSaveable { mutableStateOf("121") }
    val score = ScoreInput.toScore(digits)
    val info = remember(engine, score) { score?.let { engine.lookup(it) } }

    val onKey: (String) -> Unit = { key ->
        digits = when (key) {
            "C" -> ScoreInput.clear()
            "⌫" -> ScoreInput.backspace(digits)
            else -> {
                val digit = key.singleOrNull()?.takeIf { it.isDigit() }
                if (digit != null) ScoreInput.append(digits, digit) else digits
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wideLayout = maxWidth >= 700.dp
        if (wideLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    QuickPadHeader()
                    Spacer(Modifier.height(14.dp))
                    ScoreDisplayPanel(
                        score = score,
                        info = info,
                        isPinned = score != null && score in favorites,
                        onTogglePin = { score?.let(onToggleFavorite) },
                        onOpenScore = onOpenScore,
                    )
                }
                Keypad(
                    onKey = onKey,
                    modifier = Modifier.width(340.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                QuickPadHeader()
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    ScoreDisplayPanel(
                        score = score,
                        info = info,
                        isPinned = score != null && score in favorites,
                        onTogglePin = { score?.let(onToggleFavorite) },
                        onOpenScore = onOpenScore,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Keypad(onKey = onKey, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun QuickPadHeader() {
    Column {
        Text(
            text = "QUICK SCORE LOOKUP",
            color = Lime,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.5.sp,
        )
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "Quick Pad",
                color = Chalk,
                fontSize = 28.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "Live result",
                color = Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
    }
}

@Composable
private fun ScoreDisplayPanel(
    score: Int?,
    info: CheckoutInfo?,
    isPinned: Boolean,
    onTogglePin: () -> Unit,
    onOpenScore: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val canPin = score != null && score in 2..170
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = Panel,
        border = BorderStroke(1.dp, if (info?.isBogey == true) Red.copy(alpha = 0.35f) else Stroke),
    ) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "REMAINING",
                        color = Muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = score?.toString() ?: "—",
                            color = when {
                                score == null -> Muted.copy(alpha = 0.45f)
                                info?.isBogey == true -> Red
                                else -> Chalk
                            },
                            fontFamily = ScoreMono,
                            fontWeight = FontWeight.Black,
                            fontSize = 64.sp,
                            lineHeight = 64.sp,
                        )
                        if (info != null) {
                            Spacer(Modifier.width(10.dp))
                            StatusPill(
                                text = primaryBadgeText(info),
                                color = primaryBadgeColor(info),
                                modifier = Modifier.padding(bottom = 10.dp),
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onTogglePin,
                    enabled = canPin,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = if (isPinned) "Unpin score" else "Pin score",
                        tint = when {
                            !canPin -> Muted.copy(alpha = 0.2f)
                            isPinned -> Lime
                            else -> Muted.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            ScoreResultBody(score = score, info = info)

            if (info != null && score != null && score in 2..170) {
                Spacer(Modifier.height(2.dp))
                TextButton(
                    onClick = { onOpenScore(score) },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = if (info.isCheckout) "All routes & miss plans →" else "More detail →",
                        color = Cyan,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreResultBody(
    score: Int?,
    info: CheckoutInfo?,
) {
    val primary = info?.primary
    when {
        score == null || info == null -> {
            Text(
                text = "Tap the keypad to enter a score. Press C to clear.",
                color = Muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }

        info.isCheckout && primary != null -> {
            Column {
                RouteChips(
                    route = primary,
                    size = DartChipSize.Large,
                    spacing = 8.dp,
                )
                Spacer(Modifier.height(10.dp))
                if (info.missRoutes.isEmpty()) {
                    Text(
                        text = "No treble setup to miss on this route — throw it straight.",
                        color = Muted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        info.missRoutes.forEach { miss ->
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(6.dp)
                                        .background(if (miss.hasFallback) Cyan else Red, CircleShape),
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = missLine(miss),
                                    color = if (miss.hasFallback) Chalk else Muted,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        info.isBogey -> {
            WarningBlock(
                title = "Bogey number",
                body = "No three-dart double-out exists for ${info.score}. Avoid leaving it.",
                color = Red,
            )
        }

        info.status == CheckoutStatus.TOO_HIGH -> {
            WarningBlock(
                title = "Too high",
                body = "${info.score} is above 170. The highest three-dart out is T20 T20 Bull.",
                color = Amber,
            )
        }

        info.status == CheckoutStatus.FINISHED -> {
            WarningBlock(
                title = "Game shot!",
                body = "Score is zero — that leg is already finished.",
                color = Cyan,
            )
        }

        info.status == CheckoutStatus.NO_CHECKOUT -> {
            WarningBlock(
                title = "No out",
                body = if (info.score == 1) {
                    "A double is worth at least 2, so 1 cannot be finished."
                } else {
                    "No double-out in three darts from here."
                },
                color = Muted,
            )
        }

        else -> {
            WarningBlock(
                title = "No checkout",
                body = "That score has no double-out in three darts.",
                color = Muted,
            )
        }
    }
}

@Composable
private fun WarningBlock(
    title: String,
    body: String,
    color: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = title,
                color = color,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = body,
                color = Chalk,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun Keypad(
    onKey: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        KEYPAD_ROWS.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { key ->
                    val isAction = key == "C" || key == "⌫"
                    val description = when (key) {
                        "C" -> "Clear score"
                        "⌫" -> "Backspace"
                        else -> "Digit $key"
                    }
                    Surface(
                        onClick = { onKey(key) },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .semantics { contentDescription = description },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isAction) PanelRaised else Panel,
                        border = BorderStroke(1.dp, Stroke),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = key,
                                color = if (isAction) Amber else Chalk,
                                fontFamily = if (isAction) FontFamily.Default else ScoreMono,
                                fontWeight = FontWeight.Black,
                                fontSize = if (isAction) 19.sp else 24.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
