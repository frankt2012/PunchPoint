# Darts Out Sheet

A double-out checkout chart for **Android** and **Wear OS**, sharing one pure-Kotlin checkout engine.

- **Wear OS:** glanceable dark screen with a huge remaining score, big `−` / `+` targets, rotary-crown stepping, tap-to-type keypad, recommended dart chips and one-tap miss plans.
- **Android:** full searchable out sheet (170 → 2), live Quick Pad, pinned checkouts, and a detail sheet with recommended routes, shorter/longer alternatives and single-instead-of-treble fallbacks.
- **Shared core:** board model, checkout rules, route ranking, fallback logic, search and score-entry helpers, all covered by JVM unit tests.

## Screenshots from the emulator run

| Android Out Sheet | Android Quick Pad | Android detail (121) |
| --- | --- | --- |
| ![Out Sheet](docs/screenshots/android-out-sheet.png) | ![Quick Pad](docs/screenshots/android-quick-pad.png) | ![Detail 121](docs/screenshots/android-detail-121.png) |

| Android bogey detail | Android pinned |
| --- | --- |
| ![Bogey detail](docs/screenshots/android-detail-bogey.png) | ![Pinned](docs/screenshots/android-pinned.png) |

| Wear round · main (227 dp) | Wear round · miss plans | Wear round · keypad | Wear round · 170 |
| --- | --- | --- | --- |
| ![Wear round](docs/screenshots/wear-round-main.png) | ![Round miss plans](docs/screenshots/wear-round-miss-plans.png) | ![Round keypad](docs/screenshots/wear-round-keypad.png) | ![Round 170](docs/screenshots/wear-round-170.png) |
| **Wear square · main (180 dp)** | **Wear square · miss plans** | **Wear square · keypad** | **Wear square · 40** |
| ![Wear square](docs/screenshots/wear-square-main.png) | ![Square miss plans](docs/screenshots/wear-square-miss-plans.png) | ![Square keypad](docs/screenshots/wear-square-keypad.png) | ![Square 40](docs/screenshots/wear-square-40.png) |

More captures are in [`docs/screenshots/`](docs/screenshots/).

## Project layout

```text
darts-out-sheet/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/libs.versions.toml          # AGP 8.13.1, Kotlin 2.2.21, Compose BOM 2025.06.01
├── core/                              # pure Kotlin/JVM library — no Android dependencies
│   └── src/main/kotlin/com/dartsoutsheet/core/
│       ├── Dart.kt                    # Dart model + "T20"/"D16"/"Bull" parser
│       ├── CheckoutModels.kt          # CheckoutInfo, CheckoutRoute, MissRoute, statuses
│       ├── CheckoutRules.kt           # preferred doubles/setups, custom routes, bogeys
│       ├── CheckoutEngine.kt          # route generation, ranking, miss fallbacks, cache
│       ├── CheckoutSearch.kt          # out-sheet filtering
│       └── ScoreInput.kt              # score buffer + stepping helpers (in CheckoutSearch.kt)
│   └── src/test/kotlin/...            # 37 JVM unit tests
├── mobile/                            # Android phone/tablet app (Jetpack Compose, Material 3)
│   └── src/main/kotlin/com/dartsoutsheet/mobile/
│       ├── MainActivity.kt
│       ├── data/FavoritesStore.kt     # SharedPreferences + pure FavoritesCodec
│       └── ui/                        # OutSheetScreen, QuickPadScreen, PinnedScreen,
│                                      # CheckoutDetailSheet, DartsApp, theme
└── wear/                              # Wear OS app (Compose for Wear OS, standalone)
    └── src/main/kotlin/com/dartsoutsheet/wear/
        ├── MainActivity.kt / WearApp.kt
        ├── WearMainScreen.kt          # glance screen + rotary input
        ├── WearKeypadScreen.kt        # round-safe numeric entry
        ├── WearMissPlansScreen.kt     # single-instead-of-treble plans
        ├── WearComponents.kt / WearFormatting.kt / WearPalette.kt
```

