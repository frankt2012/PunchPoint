package com.dartsoutsheet.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.mobile.ui.theme.Chalk
import com.dartsoutsheet.mobile.ui.theme.Cyan
import com.dartsoutsheet.mobile.ui.theme.Ink
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.Panel
import com.dartsoutsheet.mobile.ui.theme.ScoreMono
import com.dartsoutsheet.mobile.ui.theme.Stroke

@Composable
fun PinnedScreen(
    engine: CheckoutEngine,
    favorites: List<Int>,
    onToggleFavorite: (Int) -> Unit,
    onOpenScore: (Int) -> Unit,
    onBrowseOutSheet: () -> Unit,
    onOpenQuickPad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val savedInfos = remember(engine, favorites) {
        favorites.filter { it in 2..170 }.map { engine.lookup(it) }
    }

    if (savedInfos.isEmpty()) {
        EmptyPinnedState(
            onBrowseOutSheet = onBrowseOutSheet,
            onOpenQuickPad = onOpenQuickPad,
            modifier = modifier,
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "YOUR SHORTLIST",
                        color = Lime,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Pinned",
                        color = Chalk,
                        fontSize = 32.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Text(
                    text = "${savedInfos.size} saved",
                    color = Muted,
                    fontFamily = ScoreMono,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Checkouts you saved for quick recall. Tap a row for alternatives and miss plans.",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }

        Spacer(Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(items = savedInfos, key = { it.score }) { info ->
                OutSheetRow(
                    info = info,
                    isPinned = true,
                    onToggleFavorite = { onToggleFavorite(info.score) },
                    onClick = { onOpenScore(info.score) },
                )
            }
        }
    }
}

@Composable
private fun EmptyPinnedState(
    onBrowseOutSheet: () -> Unit,
    onOpenQuickPad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(76.dp),
            shape = CircleShape,
            color = Panel,
            border = BorderStroke(1.dp, Lime.copy(alpha = 0.35f)),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = Lime,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Nothing pinned yet",
            color = Chalk,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Tap the star on any checkout in the Out Sheet or Quick Pad to keep it here for match night.",
            color = Muted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onBrowseOutSheet,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 13.dp),
        ) {
            Text(text = "Browse the Out Sheet", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onOpenQuickPad) {
            Text(text = "Or open the Quick Pad", color = Cyan, fontWeight = FontWeight.SemiBold)
        }
    }
}
