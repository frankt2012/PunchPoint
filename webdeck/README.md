# WebDeck

A lightweight, native **macOS multi-service desktop shell** — a small Ferdium
alternative built with **Tauri v2**, **Rust**, and Apple's **WKWebView**.

WebDeck keeps a compact native shell (sidebar + top bar) in one webview and
hosts each service in its own native WebKit view. Services get isolated cookie
stores and a per-service User-Agent, so WhatsApp Web and Google Messages behave
like they do in Safari/Chrome instead of being detected as an embedded browser.

> **Stage 2 of 3.** Stage 1 covered the shell, service CRUD, User-Agent
> overrides, native multi-webview switching, and keyboard shortcuts. Stage 2
> adds hibernation, per-service icons, mute controls, and unread badges.

---

## Requirements

| Tool | Version |
| --- | --- |
| macOS | 14 Sonoma or newer (per-service WebKit profiles use macOS 14 APIs) |
| Xcode Command Line Tools | `xcode-select --install` |
| Rust | stable (edition 2021; tested with 1.99) |
| Node.js | 20.19+ or 22.12+ (tested with 26) |
| Tauri CLI | 2.13 (`cargo install tauri-cli --version "^2" --locked`) |

WebKit ships with macOS; there is no Chromium or Electron runtime to download.

---

## Quick start

```bash
# From this folder
cd webdeck

npm install

# One-time: install the Tauri CLI if `cargo tauri` is unknown
cargo install tauri-cli --version "^2" --locked

# Run the app (Vite dev server + native window)
cargo tauri dev
```

`cargo tauri dev` runs `npm run dev` (Vite on port `1420`) and then builds and
launches the Rust app. The first build compiles the Tauri dependency tree and
can take a few minutes; later launches are incremental.

Alternative, if you prefer the npm CLI:

```bash
npm run tauri dev
```

Production bundle (not needed for Stage 2):

```bash
cargo tauri build
```

---

## What you can do

- Resize or collapse the left sidebar; the width and collapsed state persist.
- Drag anywhere on the top bar (including the WebDeck wordmark) to move the
  window. The first click on an inactive window is accepted, so controls
  respond immediately after switching apps.
- Back, Forward, Reload, Home, Copy URL, and Open in default browser from the
  compact top bar. Reload spins its icon while a page is loading.
- Add, edit, delete, and drag-reorder services. Everything is saved to a JSON
  config file.
- Pick a User-Agent preset per service: **Default WebKit**, **Safari macOS**,
  **Chrome macOS**, or a **custom** string.
- Switch services with **⌘1 … ⌘9** and reload with **⌘R** even while a service
  page has focus.
- Quick-add templates for WhatsApp Web, Google Messages, Telegram, Slack,
  Discord, and Gmail.
- Each visited service keeps its own WebKit profile, so logins survive restarts
  and two accounts on the same site do not collide.

Stage 2 additions:

- **Hibernate / wake** any service from its sidebar moon button or right-click
  menu. Hibernation destroys the native WebKit view; clicking the sleeping
  service (or **Wake service**) reloads it with the same profile.
- **Auto-hibernate** services that have been inactive for the configured idle
  timeout (presets from 10 seconds to 1 hour; default 30 minutes).
- **Suspend in the background** (optional): after 30 seconds without focus,
  every service view is unloaded. This covers minimized windows, app hiding,
  and display sleep, since all three resign the window's focus. The active
  service is reloaded when WebDeck returns.
- **Mute** a service from its context menu. Muted services are excluded from
  the aggregated Dock badge and are marked with a speaker-off icon.
- **Custom icons**: automatic favicons, a custom image URL, or a local
  PNG/SVG/ICNS file. Everything is cached in the app data folder.
- **Unread badges** parsed from each page's title (`(3) Gmail`, `[5] Slack`,
  `* Slack`, `• Discord`) shown on the sidebar icon and optionally aggregated
  onto the macOS Dock icon.
- **Settings** for auto-hibernation, idle timeout, background suspension, and
  Dock badge aggregation.

Stage 3.1 additions:

- **Live / Periodic / Manual** wake policy per service. Live keeps WebKit
  running while hidden; Periodic wakes one service at a time for a short
  badge/notification poll; Manual sleeps until opened (the default).
- **Last-URL restore**, so waking resumes the last page instead of the home URL
  when possible.
