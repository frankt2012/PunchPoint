# Architecture — Darts Out Sheet

## 1. Module boundaries

```text
                 ┌──────────────────────────────┐
                 │            :core             │
                 │  pure Kotlin/JVM, no Android │
                 │  Dart · CheckoutRules        │
                 │  CheckoutEngine · Search     │
                 │  ScoreInput                  │
                 └──────────────┬───────────────┘
                                │
              ┌─────────────────┴──────────────────┐
              ▼                                    ▼
   ┌──────────────────────┐              ┌──────────────────────┐
   │        :mobile       │              │        :wear         │
   │ Android app (phone/  │              │ Wear OS app          │
   │ tablet), Compose M3  │              │ Compose, standalone  │
   └──────────────────────┘              └──────────────────────┘
```

- **`:core`** has no Android imports and is tested on the JVM. It owns every rule that decides what a checkout is and which route to recommend. Both apps can be rebuilt against a tweaked core without UI changes.
- **`:mobile`** owns Android-only concerns: Compose UI, `SharedPreferences` favorites, adaptive phone/tablet layout, and bottom-sheet navigation.
- **`:wear`** owns Wear-only concerns: glance layout, rotary input, round/square sizing, keypad and miss-plan screens. It is a standalone app (no phone pairing required) and embeds the same engine.

## 2. Core engine

### 2.1 Model

- `Dart(segment, multiplier)` validates legal board positions (`1..20`, 25 single = outer bull, 25 double = `Bull`, no triple bull).
- `CheckoutRoute` is an ordered list of darts; `label` renders `T20 T19 D20` / `Bull`.
- `CheckoutInfo` is the answer for a score: `status`, `primary`, routes grouped by dart count, and miss routes.
- `CheckoutStatus`: `FINISHED`, `CHECKOUT`, `BOGEY`, `NO_CHECKOUT`, `TOO_HIGH`, `INVALID`.
- `MissRoute` records the intended treble, the single actually hit, the remaining score, darts left in the visit, and the best fallback route (or `null`).

### 2.2 Rules and ranking

`CheckoutRules` is an immutable, validated configuration object:

| Setting | Default |
| --- | --- |
| `preferredDoubles` | `D20, D16, D8, Bull` |
| `preferredSetupDarts` | `T20, T19, T18` |
| `customRoutes` | empty |
| `alternativesPerTier` | 6 |
| `maxDarts` | 3 |
| `maxScore` | 170 |

The engine generates routes rather than storing a hard-coded table:

1. **1 dart:** the score itself is a double.
2. **2 darts:** any first dart plus a finishing double.
3. **3 darts:** any two setup darts plus a finishing double.

Only routes with total = score are generated, so proper prefixes automatically leave at least 2 (never busting to 1 or below before the last dart). A `ConcurrentHashMap<Integer, ...>` caches generated tiers per score; building the full 169-score chart is lazy and done once per engine/app process.

Each route gets a deterministic cost:

- **Finishing double cost:** index in `preferredDoubles` (0..n−1). Other doubles use `n + 10 + secondaryIndex`, where `secondaryIndex` follows `D18, D12, D10, D14, D19, D17, D15, D2, D5, D6, D4, D3, D7, D9, D11, D13` (then anything not listed).
- **Setup dart cost:**
  - preferred setup dart: its index (T20=0, T19=1, T18=2),
  - other trebles: `(preferredSetupCount − 3).coerceAtLeast(0) + (20 − segment)` (so T17=3 … T1=19 with defaults),
  - singles: `9 + (20 − segment)` (S20=9 … S1=28),
  - outer bull: 25,
  - doubles as setup: `60 + doubleCost`.
- **Route ordering:** total cost → per-dart cost sequence (left to right) → dart order. Total cost makes preferred finishes and clean setups compete sensibly; the sequence tie-break prefers the cleaner early setup (for example `T20 T17 Bull` over `T19 T18 Bull` when both cost 6).

The primary route is the first route of the lowest available tier, unless a custom route for the score applies. Custom routes are placed first in their tier and remain the primary even if a generated route uses fewer darts; every custom route is validated at construction (range, non-empty, ≤ `maxDarts`, double finish, exact total, no bogey).