Dependency direction: `mobile → core`, `wear → core`; `core` depends only on the Kotlin standard library. Both apps use the exact same `CheckoutEngine()` instance logic and rules.

## Checkout rules

- **Double-out only.** Every route ends on `D1..D20` or `Bull` (50). Scores range from **2 to 170**.
- **Bogey numbers** are flagged and never given a route: `159, 162, 163, 165, 166, 168, 169`.
- **Impossible regions / states** are explicit: `1` and negatives are `NO_CHECKOUT` / `INVALID`, `0` is `FINISHED`, anything above `170` is `TOO_HIGH`.
- **Available paths.** Routes are generated from the board for exactly 1, 2 and 3 darts. The primary route uses the fewest darts available unless a custom route overrides it; the detail sheet lists alternatives per tier (1, 2, 3 darts) so every available path is reachable.
- **Ranking.** Within a tier, routes are scored by:
  1. finishing-double preference — `D20`, `D16`, `D8`, `Bull` are the headline preferred doubles; other doubles follow a secondary order,
  2. clean setup darts — `T20`, `T19`, `T18` are preferred, then other trebles, then singles, then doubles,
  3. a per-dart cost tie-break so `T20 T17 Bull` beats `T19 T18 Bull`, for example.
- **Custom routes override.** A route in `customRoutes` becomes the primary for that score and is still validated; generated routes remain available as alternatives.
- **Miss fallbacks.** For each setup treble in the primary route, the engine computes what happens if the player hits the single of that segment instead. It then looks for the best route with the remaining darts in the visit. If no finish exists, the miss is still shown with `fallback = null` and the UI states "no finish from here".
  - `121 = T20 · T15 · D8`: miss dart 1 as `S20` → `101` left with 2 darts → **`T17 · Bull`**; miss dart 2 as `S15` → `46` left with 1 dart → no finish.
  - `170 = T20 · T20 · Bull`: `S20` on dart 1 leaves `150` with 2 darts → no finish (two darts can take out at most 110); dart 2 as `S20` leaves `90` with 1 dart → no finish.
  - `127 = T20 · T17 · D8`: dart 2 as `S17` leaves exactly `50` → **`Bull`**.
  - `130 = T20 · T18 · D8`: `S20` on dart 1 leaves `110` → **`T20 · Bull`**.
- **Bull is a preferred finish.** Because `Bull` sits ahead of secondary doubles, some clean-setup routes finish on Bull (`158 = T20 · T16 · Bull`, `155 = T20 · T15 · Bull`). Reorder `preferredDoubles` or add a custom route if you want a different house rule.

### Tweaking rules

```kotlin
val rules = CheckoutRules(
    // Put D18 at the front, or reorder/remove any preferred doubles.
    preferredDoubles = listOf(
        Dart.double(18), Dart.double(20), Dart.double(16), Dart.double(8), Dart.BULL,
    ),
    // Prefer different setup rings.
    preferredSetupDarts = listOf(Dart.treble(19), Dart.treble(18), Dart.treble(20)),
    // Explicit routes always win for that score; generated routes remain as alternatives.
    customRoutes = mapOf(
        121 to DartNotation.route("T20", "T15", "D8"),
        96 to DartNotation.route("T20", "D18"),
    ),
    alternativesPerTier = 6,
)

val engine = CheckoutEngine(rules)
val info = engine.lookup(121)
```

Invalid edits fail fast with `IllegalArgumentException`: wrong dart total, finishing on a non-double, too many darts, out-of-range/bogey scores, non-double preferred finishes, non-treble preferred setups, or invalid limits. See `core/src/test/kotlin/com/dartsoutsheet/core/CheckoutRulesTest.kt`.

## Build, test and emulator commands