- **LRU cap** on hidden views, with pinned, media-playing, and Live services
  protected.
- **Media guard**: audio/video playback (calls, music, video) prevents
  hibernation.
- **macOS memory guard** at 12%, 7%, and 4% available memory, with a cooldown
  and a pause while asleep or locked.
- **Memory governor view** showing memory level, loaded/sleeping counts, LRU
  rank, policy, media state, and sleep reasons.
- **Hibernate on startup** and macOS sleep/lock/session-switch handling.

---

## Project layout

```
webdeck/
├── index.html                 # Shell chrome (sidebar, top bar, dialogs)
├── src/
│   ├── main.ts                # Shell behaviour + Tauri IPC
│   ├── styles.css             # Dark, compact UI (no UI framework)
│   └── types.ts
├── src-tauri/
│   ├── src/
│   │   ├── lib.rs             # Tauri builder, state, command registration
│   │   ├── config.rs          # JSON config, validation, UA presets
│   │   ├── webviews.rs        # WKWebView lifecycle, bounds, navigation
│   │   ├── commands.rs        # IPC commands + snapshots
│   │   ├── icons.rs           # favicon/custom icon download + cache
│   │   ├── unread.rs          # title polling + Dock badge aggregation
│   │   └── menu.rs            # Native macOS menu + accelerators
│   ├── capabilities/default.json
│   ├── tauri.conf.json
│   ├── Info.plist             # Camera/microphone usage strings
│   └── icons/
├── Cargo.toml                 # Rust workspace (member: src-tauri)
└── package.json               # Vite + TypeScript + Tauri CLI
```

The Rust crate lives in a small Cargo workspace at the project root so that
`cargo check`, `cargo clippy`, and `cargo fmt` work from `webdeck/` as well as
from `src-tauri/`.

---

## How the multi-webview shell works

Tauri v2's multi-webview support is behind the **`unstable`** Cargo feature
(already enabled in `src-tauri/Cargo.toml`):

```toml
tauri = { version = "2.13", features = ["unstable"] }
```

The window declared in `tauri.conf.json` contains the normal shell webview
(`main`). When a service is activated, Rust creates a second webview and parents
it to the same window:

```rust
let webview = window.add_child(
    WebviewBuilder::new(format!("svc-{}", service.id), WebviewUrl::External(url))
        .user_agent(ua)
        .profile_identifier(profile_uuid_bytes),
    LogicalPosition::new(bounds.x, bounds.y),
    LogicalSize::new(bounds.width, bounds.height),
)?;
```

A few consequences are worth knowing:

1. **The service view is a native sibling of the shell, not an iframe.** It is
   always drawn *above* the shell's HTML. That is why the shell sends its
   content rectangle to Rust (`set_bounds`) and Rust positions the native view
   there. The sidebar and top bar stay visible because the child view starts
   below/right of them.
2. **HTML dialogs cannot cover a native child view.** Opening Add/Edit, Remove,
   or an error dialog calls `set_overlay_hidden(true)`, which hides the active
   service webview until every dialog is closed. The page keeps its state.
3. **Child views do not resize themselves.** The shell watches its content
   rectangle with a `ResizeObserver` and calls `set_bounds`; Rust applies the
   new position and size. This also handles sidebar drags and collapses.
4. **Services can be unloaded on demand.** Switching normally calls `hide()` /
   `show()`, which preserves chat state and scroll position. Stage 2 adds
   explicit hibernation: destroying the child WKWebView releases its WebKit
   memory, and clicking the sleeping service recreates it and reloads the
   configured home URL. Cookies and profile data are kept.
5. **Shortcuts come from the native menu.** A `keydown` listener in the shell
   would not fire when a service webview has focus. `menu.rs` builds a real
   macOS menu with `Cmd+1…9`, `Cmd+R`, `Cmd+[`, `Cmd+]`, `Cmd+Shift+H`, and
   `Cmd+B` accelerators. The menu is rebuilt when services are added, renamed,
   reordered, or removed.
6. **Service webviews get no Tauri capability.** Capabilities target
   `windows: ["main"]` and `webviews: ["main"]` only. Pages loaded in `svc-*`
   webviews cannot invoke Tauri commands. Navigation is restricted to
   `http`, `https`, and `about`; `target="_blank"`/popup links are opened in the
   user's default browser.