Because Bull is a preferred double, clean setups into Bull can win over routes ending in secondary doubles (e.g. `158 = T20 T16 Bull`, `155 = T20 T15 Bull`). This is intentional under the stated preference order and is documented so it can be changed with `preferredDoubles` or `customRoutes`.

### 2.3 Miss fallbacks

For the primary route, every non-final dart with multiplier `TREBLE` produces a `MissRoute`:

1. Replace the treble with the single of the same segment.
2. Subtract darts already thrown (as intended) and the single from the starting score.
3. `dartsLeft = route.dartCount − 1 − dartIndex`.
4. Ask `primaryFor(remaining, dartsLeft)` for the best route using at most `dartsLeft` darts (still respecting `customRoutes` and `maxDarts`).

Consequences that the tests pin down:

- `121 = T20 T15 D8` → dart 1 `S20` leaves `101`, 2 darts → `T17 Bull`; dart 2 `S15` leaves `46`, 1 dart → no finish.
- `170 = T20 T20 Bull` → dart 1 `S20` leaves `150`, 2 darts → no finish (two-dart maximum is 110); dart 2 leaves `90`, 1 dart → no finish.
- `130 = T20 T18 D8` → `S20` leaves `110` → `T20 Bull`.
- `127 = T20 T17 D8` → dart 2 `S17` leaves `50` → `Bull`.
- One-dart finishes and finishes without treble setups produce no miss rows.

The Android detail sheet shows every miss row, including explicit no-finish rows. The Quick Pad and row summaries surface the first fallback when one exists.

### 2.4 Other core helpers

- `CheckoutSearch.filter(entries, query)` matches score substrings or dart notation **within one route** (so `T20 T19 Bull` matches 167, not unrelated routes that happen to use the tokens separately). Exact score matches sort first, then prefix matches, then the rest by descending score.
- `ScoreInput` is a pure three-digit buffer (`append`, `backspace`, `clear`, `toScore`) plus `step(score, delta, min, max)` shared by the Quick Pad and Wear stepper/rotary.

## 3. Android app

- **State:** `DartsApp` holds selected tab index, pinned scores list, and the optional detail-sheet score with `rememberSaveable`. No ViewModel is needed for this first slice; all derived checkout state comes from `CheckoutEngine` and the pinned list.
- **Screens:**
  - `OutSheetScreen` — OutlinedTextField search, filter chips, summary line, `LazyColumn` of 169 `OutSheetRow`s. Rows use the shared `DartChip`/`StatusPill`/`missLine` helpers.
  - `QuickPadScreen` — `BoxWithConstraints` switches between a stacked layout (result panel above a fixed-height keypad, result scrollable if needed) and a side-by-side layout at ≥ 700 dp. Starts at `121` so the first result is immediately useful; `C` and backspace edit the buffer.
  - `PinnedScreen` — empty state with calls to action, otherwise saved checkouts in insertion order using the same row component.
  - `CheckoutDetailSheet` — `ModalBottomSheet` with recommended out, miss cards, other routes grouped by dart tier, and special bogey/too-high/no-out bodies. Nearest-outs cards are clickable and swap the sheet to that score.
- **Favorites:** `FavoritesStore` uses `SharedPreferences` (`darts_out_sheet` / `pinned_scores`) and a pure `FavoritesCodec` for encoding, decoding, validation and toggle. Only 2..170 are accepted; order is insertion order; bogeys can also be pinned as reminders.
- **Theme:** dark-only scoreboard palette (`Ink`, `Panel`, `Lime`, `Cyan`, `Amber`, `Red`), monospace score/dart labels, Material 3 dark color scheme, edge-to-edge with dark system bars.

## 4. Wear OS app

