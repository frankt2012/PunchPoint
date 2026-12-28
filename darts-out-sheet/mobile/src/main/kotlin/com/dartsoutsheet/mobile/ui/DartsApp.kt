package com.dartsoutsheet.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.mobile.data.FavoritesCodec
import com.dartsoutsheet.mobile.data.FavoritesStore
import com.dartsoutsheet.mobile.ui.theme.Ink
import com.dartsoutsheet.mobile.ui.theme.Lime
import com.dartsoutsheet.mobile.ui.theme.Muted
import com.dartsoutsheet.mobile.ui.theme.Panel

private enum class DartsTab(val label: String, val icon: ImageVector) {
    OUT_SHEET("Out Sheet", Icons.AutoMirrored.Filled.List),
    QUICK_PAD("Quick Pad", Icons.Filled.Create),
    PINNED("Pinned", Icons.Filled.Star),
}

@Composable
fun DartsApp() {
    val engine = remember { CheckoutEngine() }
    val context = LocalContext.current
    val favoritesStore = remember(context) { FavoritesStore(context.applicationContext) }

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(favoritesStore.load()) }
    var detailScore by rememberSaveable { mutableStateOf<Int?>(null) }

    val selectedTab = DartsTab.entries[selectedTabIndex]
    val toggleFavorite: (Int) -> Unit = { score ->
        val updated = FavoritesCodec.toggle(favorites, score)
        favorites = updated
        favoritesStore.save(updated)
    }
    val openScore: (Int) -> Unit = { score -> detailScore = score }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Ink,
        bottomBar = {
            NavigationBar(
                containerColor = Panel,
                tonalElevation = 0.dp,
            ) {
                DartsTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(imageVector = tab.icon, contentDescription = null) },
                        label = {
                            Text(
                                text = tab.label,
                                fontWeight = if (selectedTabIndex == index) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Ink,
                            selectedTextColor = Lime,
                            indicatorColor = Lime,
                            unselectedIconColor = Muted,
                            unselectedTextColor = Muted,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                DartsTab.OUT_SHEET -> OutSheetScreen(
                    engine = engine,
                    favorites = favorites,
                    onToggleFavorite = toggleFavorite,
                    onOpenScore = openScore,
                )

                DartsTab.QUICK_PAD -> QuickPadScreen(
                    engine = engine,
                    favorites = favorites,
                    onToggleFavorite = toggleFavorite,
                    onOpenScore = openScore,
                )

                DartsTab.PINNED -> PinnedScreen(
                    engine = engine,
                    favorites = favorites,
                    onToggleFavorite = toggleFavorite,
                    onOpenScore = openScore,
                    onBrowseOutSheet = { selectedTabIndex = DartsTab.OUT_SHEET.ordinal },
                    onOpenQuickPad = { selectedTabIndex = DartsTab.QUICK_PAD.ordinal },
                )
            }
        }
    }

    detailScore?.let { score ->
        CheckoutDetailSheet(
            engine = engine,
            score = score,
            isPinned = score in favorites,
            onTogglePin = { toggleFavorite(score) },
            onDismiss = { detailScore = null },
            onSelectScore = { nextScore -> detailScore = nextScore },
        )
    }
}