### Why a WebviewWindow plus child views?

`tauri.conf.json` creates the window as a `WebviewWindow` (window + shell
webview). With the `unstable` feature, that window can still host additional
child webviews. This keeps the shell's IPC/capability setup conventional while
allowing per-service views.

---

## Hibernation and the memory governor (Stages 2–3.1)

### Service lifecycle

| State | Meaning |
| --- | --- |
| **Idle** | Never opened in this session. No child WKWebView exists. No service RAM. |
| **Awake** | A child WKWebView exists (visible if active, hidden otherwise). |
| **Sleeping** | The child WKWebView was deliberately destroyed. Cookies/profile stay on disk. Sleep reasons are shown in the Memory view. |

- **Manual hibernate/wake**: use the moon button on the sidebar row, or
  right-click → Hibernate/Wake. Clicking a sleeping service, or the
  **Wake service** button on the sleeping screen, reloads it.
- **Auto-hibernate**: inactive services are unloaded after the **idle
  timeout** (presets from 10 seconds to 1 hour; default 30 minutes). The active
  service is never idle-hibernated, and Live services are exempt. A maintenance
  thread checks every 10 seconds.
- **Last URL**: each service remembers the last `http(s)` page it finished
  loading (debounced). Waking resumes there when it still parses as a valid
  URL; otherwise it opens the configured home URL.
- **What wake reloads**: the last URL or configured URL. WebKit cookies, local
  storage, IndexedDB, and the profile are preserved, so logins and chat history
  remain. Scroll position, in-page form drafts, and unsaved composer text do
  not survive a reload. WebKit may share content processes between views, so
  the loaded-view count is the reliable memory metric, not the process count.
- **Background suspension** (optional, off by default): after 30 seconds
  without window focus, unload services. Pins and Live services are exempt
  unless memory is pressured. When WebDeck regains focus, the active service is
  reloaded; other services stay asleep until clicked. This covers minimized
  windows, app hiding, and display sleep.
- **Memory behavior**: a hibernated WKWebView is destroyed, so its WebKit
  content process can exit. Unread badges freeze at their last known value
  while a service sleeps.

### Wake and notification policies

| Policy | Hidden behavior | Memory | Badge freshness |
| --- | --- | --- | --- |
| **Manual** (default) | Stays asleep until you open it. | Lowest | Frozen while asleep. |
| **Periodic** | Wakes one service at a time for a short hidden poll window on a staggered interval. | Low | Up to one interval old. |
| **Live** | Keeps WebKit running while hidden (`background_throttling` disabled). | Highest | Continuous. |

- Periodic is opt-in per service. It uses the global interval (1–60 minutes,
  default 10) and window (10–120 seconds, default 45). A stable per-service
  jitter spreads checks; only one periodic poll runs at a time.
- Live is also opt-in. The active service behaves as Live while it is active.
  Live views are exempt from idle and LRU eviction; only the emergency memory
  guard can unload them.
- Periodic and Manual views use WebKit's `Suspend` background policy. Temporary
  periodic poll views use `Disabled` for their short window so the page can
  actually receive updates.
- Pinning a service (**Keep loaded**) prevents idle, LRU, periodic, and memory
  hibernation. Pins are a strong user override and are kept even at emergency
  pressure; media is likewise protected while it is playing.

### LRU and the memory guard

- **Maximum inactive views** caps loaded hidden views (0–8, default 2). Before a
  new view is created, the least-recently-used unprotected view is hibernated.
  Pinned, media-playing, and Live views are protected.
- **macOS memory guard** (on by default) reads available system memory every
  10 seconds:
  - **Warning** (< 12% available): unload one inactive LRU view.
  - **Critical** (< 7%): unload all inactive views except pins, media, and Live.
  - **Emergency** (< 4%): unload Live views and, if **Hibernate active under
    critical pressure** is enabled, the active view too. Pins and media stay.
- Actions have a 60-second cooldown, and periodic checks pause while memory is
  pressured or the Mac is asleep/locked.
- The **Memory** button at the bottom of the sidebar opens the governor view:
  available memory and guard level, loaded/sleeping counts, LRU rank, policy,
  media state, and the reason each service is sleeping. It refreshes every two
  seconds while open.

### Media and calls

