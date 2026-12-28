package com.dartsoutsheet.wear

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.core.ScoreInput

private enum class WearScreen { MAIN, KEYPAD, MISSES }

@Composable
fun WearApp() {
    val engine = remember { CheckoutEngine() }
    var score by rememberSaveable { mutableIntStateOf(121) }
    var screenName by rememberSaveable { mutableStateOf(WearScreen.MAIN.name) }
    var keypadBuffer by rememberSaveable { mutableStateOf("") }
    val screen = WearScreen.valueOf(screenName)

    BackHandler(enabled = screen != WearScreen.MAIN) {
        screenName = WearScreen.MAIN.name
    }

    when (screen) {
        WearScreen.MAIN -> {
            val info = remember(engine, score) { engine.lookup(score) }
            WearMainScreen(
                info = info,
                onStep = { delta -> score = wearStep(score, delta) },
                onOpenKeypad = {
                    keypadBuffer = ""
                    screenName = WearScreen.KEYPAD.name
                },
                onOpenMisses = { screenName = WearScreen.MISSES.name },
            )
        }

        WearScreen.KEYPAD -> WearKeypadScreen(
            buffer = keypadBuffer,
            onBufferChange = { keypadBuffer = it },
            onConfirm = {
                ScoreInput.toScore(keypadBuffer)?.let { typed -> score = typed }
                screenName = WearScreen.MAIN.name
            },
            onCancel = { screenName = WearScreen.MAIN.name },
        )

        WearScreen.MISSES -> {
            val info = remember(engine, score) { engine.lookup(score) }
            WearMissPlansScreen(
                info = info,
                onBack = { screenName = WearScreen.MAIN.name },
            )
        }
    }
}