Use JDK 17+ (JDK 21 is installed here) and an Android SDK with API 36 platform + build tools. The SDK at `/opt/homebrew/share/android-commandlinetools` already has the phone image; the Wear image is installed with the command below.

```bash
cd "/Volumes/HOME 1TB EXT/Documents/PunchPoint/darts-out-sheet"

export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

# 1. Unit tests: core checkout edge cases + mobile favorites codec + wear formatting
./gradlew :core:test :mobile:testDebugUnitTest :wear:testDebugUnitTest

# 2. Debug APKs
./gradlew :mobile:assembleDebug :wear:assembleDebug
#    mobile/build/outputs/apk/debug/mobile-debug.apk
#    wear/build/outputs/apk/debug/wear-debug.apk

# 3. Optional Android lint (currently reports no issues)
./gradlew :mobile:lintDebug :wear:lintDebug
```

### Phone emulator

```bash
# Create the AVD once (if avdmanager warns about a missing devices.xml, it still creates the AVD;
# confirm with: avdmanager list avd)
avdmanager create avd -n DartsOutSheet_Phone \
  -k "system-images;android-36;google_apis;arm64-v8a" -d pixel_7

emulator -avd DartsOutSheet_Phone -no-snapshot -no-boot-anim &
# Headless/CI variant used for the verification run:
# emulator -avd DartsOutSheet_Phone -no-window -no-snapshot -no-boot-anim \
#   -gpu swiftshader_indirect -no-audio -cores 4 -memory 4096 &

adb wait-for-device
# Wait until this prints 1:
adb shell getprop sys.boot_completed
adb install -r mobile/build/outputs/apk/debug/mobile-debug.apk
adb shell am start -n com.dartsoutsheet.mobile/.MainActivity
```

### Wear emulators (round and square)

```bash
sdkmanager "system-images;android-34;android-wear;arm64-v8a"

avdmanager create avd -n DartsOutSheet_Wear_Round \
  -k "system-images;android-34;android-wear;arm64-v8a" -d wearos_large_round
avdmanager create avd -n DartsOutSheet_Wear_Square \
  -k "system-images;android-34;android-wear;arm64-v8a" -d wearos_square

# Run one Wear AVD at a time on a single adb connection:
emulator -avd DartsOutSheet_Wear_Round -no-window -no-snapshot -no-boot-anim \
  -gpu swiftshader_indirect -no-audio -cores 2 -memory 2048 &
adb wait-for-device
# Wait until this prints 1:
adb shell getprop sys.boot_completed
# Wake the watch and leave the charging/idle overlay before launching:
adb shell input keyevent KEYCODE_WAKEUP
adb shell input keyevent KEYCODE_HOME
adb install -r wear/build/outputs/apk/debug/wear-debug.apk
adb shell am start -n com.dartsoutsheet.wear/.MainActivity
# When finished: adb emu kill, then start DartsOutSheet_Wear_Square the same way.
```

Useful verification commands:

```bash
adb shell input tap <x> <y>            # tap a button
adb shell input swipe 540 1900 540 500 # scroll
adb exec-out screencap -p > screen.png # screenshot
adb logcat -d -t 300 | grep -E 'FATAL EXCEPTION|AndroidRuntime'

# Wear rotary crown input (send AFTER the app is focused; steps 122 -> 121):
adb shell input rotaryencoder scroll --axis SCROLL,1
```

Verified screen sizes: Pixel 7 phone `1080×2400 @ 420 dpi`; Wear OS Large Round `454×454 @ 320 dpi` (227 dp, round); Wear OS Square `360×360 @ 320 dpi` (180 dp, square). Give the Wear emulator a few seconds after launch before injecting input; on the headless square emulator a cold start under load took several seconds and early injected input timed out before the window had focus. Once the window was focused, taps, keypad entry and rotary events all worked.

## How the apps use the engine

### Android