An initialization script watches `<audio>` and `<video>` elements and sets
`window.__WEBDECK_MEDIA_PLAYING__`. Rust polls it alongside unread state. While
media is playing, idle and LRU hibernation skip the service so calls, music, and
video keep running. The Memory view shows **playing** for those services.


### Mute

Each service has a **muted** flag (right-click → Mute/Unmute notifications).
Muted services keep updating their sidebar badge, but are excluded from the
aggregated Dock count and show a small speaker-off icon. Native notification
delivery is a Stage 3 item; this flag is already the hook for it.

### Icons

- **Automatic** (default): WebDeck fetches the service origin's
  `/favicon.ico`, then `/apple-touch-icon.png`, `/favicon.png`, and
  `/favicon.svg`. ICO/ICNS files are converted to PNG with macOS `sips`.
- **Custom image URL**: downloaded and cached locally.
- **Local file**: choose a PNG, SVG, or ICNS file from the icon dialog. PNG/SVG
  are copied; ICNS is converted to PNG. The original file is not needed after
  caching.
- Icons are stored under
  `~/Library/Application Support/com.webdeck.app/icons/<service-id>.<ext>` and
  delivered to the shell as data URLs. No asset-protocol or CSP changes are
  required.
- If a site has no favicon at those paths, the sidebar falls back to its
  colored initial. Right-click → **Refresh favicon** retries. Discord, for
  example, does not expose `/favicon.svg`; use a custom icon if its automatic
  icon is unavailable.

### Unread badges and the Dock

Each service webview receives an initialization script that watches
`document.title` and keeps a normalized value in
`window.__WEBDECK_UNREAD__`. Rust polls that value every four seconds with
`eval_with_callback`; remote pages never receive Tauri IPC.

Recognized title shapes include:

| Title | Result |
| --- | --- |
| `(3) Gmail` | count 3 |
| `[5] Slack` | count 5 |
| `Inbox (12) - Gmail` | count 12 |
| `(99+) Gmail` | count 99 |
| `* Slack` / `• Discord` | dot badge |
| `WebDeck Probe` | no badge |

The badge is drawn on the service icon. Counts over 99 render as `99+`. Muted
services are excluded from the Dock total; if the total is zero but a
non-muted service has a dot, the Dock shows a bullet. Turn Dock aggregation off
in Settings.

Badges depend on the site putting unread state in the title. Sites that expose
unread only through their own UI (or a canvas) will not produce a badge.
Sleeping services keep their last badge until they are woken.

### Settings

Open **Settings** at the bottom of the sidebar:

- Auto-hibernate inactive services and the idle timeout preset.
- Hibernate on startup (non-active, non-Live services start asleep).
- Maximum inactive views (LRU cap, 0–8).
- macOS memory guard and whether the active service may be hibernated at
  emergency pressure.
- Suspend in the background (30-second grace).
- Periodic check interval and poll window.
- Show unread count on Dock.
- **Hibernate inactive services now** for an immediate memory check.

Per-service controls live in the service editor: **Hibernate automatically**,
**Keep loaded (pin)**, and **Wake / notification policy**.

Settings are persisted in `config.json` under `settings`.

### Testing in Activity Monitor

1. Add two services and open both once (so both are **awake**).
2. Switch to service B. Service A is now inactive.
3. Open Settings, set the idle timeout to **10 seconds**, save, and wait ~20
   seconds. Service A becomes sleeping; its WebKit content process should exit.
4. Or use **Hibernate inactive services now** for an immediate check.
5. Click the sleeping service to wake it; it reloads with the same profile and
   resumes its last URL when possible.
6. Restart WebDeck to test hibernate-on-startup: only the active service, Live
   services, and pinned services load at launch.

To test the LRU cap, set **Maximum inactive views** to 1, then switch through
three Manual services. The oldest hidden view should sleep before the next one
loads.

To test policies, set one service to **Live** and another to **Periodic**. The
Live service should stay loaded while hidden. The Periodic service should wake
briefly (it appears as **checking** in the Memory view), refresh its badge, and
hibernate again; only one periodic wake runs at a time.

To test the media guard, play audio or join a call in a service, switch away,
and wait past the idle timeout. The Memory view should show it **awake** with
**playing** in the media column while playback continues.

To test background suspension, enable it, switch to another app for 35
seconds, then return. The active service reloads on focus. Watch the WebKit
process count in Activity Monitor before and after.

---

