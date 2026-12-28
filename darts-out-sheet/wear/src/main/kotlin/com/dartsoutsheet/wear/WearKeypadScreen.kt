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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.ScoreInput

private val KEYPAD_ROWS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("X", "0", "OK"),
)

/**
 * Full-screen numeric entry. On round watches the rows use different widths (narrow top/bottom,
 * wide middle) so every key stays inside the circular safe area without scrolling.
 */
@Composable
fun WearKeypadScreen(
    buffer: String,
    onBufferChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val round = configuration.screenLayout and Configuration.SCREENLAYOUT_ROUND_MASK ==
        Configuration.SCREENLAYOUT_ROUND_YES
    val parsed = ScoreInput.toScore(buffer)
    val canConfirm = parsed != null

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B151D), WearBg))),
    ) {
        val compact = maxWidth < 210.dp || maxHeight < 210.dp
        val topPadding = when {
            round && compact -> 16.dp
            round -> 22.dp
            compact -> 8.dp
            else -> 14.dp
        }
        val bottomPadding = when {
            round -> 20.dp
            compact -> 8.dp
            else -> 14.dp
        }
        val previewHeight = if (compact) 24.dp else 30.dp
        val previewGap = if (compact) 2.dp else 4.dp
        val gridGap = if (compact) 2.dp else 4.dp
        val rowHeight = ((maxHeight - topPadding - bottomPadding - previewHeight - previewGap - gridGap * 3) / 4)
            .coerceIn(28.dp, 40.dp)

        val squareGridWidth = (maxWidth - 24.dp).coerceAtMost(170.dp)
        val previewWidth = when {
            round && compact -> 106.dp
            round -> 130.dp
            else -> (maxWidth - 32.dp).coerceAtMost(160.dp)
        }
        val outerRowWidth = when {
            round && compact -> 116.dp
            round -> 146.dp
            else -> squareGridWidth
        }
        val innerRowWidth = when {
            round && compact -> 150.dp
            round -> 192.dp
            else -> squareGridWidth
        }

        val previewKeyWidth = if (compact) 28.dp else 34.dp
        val previewFont = if (compact) 24.sp else 30.sp
        val keyFont = if (compact) 19.sp else 22.sp
        val actionFont = if (compact) 13.sp else 15.sp
        val corner = if (compact) 9.dp else 11.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .padding(top = topPadding, bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .width(previewWidth)
                    .height(previewHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PreviewKey(
                    label = "C",
                    description = "Clear typed score",
                    enabled = buffer.isNotEmpty(),
                    corner = corner,
                    fontSize = actionFont,
                    onClick = { onBufferChange(ScoreInput.clear()) },
                    modifier = Modifier
                        .width(previewKeyWidth)
                        .fillMaxHeight(),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = buffer.ifEmpty { "–" },
                        color = if (buffer.isEmpty()) WearMuted.copy(alpha = 0.45f) else WearText,
                        fontFamily = WearMono,
                        fontWeight = FontWeight.Black,
                        fontSize = previewFont,
                        lineHeight = previewFont,
                        maxLines = 1,
                    )
                }
                PreviewKey(
                    label = "⌫",
                    description = "Delete last digit",
                    enabled = buffer.isNotEmpty(),
                    corner = corner,
                    fontSize = actionFont,
                    onClick = { onBufferChange(ScoreInput.backspace(buffer)) },
                    modifier = Modifier
                        .width(previewKeyWidth)
                        .fillMaxHeight(),
                )
            }

            Spacer(Modifier.height(previewGap))

            KEYPAD_ROWS.forEachIndexed { rowIndex, keys ->
                val rowWidth = if (rowIndex == 0 || rowIndex == KEYPAD_ROWS.lastIndex) outerRowWidth else innerRowWidth
                Row(
                    modifier = Modifier
                        .width(rowWidth)
                        .height(rowHeight),
                    horizontalArrangement = Arrangement.spacedBy(gridGap),
                ) {
                    keys.forEach { key ->
                        val isOk = key == "OK"
                        val isCancel = key == "X"
                        val enabled = !isOk || canConfirm
                        val background = when {
                            isOk -> WearLime
                            isCancel -> WearSurfaceRaised
                            else -> WearSurface
                        }
                        val foreground = when {
                            isOk -> WearBg
                            isCancel -> WearAmber
                            else -> WearText
                        }
                        val labelFont: TextUnit = if (isOk || isCancel) actionFont else keyFont
                        val labelFamily = if (isOk || isCancel) FontFamily.Default else WearMono
                        val description = when (key) {
                            "X" -> "Cancel score entry"
                            "OK" -> "Confirm score"
                            else -> "Digit $key"
                        }
                        val shape = RoundedCornerShape(corner)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .background(if (enabled) background else background.copy(alpha = 0.3f))
                                .border(
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (isOk && enabled) Color.Transparent else WearBorder,
                                    ),
                                    shape = shape,
                                )
                                .clickable(enabled = enabled, role = Role.Button) {
                                    when (key) {
                                        "X" -> onCancel()
                                        "OK" -> if (canConfirm) onConfirm()
                                        else -> onBufferChange(ScoreInput.append(buffer, key[0]))
                                    }
                                }
                                .semantics { contentDescription = description },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = key,
                                color = if (enabled) foreground else foreground.copy(alpha = 0.4f),
                                fontFamily = labelFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = labelFont,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (rowIndex < KEYPAD_ROWS.lastIndex) Spacer(Modifier.height(gridGap))
            }
        }
    }
}

@Composable
private fun PreviewKey(
    label: String,
    description: String,
    enabled: Boolean,
    corner: Dp,
    fontSize: TextUnit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (enabled) WearSurfaceRaised else WearSurfaceRaised.copy(alpha = 0.35f))
            .border(1.dp, WearBorder.copy(alpha = if (enabled) 1f else 0.5f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (enabled) WearAmber else WearAmber.copy(alpha = 0.35f),
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
    }
}
