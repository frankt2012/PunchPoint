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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.core.CheckoutInfo
import com.dartsoutsheet.core.CheckoutSearch
import com.dartsoutsheet.mobile.ui.theme.Chalk
import com.dartsoutsheet.mobile.ui.theme.Ink
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.Panel
import com.dartsoutsheet.mobile.ui.theme.Red
import com.dartsoutsheet.mobile.ui.theme.ScoreMono
import com.dartsoutsheet.mobile.ui.theme.Stroke

private enum class OutSheetFilter(val label: String) {
    ALL("All"),
    ONE_DART("1 dart"),
    TWO_DARTS("2 darts"),
    THREE_DARTS("3 darts"),
    BOGEYS("Bogeys");

    fun matches(info: CheckoutInfo): Boolean = when (this) {
        ALL -> true
        ONE_DART -> info.isCheckout && info.dartCount == 1
        TWO_DARTS -> info.isCheckout && info.dartCount == 2
        THREE_DARTS -> info.isCheckout && info.dartCount == 3
        BOGEYS -> info.isBogey
    }
}

@Composable
fun OutSheetScreen(
    engine: CheckoutEngine,
    favorites: List<Int>,
    onToggleFavorite: (Int) -> Unit,
    onOpenScore: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chart = remember(engine) { engine.chart() }
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(OutSheetFilter.ALL.name) }
    val filter = OutSheetFilter.valueOf(filterName)
    val focusManager = LocalFocusManager.current

    val base = remember(chart, filter) { chart.filter(filter::matches) }
    val results = remember(base, query) { CheckoutSearch.filter(base, query) }

    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DOUBLE-OUT · THREE DARTS",
                        color = Lime,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Out Sheet",
                        color = Chalk,
                        fontSize = 32.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Text(
                    text = "170 → 2",
                    color = Muted,
                    fontFamily = ScoreMono,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.replace("\n", " ").take(28) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "Score or dart — e.g. 121, 96, D16",
                        color = Muted.copy(alpha = 0.72f),
                        fontSize = 15.sp,
                    )
                },
                leadingIcon = {
                    Icon(imageVector = Icons.Filled.Search, contentDescription = null, tint = Muted)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(imageVector = Icons.Filled.Clear, contentDescription = "Clear search", tint = Muted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Panel,
                    unfocusedContainerColor = Panel,
                    focusedBorderColor = Lime,
                    unfocusedBorderColor = Stroke,
                    focusedTextColor = Chalk,
                    unfocusedTextColor = Chalk,
                    cursorColor = Lime,
                ),
            )

            Spacer(Modifier.height(10.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 8.dp),
            ) {
                items(OutSheetFilter.entries.toList()) { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filterName = item.name },
                        label = {
                            Text(
                                text = item.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Panel,
                            labelColor = Muted,
                            selectedContainerColor = Lime,
                            selectedLabelColor = Ink,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            val summary = buildString {
                append(results.size)
                append(if (results.size == 1) " score" else " scores")
                if (query.isNotBlank()) append(" for \"${query.trim()}\"")
                if (filter != OutSheetFilter.ALL) append(" · ${filter.label}")
            }
            Text(
                text = summary,
                color = Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        Spacer(Modifier.height(8.dp))

        if (results.isEmpty()) {
            EmptySearchState(
                query = query,
                onClear = {
                    query = ""
                    filterName = OutSheetFilter.ALL.name
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items = results, key = { it.score }) { info ->
                    OutSheetRow(
                        info = info,
                        isPinned = info.score in favorites,
                        onToggleFavorite = { onToggleFavorite(info.score) },
                        onClick = {
                            focusManager.clearFocus()
                            onOpenScore(info.score)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun OutSheetRow(
    info: CheckoutInfo,
    isPinned: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Panel,
        border = BorderStroke(1.dp, if (info.isBogey) Red.copy(alpha = 0.32f) else Stroke),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 2.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.width(72.dp)) {
                Text(
                    text = info.score.toString(),
                    color = if (info.isBogey) Red else Chalk,
                    fontFamily = ScoreMono,
                    fontWeight = FontWeight.Black,
                    fontSize = 27.sp,
                    lineHeight = 30.sp,
                )
                Spacer(Modifier.height(3.dp))
                StatusPill(
                    text = primaryBadgeText(info),
                    color = primaryBadgeColor(info),
                )
            }

            Spacer(Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                val primary = info.primary
                if (primary != null) {
                    RouteChips(
                        route = primary,
                        size = DartChipSize.Small,
                        spacing = 5.dp,
                    )
                    val usefulMiss = info.missRoutes.firstOrNull { it.hasFallback }
                    if (usefulMiss != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = missLine(usefulMiss),
                            color = Muted,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = if (info.isBogey) "Bogey number" else "No checkout",
                        color = if (info.isBogey) Red else Chalk,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (info.isBogey) "Impossible in three darts" else "No double-out available",
                        color = Muted,
                        fontSize = 12.sp,
                    )
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(46.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = if (isPinned) "Unpin ${info.score}" else "Pin ${info.score}",
                    tint = if (isPinned) Lime else Muted.copy(alpha = 0.4f),
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptySearchState(
    query: String,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = Muted,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "No scores found",
            color = Chalk,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (query.isNotBlank()) {
                "Nothing matches \"${query.trim()}\". Try a score from 2 to 170 or a dart like D16."
            } else {
                "No scores in this filter."
            },
            color = Muted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onClear) {
            Text(text = "Clear search and filters", color = Lime, fontWeight = FontWeight.Bold)
        }
    }
}