## Configuration

The config file is created on first launch at:

```
~/Library/Application Support/com.webdeck.app/config.json
```

(The exact directory is Tauri's `app_config_dir()`; the bundle identifier is
`com.webdeck.app`.)

```json
{
  "version": 3,
  "services": [
    {
      "id": "1b0f0c3e-6d6a-4a8d-9b0a-2f2a3c4d5e6f",
      "name": "WhatsApp Web",
      "url": "https://web.whatsapp.com/",
      "uaPreset": "chrome",
      "customUserAgent": "",
      "profileId": "9a6c1d20-4b6e-4d9c-8a37-0f2f4f8b7c11",
      "muted": false,
      "iconMode": "auto",
      "iconValue": "",
      "hibernateEnabled": true,
      "keepLoaded": false,
      "lastUrl": "",
      "notificationPolicy": "manual"
    }
  ],
  "activeServiceId": "1b0f0c3e-6d6a-4a8d-9b0a-2f2a3c4d5e6f",
  "ui": {
    "sidebarWidth": 260,
    "sidebarCollapsed": false
  },
  "settings": {
    "autoHibernate": true,
    "idleSeconds": 1800,
    "hibernateOnStartup": true,
    "suspendInBackground": false,
    "showDockBadge": true,
    "maxLoadedInactive": 2,
    "memoryGuardEnabled": true,
    "hibernateActiveUnderPressure": false,
    "periodicIntervalSeconds": 600,
    "periodicWindowSeconds": 45,
    "periodicJitterSeconds": 120
  }
}
```

- `notificationPolicy` is `manual`, `periodic`, or `live`.
- `lastUrl` is updated from page-load events and persisted at most every few
  seconds by the governor.
- Existing version-1 and version-2 configs load with `muted: false`,
  `iconMode: "auto"`, `notificationPolicy: "manual"`, `hibernateEnabled: true`,
  `keepLoaded: false`, and default settings. Legacy `idleMinutes` migrates to
  `idleSeconds`.
- Values are clamped on load: idle 10–3600 s, cap 0–8, periodic interval
  60–3600 s, periodic window 10–120 s.
- Writes are atomic (`config.json.tmp` → rename).
- A malformed file is moved aside as `config.corrupt-<unix-seconds>.json` and a
  fresh config starts, instead of crashing.
- `id` and `profileId` are stable UUIDs. Do not copy `profileId` between
  services unless you intentionally want them to share cookies.
- Deleting a service removes it from this file, but its WebKit profile (cookies,
  local storage) is left on disk. Remove it manually from the app's WebKit data
  directory if you want a clean slate.

---

## User-Agent presets and caveats

Presets are resolved in Rust (`src-tauri/src/config.rs`) and passed to
`WebviewBuilder::user_agent`. On macOS wry applies it with
`WKWebView.setCustomUserAgent`, which replaces the value used by
`navigator.userAgent` and in HTTP request headers.

| Preset | Value |
| --- | --- |
| Default WebKit | No override. WKWebView's stock agent, which lacks the `Version/... Safari/...` tokens. |
| Safari macOS | `Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Safari/605.1.15` — required for Google account sign-in |
| Chrome macOS | `Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36` — best for WhatsApp, Telegram, Slack, Discord |
| Custom | Your string, with control characters stripped. Max 1024 characters. |

### Practical caveats

- **A User-Agent is not an engine.** WKWebView still reports WebKit-specific
  feature support and Apple's tracking-prevention behaviour. For Google
  account services, however, the UA *is* the deciding signal: use **Safari
  macOS**, not Chrome or Default.
- **WhatsApp Web**, **Telegram**, **Slack**, **Discord** and **Google
  Messages** generally work with the **Chrome macOS** preset. Google Messages
  uses QR pairing rather than a Google password login.
- **Google account services** (Gmail, Drive, Docs, Calendar) require the
  **Safari macOS** preset. Chrome/Default are rejected by Google as an
  embedded browser.
- **Changing a preset or custom string requires recreating the WKWebView.**
  `setCustomUserAgent` is set at construction time. WebDeck does this
  automatically when you save an edited service; cookies are kept because the
  profile ID is unchanged.
- **Clearing cookies for a service is not exposed in the UI yet.** Quit WebDeck
  and remove that service's profile directory under the app's WebKit data
  folder (or edit `profileId` in the config for a brand-new isolated store).
