# WebDeck

A lightweight, native **macOS multi-service desktop shell** — a small Ferdium
alternative built with **Tauri v2**, **Rust**, and Apple's **WKWebView**.

WebDeck keeps a compact native shell (sidebar + top bar) in one webview and
hosts each service in its own native WebKit view. Services get isolated cookie
stores and a per-service User-Agent, so WhatsApp Web and Google Messages behave
like they do in Safari/Chrome instead of being detected as an embedded browser.

> **Stage 1 of 3.** This stage covers the shell, service CRUD, User-Agent
> overrides, native multi-webview switching, and keyboard shortcuts.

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

Production bundle (not needed for Stage 1):

```bash
cargo tauri build
```

---

## What you can do in Stage 1

- Resize or collapse the left sidebar; the width and collapsed state persist.
- Back, Forward, Reload, Home, Copy URL, and Open in default browser from the
  compact top bar.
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
4. **Visited services stay alive but hidden.** Switching calls `hide()` /
   `show()`, which preserves chat state and scroll position. Memory therefore
   grows with the number of services you have opened. Stage 2 can add an idle
   hibernation policy.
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

## Configuration

The config file is created on first launch at:

```
~/Library/Application Support/com.webdeck.app/config.json
```

(The exact directory is Tauri's `app_config_dir()`; the bundle identifier is
`com.webdeck.app`.)

```json
{
  "version": 1,
  "services": [
    {
      "id": "1b0f0c3e-6d6a-4a8d-9b0a-2f2a3c4d5e6f",
      "name": "WhatsApp Web",
      "url": "https://web.whatsapp.com/",
      "uaPreset": "chrome",
      "customUserAgent": "",
      "profileId": "9a6c1d20-4b6e-4d9c-8a37-0f2f4f8b7c11"
    }
  ],
  "activeServiceId": "1b0f0c3e-6d6a-4a8d-9b0a-2f2a3c4d5e6f",
  "ui": {
    "sidebarWidth": 260,
    "sidebarCollapsed": false
  }
}
```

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
| Safari macOS | `Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Safari/605.1.15` |
| Chrome macOS | `Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36` |
| Custom | Your string, with control characters stripped. Max 1024 characters. |

### Practical caveats

- **A User-Agent is not an engine.** WKWebView still reports WebKit-specific
  feature support and Apple's tracking-prevention behaviour. Some Google
  properties detect embedded webviews beyond the UA string; Google account
  sign-in may still show “This browser or app may not be secure.”
- **WhatsApp Web** and **Google Messages** pair with a QR code rather than a
  Google password login, so they generally work with the **Chrome macOS**
  preset. Use Chrome for both.
- **Google account OAuth** (Gmail, Google Drive, “Sign in with Google” flows)
  can refuse embedded browsers regardless of UA. Use *Open in default browser*
  for those flows. Supporting OAuth properly needs a popup window sharing the
  service's profile and is planned for a later stage.
- Changing a preset or custom string requires **recreating** the WKWebView:
  `setCustomUserAgent` is set at construction time. WebDeck does this
  automatically when you save an edited service; cookies are kept because the
  profile ID is unchanged.
- Clearing cookies for a service is not exposed in the UI yet. Quit WebDeck and
  remove that service's profile directory under the app's WebKit data folder
  (or edit `profileId` in the config for a brand-new isolated store).
- UA strings go stale. If a site starts rejecting the Chrome preset, choose
  **Custom** and paste a current desktop Chrome string.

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
| `⌘,` | (Reserved for Stage 2 settings) |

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

### Security posture (Stage 1)

- The shell capability only applies to the `main` window/webview.
- Service views are restricted to `http(s)` and cannot call Tauri IPC.
- Popups open in the default browser.
- The shell's CSP is currently `null` (Vite dev convenience). Stage 3 should add
  a strict production CSP and a dev-specific exception.
- Camera/microphone requests from configured services are allowed; the matching
  `Info.plist` usage strings are included so macOS can prompt properly.
- Notifications, unread badges, tray integration, global shortcuts, and
  auto-update are **not** part of Stage 1.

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
Window geometry is not persisted in Stage 1; quit and relaunch. Service/UI
state lives in the JSON config above.

**Google says the browser is not secure**
Use *Open in default browser* for Google sign-in. QR-paired services (WhatsApp,
Google Messages) do not need this.

**Where is my data?**
Config: `~/Library/Application Support/com.webdeck.app/config.json`.
WebKit profiles: under the app's WebKit data store (`~/Library/WebKit/` for
non-sandboxed builds; the exact folder varies by macOS version). Deleting it
signs you out of every service.

**First launch feels slow**
The first `cargo tauri dev` compiles the full Tauri/wry dependency graph. Later
launches are incremental. The shell bundle itself is tiny (`dist/` is ~9 KB
gzipped JS + ~4 KB gzipped CSS).

---

## Roadmap

- **Stage 2:** unread badges and native notifications, service icons/favicons,
  per-service hibernation, session clearing, window-state persistence, OAuth
  popups that share the service profile.
- **Stage 3:** strict CSP, auto-update, launch-at-login, global quick-switch,
  settings UI, export/import, and a signed/notarized `.dmg`.

---

## License

MIT.