- **Out Sheet** — header, search field (score fragment or dart notation, e.g. `121`, `96`, `D16`, `T20 T19 Bull`), filter chips (`All`, `1 dart`, `2 darts`, `3 darts`, `Bogeys`), and 169 rows from 170 down to 2. Each row shows the score, tier badge, primary route chips, and a preview of the first miss fallback when one exists. Tapping a row opens the detail sheet; tapping the star pins it.
- **Quick Pad** — live keypad with a 3-digit buffer (`C` clears, `⌫` deletes), big route chips, inline miss lines, a star for pinning, and a link into the detail sheet. Wide/tablet layouts put the result and keypad side by side; narrow phones stack the fixed-height keypad under a scrollable result panel.
- **Pinned** — saved checkouts in the order pinned (SharedPreferences), with an empty state linking to the Out Sheet and Quick Pad.
- **Detail sheet** — recommended out, miss cards with fallback routes or an explicit "no finish from here" note, and other routes grouped by 1/2/3 darts. Bogey detail shows all seven bogeys and clickable nearby outs to leave instead; too-high/no-out states point to the nearest valid checkout.

### Wear OS

- **Glance screen** — large remaining score with 44–48 dp-equivalent hit areas for `−`/`+`, colour-coded status pill, high-contrast route chips (finishing double in lime), and a single footer pill for `MISS PLANS` or a `TAP SCORE TO TYPE` hint.
- **Input** — tap the score for the keypad, use `+`/`−` targets, or rotate the crown. The root is focusable and handles `onRotaryScrollEvent`; each detent steps the score by 1 (clamped 0–999).
- **Round + square** — `LocalConfiguration` screen-round detection and width/height breakpoints drive type sizes, paddings and hit targets. The keypad uses narrower outer rows than middle rows on round screens so keys stay inside the circular safe area without scrolling.
- **Miss plans** — full-screen overview with one compact card per treble setup dart; fallback darts appear as mini chips after `"101 left →"`, or a red `"46 left · no finish"` line when there is no finish. Hardware back returns to the glance screen.

## Verified locally

Run on this machine against the built debug APKs:

- **Tests:** `./gradlew :core:test :mobile:testDebugUnitTest :wear:testDebugUnitTest` — **37 core tests**, **4 mobile tests**, **4 Wear tests**, all passing.
- **Builds:** `./gradlew :mobile:assembleDebug :wear:assembleDebug` — both debug APKs built successfully (AGP 8.13.1 / Kotlin 2.2.21 / compileSdk 36).
- **Lint:** `./gradlew :mobile:lintDebug :wear:lintDebug` — `No issues found` for both apps.
- **Android emulator (Pixel 7, API 36):** cold-launched the app; verified the 170 → 2 out sheet with bogeys at the top, search for `121` returning the single 121 row with `If T20 → S20 · 101 left → T17 Bull`, opening the 121 detail sheet with miss cards and alternatives, pinning 121, using the Quick Pad keypad to look up scores (e.g. `95`, `189`, `169`), the "too high" and bogey states, bogey detail with nearby outs, and the Pinned tab after an app restart (SharedPreferences persistence).
- **Wear round emulator (Wear OS 5 / API 34, 227 dp):** verified the 121 glance screen, `MISS PLANS` screen (121 LEFT, fallback `101 left → T17 Bull`, `46 left · no finish`), score-tap keypad entry of `170` with `OK`, the 170 out `T20 T20 Bull`, and stepping down to the `169` bogey state with the `−` target. All content stays inside the circular bezel without scrolling.
- **Wear square emulator (Wear OS 5 / API 34, 180 dp):** verified the 121 glance screen, miss plans, keypad entry of `40` → `1-DART OUT / D20`, the `+` target (121 → 122), and injected rotary events (`input rotaryencoder scroll --axis SCROLL,1`, stepping 122 → 121, and `--axis SCROLL,-1` stepping back).

Architecture and engine internals are documented in [`docs/architecture.md`](docs/architecture.md).