- **UA strings go stale.** If a site starts rejecting the Chrome preset, choose
  **Custom** and paste a current desktop Chrome string.

### Google account sign-in (Gmail, Drive, Calendar)

Google rejects **Chrome** and **Default WKWebView** User-Agents for account
sign-in with the “This browser or app may not be secure” page. In a native
WKWebView, those agents are internally inconsistent: the engine is WebKit, so a
Chrome UA looks like a disguised embedded browser. A **Safari macOS** UA is
consistent with WKWebView and passes Google's browser check.

WebDeck therefore:

- Uses the **Safari macOS** preset for the Gmail quick-add template, and
  automatically upgrades Default to Safari when a Google account URL is
  entered.
- Shows a Google-specific warning in Add/Edit for Gmail, Drive, Docs, Calendar,
  Photos, and Accounts URLs, with a **Use Safari macOS** shortcut.
- Detects navigation to `accounts.google.com` when the service still uses
  Chrome or Default and offers a one-click **Switch to Safari macOS**. That
  recreates the view with Safari and keeps the same cookie/profile store.
- Keeps **Open in browser** as a fallback, but it is no longer the primary
  recommendation.

I verified the Safari path through Google's email/identifier step with a
disposable, non-existent address: Google returned “Couldn't find this account”
rather than the embedded-browser security block. A full login cannot be tested
without real credentials, and Google can change its detection at any time. If
Safari is ever rejected, switch back to the browser fallback.

Why Ferdium works with a Chrome UA: Ferdium is Electron/Chromium, so a Chrome
UA is truthful there. WebDeck is WKWebView on purpose for RAM and native macOS
integration, so it needs the Safari agent instead. QR-paired services
(WhatsApp Web, Google Messages) are unaffected and work with Chrome.

---

## Keyboard shortcuts

Shortcuts are implemented as native menu accelerators, so they work no matter
which webview has focus.

| Shortcut | Action |
| --- | --- |
| `⌘1` … `⌘9` | Switch to service 1–9 |
| `⌘R` | Reload the active service |
| `⌘[` / `⌘]` | Back / Forward |
| `⌘⇧H` | Go to the service's configured home URL |
| `⌘B` | Collapse / expand the sidebar |
| `⌘N` | Add a service |
| `⌘W` | Close the window |

`⌘1…⌘9` always follows the current sidebar order, not the order in which
services were added — reordering rebuilds the menu.

---

## Development notes

```bash
# Type-check and bundle the shell
npm run build

# Rust checks
cargo check -p webdeck
cargo clippy -p webdeck --all-targets
cargo fmt --all
```

Useful places to change things:

- Shell visual design: `src/styles.css`
- Shell interactions: `src/main.ts`
- IPC surface: `src-tauri/src/commands.rs`
- WebView creation, UA, profile, popup handling: `src-tauri/src/webviews.rs`
- Menu labels/accelerators: `src-tauri/src/menu.rs`
- Window/titlebar/bundle settings: `src-tauri/tauri.conf.json`

During development, right-clicking a service page does not open devtools by
default. On macOS, enable **Safari → Develop → Allow JavaScript from Apple
Events** if needed, then inspect WebDeck's webviews from Safari's **Develop**
menu. Tauri also exposes `webview.open_devtools()` in debug builds if you want
to add a temporary shortcut.

### Security posture (Stage 2)

- The shell capability only applies to the `main` window/webview.
- Service views are restricted to `http(s)` and cannot call Tauri IPC.
- Unread detection is push-free: an injected script writes
  `window.__WEBDECK_UNREAD__`; Rust reads it with `eval_with_callback`. Service
  pages cannot invoke commands.
- Icon downloads use a Rust HTTP client and only target the service origin for
  automatic favicons, or an explicit URL chosen by the user.
- Popups open in the default browser.
- The shell's CSP is currently `null` (Vite dev convenience). Stage 3 should add
  a strict production CSP and a dev-specific exception.
- Camera/microphone requests from configured services are allowed; the matching
  `Info.plist` usage strings are included so macOS can prompt properly.
- Native notifications, unread badge *notifications*, tray integration, and
  auto-update are **not** part of Stage 2. The muted flag is ready for the
  notification layer.

---

## Troubleshooting