- **State machine:** `WearApp` has three `rememberSaveable` screens — `MAIN`, `KEYPAD`, `MISSES` — plus the score and keypad buffer. `BackHandler` returns to `MAIN`; the keypad cancels/confirms back to `MAIN`.
- **Glance screen (`WearMainScreen`):**
  - Root is focusable and handles `onRotaryScrollEvent`: one event steps the score by ±1 via `ScoreInput.step` (0..999 clamp).
  - Responsive buckets from `maxWidth`/`maxHeight` and `LocalConfiguration` screen-round flag scale score type, step hit targets, chip heights, padding and footer.
  - Header badge, score row (`−` score `+`), route chips or warning text, and a single footer pill (`MISS PLANS ›` when miss routes exist, otherwise `TAP SCORE TO TYPE`).
  - Custom controls use `Modifier.clickable` + semantics instead of Material's minimum-interactive-size wrapper, so visual sizes stay inside the round safe area while hit boxes remain as large as possible.
- **Keypad (`WearKeypadScreen`):**
  - Rows are `1 2 3 / 4 5 6 / 7 8 9 / X 0 OK`; a preview row carries `C`, typed digits and `⌫`.
  - On round screens, row widths vary (outer rows narrower than middle rows) and vertical padding is computed from `maxHeight` so all keys stay within the circular mask at 454×454 px / 320 dpi (227 dp) with no scrolling. The square AVD is 360×360 px / 320 dpi (180 dp), where the compact row bucket keeps the same four rows + preview fitting without clipping.
  - Empty buffer cannot confirm; 3 digits maximum via `ScoreInput`; `X` cancels without changing the score.
- **Miss plans (`WearMissPlansScreen`):**
  - Back button and `"<score> remaining"` header, followed by compact cards. Each card shows `DART n`, `T20 → S20`, then either `101 left → [T17][Bull]` or a red `"46 left · no finish"` line.
  - Vertical scroll is available for large font scaling, but two cards fit on the compact round screen without scrolling.
- **Statuses:** `WearFormatting.kt` maps core info to header/warning copy (`NO 3-DART OUT`, `ABOVE 170`, `GAME SHOT`, etc.) and is unit-tested.

## 5. Testing and tooling

- **Core (`:core:test`)** — 37 tests across `DartTest`, `CheckoutEngineTest`, `CheckoutRulesTest`, `SearchAndInputTest`:
  - 170 = `T20 T20 Bull`, 3-dart-only tier;
  - all seven bogeys, exact bogey set, 162 checkouts / 169 chart entries;
  - boundaries 0, 1, negative, 171, 999;
  - every double as a 1-dart finish and no 1-dart route for non-doubles;
  - 2-dart finishes including 110, 100, 98, 96, 64, 61, 60, 58, 66, 70, 44; 99 has no 2-dart route; 40/50 keep longer alternatives;
  - conventional top-of-chart 3-dart routes;
  - legality, ranking/cap invariants across every generated chart route;
  - miss fallbacks for 121, 130, 120, 127, 170, 160, 167, 96, 1-dart outs and custom routes;
  - maxDarts-constrained lookups, custom route override precedence (including a longer custom primary staying first in `allRoutes`), invalid rule/custom-route rejection, preferred double/setup tweaks;
  - search ordering/phrase matching and score-input edges.
- **Mobile (`:mobile:testDebugUnitTest`)** — `FavoritesCodecTest` covers encode/decode/toggle/round-trip.
- **Wear (`:wear:testDebugUnitTest`)** — `WearFormattingTest` covers badge/warning/miss-summary copy and stepping using the real shared engine.

Toolchain: Gradle 8.13 wrapper, AGP 8.13.1, Kotlin 2.2.21, Compose BOM 2025.06.01 (UI 1.8.3, Material3 1.3.2), Wear Compose 1.5.6, compile/target SDK 36, min SDK 26, JVM target 17.

## 6. Deliberate limits of this first vertical slice

- Favorites are local to the Android device; there is no phone ↔ watch Data Layer sync yet.
- No multi-visit scoring session/leg tracker: the app is a checkout sheet and lookup tool, not a full scorer.
- No custom-route editor UI yet; customisation is through `CheckoutRules` in code. The core is ready for a future settings/editor screen.
- Wear standalone app only; no companion phone app requirement.