**`cargo tauri: no such command`**
Install the CLI: `cargo install tauri-cli --version "^2" --locked`. Make sure
`~/.cargo/bin` is on `PATH`.

**`cargo tauri dev` fails on port 1420**
Another Vite instance is running: `lsof -nP -iTCP:1420 -sTCP:LISTEN`. Kill it, or
stop the other `cargo tauri dev` session.

**The window opens but a service is blank**
Check the URL in Edit. Try the Chrome preset. Use Safari's Develop menu to
inspect the service webview. Some corporate networks block WebSocket-based chat
apps.

**A dialog is open and the service disappeared**
That is intentional: native child webviews always paint above HTML, so the
active view is hidden while a shell dialog is open. Closing all dialogs restores
it.

**The app remembers a broken window state**
Window geometry is not persisted in Stage 2; quit and relaunch. Service/UI
state lives in the JSON config above.

**The window won't move**
Drag the top bar itself — including the WebDeck wordmark. Buttons and the URL
field intentionally do not start a drag. The first click on an inactive window
is accepted (`acceptFirstMouse`), so you do not need to click twice.

**Back / Forward / Home seem to do nothing**
Back and Forward need page history; opening a service directly may leave none.
Home navigates to the service's configured URL, so it is a no-op if you are
already there. Reload spins its icon and shows the thin loading bar while the
page reloads.

**Hibernation doesn't happen automatically**
Auto-hibernation only applies to **inactive** services; the active service is
never auto-unloaded. Switch away from the service, set the idle timeout to
1 minute in Settings, and allow up to ~90 seconds (the maintenance loop checks
every 20 seconds). Use **Hibernate inactive services now** for an immediate
test.

**Background suspension doesn't trigger**
It is off by default and requires a full 30 seconds without window focus. Plain
app-switching counts as background, as do minimizing, hiding WebDeck, and
display sleep. Enable it in Settings and watch the WebKit content processes.

**An icon is missing or stale**
Automatic favicons only try `/favicon.ico`, `/apple-touch-icon.png`,
`/favicon.png`, and `/favicon.svg` on the service origin. Some sites (Discord,
for example) do not expose one there. Right-click → **Change icon…** to use a
custom image URL or local PNG/SVG/ICNS, or **Refresh favicon** to retry.

**Unread badges don't appear**
Badges depend on the site writing unread state into `document.title` (e.g.
`(3) Gmail`, `[5] Slack`, `* Slack`). Sites that only show unread state inside
their own UI cannot be detected without site-specific scripts. Sleeping
services keep their last badge but do not update until woken.

**The Dock badge is wrong or missing**
Check **Show unread count on Dock** in Settings. Muted services are excluded
from the Dock total; unmute them from the right-click menu. Dot-only activity
uses a bullet rather than a number.

**Where is my data?**
Config: `~/Library/Application Support/com.webdeck.app/config.json`.
Icons: `~/Library/Application Support/com.webdeck.app/icons/`.
WebKit profiles: under the app's WebKit data store (`~/Library/WebKit/` for
non-sandboxed builds; the exact folder varies by macOS version). Deleting it
signs you out of every service.

**First launch feels slow**
The first `cargo tauri dev` compiles the full Tauri/wry dependency graph. Later
launches are incremental. The shell bundle itself is tiny (`dist/` is ~9 KB
gzipped JS + ~5 KB gzipped CSS).

**Google says the browser is not secure**
This happens when a Google account service uses the Chrome or Default preset.
Open the service’s Edit dialog, choose **Safari macOS**, and save. If WebDeck
detected the block, the notice also offers a one-click switch. Use the browser
fallback only if Safari is also rejected. See the Google section above.

---

## Roadmap

- **Stage 2:** per-service hibernation and idle/background suspension, mute
  controls, automatic/custom icons, unread title detection, sidebar badges, Dock
  aggregation, and a settings UI.
- **Stage 3.1:** per-service Live/Periodic/Manual wake policies, last-URL
  restore, LRU cap, media guard, macOS memory-pressure guard, sleep/lock
  handling, and the Memory governor view.
- **Current build:** Stages 1, 2, and 3.1 are implemented. Native notifications,
  quick switch/workspaces, session clearing, window-state persistence, OAuth
  popups that share the service profile, strict CSP, auto-update,
  launch-at-login, export/import, and a signed/notarized `.dmg` remain.

---

## License

MIT.
