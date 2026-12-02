use crate::config::Service;
use crate::{AppState, MAIN_WEBVIEW, MAIN_WINDOW};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tauri::utils::config::BackgroundThrottlingPolicy;
use tauri::webview::{
    NewWindowResponse, PageLoadEvent, PermissionKind, PermissionResponse, WebviewBuilder,
};
use tauri::{AppHandle, Emitter, LogicalPosition, LogicalSize, Manager, Webview, WebviewUrl};
use url::Url;

/// Injected into every service page. It keeps a small, normalized unread
/// snapshot in `window.__WEBDECK_UNREAD__`; Rust polls that property instead of
/// exposing Tauri IPC to remote content. Titles like `(3) Gmail`, `[5] Slack`,
/// `(99+) Inbox`, `* Slack`, or `• Discord` are recognized.
pub const UNREAD_OBSERVER_SCRIPT: &str = r##"
(function () {
  if (window.__WEBDECK_UNREAD_INSTALLED__) return;
  window.__WEBDECK_UNREAD_INSTALLED__ = true;

  var parse = function (title) {
    var text = String(title || '');
    var count = 0;
    var dot = false;
    var m = text.match(/[\(\[]\s*(\d{1,4})\s*\+?\s*[\)\]]/);
    if (m) count = Math.min(9999, parseInt(m[1], 10));
    if (!count) {
      var lead = text.match(/^\s*(\d{1,4})\s*[•·*\-–—]/);
      if (lead) count = Math.min(9999, parseInt(lead[1], 10));
    }
    if (!count) {
      if (/^\s*[!*•●·]\s*/.test(text)) dot = true;
      else if (/^\s*[\(\[]\s*[•●·*]\s*[\)\]]\s*/.test(text)) dot = true;
    }
    return { count: count, dot: dot, title: text.slice(0, 200) };
  };

  var update = function () {
    var next = parse(document.title);
    var prev = window.__WEBDECK_UNREAD__;
    if (!prev || prev.count !== next.count || prev.dot !== next.dot || prev.title !== next.title) {
      window.__WEBDECK_UNREAD__ = next;
    }
  };

  update();

  var attach = function () {
    var title = document.querySelector('title');
    if (!title) return false;
    new MutationObserver(update).observe(title, {
      childList: true,
      characterData: true,
      subtree: true
    });
    return true;
  };

  if (!attach()) {
    var headObserver = new MutationObserver(function () {
      if (attach()) headObserver.disconnect();
      update();
    });
    headObserver.observe(document.documentElement, { childList: true, subtree: true });
  }

  setInterval(update, 2000);
})();
"##;

/// Tracks audio/video playback so the governor never hibernates a page that
/// is actively playing media or in a call.
pub const MEDIA_OBSERVER_SCRIPT: &str = r##"
(function () {
  if (window.__WEBDECK_MEDIA_INSTALLED__) return;
  window.__WEBDECK_MEDIA_INSTALLED__ = true;

  var update = function () {
    var playing = false;
    var media = document.querySelectorAll('audio,video');
    for (var i = 0; i < media.length; i++) {
      var el = media[i];
      if (!el.paused && !el.ended && el.readyState > 2) {
        playing = true;
        break;
      }
    }
    window.__WEBDECK_MEDIA_PLAYING__ = playing;
  };

  ['play', 'playing', 'pause', 'ended', 'emptied', 'volumechange'].forEach(function (event) {
    document.addEventListener(event, update, true);
  });
  document.addEventListener('visibilitychange', update);
  setInterval(update, 3000);
  update();
})();
"##;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum HibernateReason {
    Manual,
    Idle,
    Background,
    Lru,
    Pressure,
    Sleep,
    Lock,
    Periodic,
    Startup,
}

impl HibernateReason {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Manual => "manual",
            Self::Idle => "idle",
            Self::Background => "background",
            Self::Lru => "lru",
            Self::Pressure => "pressure",
            Self::Sleep => "sleep",
            Self::Lock => "lock",
            Self::Periodic => "periodic",
            Self::Startup => "startup",
        }
    }
}

struct PeriodicCheck {
    service_id: String,
    until: Instant,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Unread {
    pub count: u32,
    pub dot: bool,
}

/// Position and size of the service view, in logical pixels relative to the
/// window's client area. Driven by the shell's content rectangle.
#[derive(Serialize, Deserialize, Clone, Copy, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Bounds {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
}

impl Default for Bounds {
    fn default() -> Self {
        Self {
            x: 0.0,
            y: 46.0,
            width: 1200.0,
            height: 700.0,
        }
    }
}

impl Bounds {
    fn sanitized(self) -> Self {
        Self {
            x: if self.x.is_finite() {
                self.x.max(0.0)
            } else {
                0.0
            },
            y: if self.y.is_finite() {
                self.y.max(0.0)
            } else {
                46.0
            },
            width: if self.width.is_finite() {
                self.width.max(1.0)
            } else {
                800.0
            },
            height: if self.height.is_finite() {
                self.height.max(1.0)
            } else {
                600.0
            },
        }
    }
}

/// Owns one WKWebView per service, created lazily on first activation and
/// kept alive (hidden) afterwards so chats keep their state.
#[derive(Default)]
pub struct WebviewManager {
    webviews: Mutex<HashMap<String, Webview>>,
    bounds: Mutex<Bounds>,
    overlay_hidden: AtomicBool,
    hibernated: Mutex<HashMap<String, HibernateReason>>,
    inactive_since: Mutex<HashMap<String, Instant>>,
    last_used: Mutex<HashMap<String, Instant>>,
    unread: Mutex<HashMap<String, Unread>>,
    media: Mutex<HashMap<String, bool>>,
    last_urls: Mutex<HashMap<String, String>>,
    periodic: Mutex<Option<PeriodicCheck>>,
    last_periodic: Mutex<HashMap<String, Instant>>,
}

impl WebviewManager {
    pub fn overlay_hidden(&self) -> bool {
        self.overlay_hidden.load(Ordering::SeqCst)
    }

    pub fn set_bounds(&self, bounds: Bounds) {
        *self.bounds.lock().unwrap() = bounds.sanitized();
    }

    /// Updates the stored bounds and applies them to every live view. The
    /// shell calls this whenever its content rectangle changes.
    pub fn update_bounds(&self, bounds: Bounds) {
        let bounds = bounds.sanitized();
        *self.bounds.lock().unwrap() = bounds;

        if self.overlay_hidden() {
            return;
        }

        let webviews = self.webviews.lock().unwrap();
        for webview in webviews.values() {
            let _ = webview.set_position(LogicalPosition::new(bounds.x, bounds.y));
            let _ = webview.set_size(LogicalSize::new(bounds.width, bounds.height));
        }
    }

    /// Creates the service view if needed, then shows it and hides the
    /// previously active one.
    pub fn activate(
        &self,
        app: &AppHandle,
        service: &Service,
        previous: Option<&str>,
        hidden: bool,
    ) -> Result<(), String> {
        self.cancel_periodic_for(&service.id);

        let throttling = if service.notification_policy.is_live() {
            BackgroundThrottlingPolicy::Disabled
        } else {
            BackgroundThrottlingPolicy::Suspend
        };
        let webview = self.ensure(app, service, throttling)?;

        // Any activation (click, menu, wake command) wakes a sleeping service.
        self.hibernated.lock().unwrap().remove(&service.id);
        self.inactive_since.lock().unwrap().remove(&service.id);
        self.last_used
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());

        if let Some(previous) = previous {
            if previous != service.id {
                if let Some(old) = self.get(previous) {
                    let _ = old.hide();
                }
                self.inactive_since
                    .lock()
                    .unwrap()
                    .insert(previous.to_string(), Instant::now());
            }
        }

        self.apply_bounds(&webview);

        if hidden {
            let _ = webview.hide();
        } else {
            webview
                .show()
                .map_err(|error| format!("Could not show the service view: {error}"))?;
            let _ = webview.set_focus();
        }

        Ok(())
    }

    /// Creates a hidden view for a Live service (or an explicitly kept view)
    /// without making it active. Used at startup and when a service is edited
    /// into Live mode.
    pub fn preload(&self, app: &AppHandle, service: &Service) -> Result<(), String> {
        let throttling = if service.notification_policy.is_live() {
            BackgroundThrottlingPolicy::Disabled
        } else {
            BackgroundThrottlingPolicy::Suspend
        };
        let webview = self.ensure(app, service, throttling)?;
        self.hibernated.lock().unwrap().remove(&service.id);
        self.inactive_since
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());
        self.last_used
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());
        self.apply_bounds(&webview);
        let _ = webview.hide();
        Ok(())
    }

    pub fn loaded_ids(&self) -> Vec<String> {
        self.webviews.lock().unwrap().keys().cloned().collect()
    }

    pub fn sleeping_ids(&self) -> Vec<String> {
        self.hibernated.lock().unwrap().keys().cloned().collect()
    }

    pub fn is_sleeping(&self, id: &str) -> bool {
        self.hibernated.lock().unwrap().contains_key(id)
    }

    pub fn loaded_views(&self) -> Vec<(String, Webview)> {
        self.webviews
            .lock()
            .unwrap()
            .iter()
            .map(|(id, webview)| (id.clone(), webview.clone()))
            .collect()
    }

    pub fn sleeping_reasons(&self) -> HashMap<String, String> {
        self.hibernated
            .lock()
            .unwrap()
            .iter()
            .map(|(id, reason)| (id.clone(), reason.as_str().to_string()))
            .collect()
    }

    pub fn sleeping_reason(&self, id: &str) -> Option<HibernateReason> {
        self.hibernated.lock().unwrap().get(id).copied()
    }

    /// Marks a service as sleeping without requiring a live webview. Used for
    /// "hibernate on startup" so non-active services appear and behave asleep.
    pub fn mark_sleeping(&self, id: &str, reason: HibernateReason) {
        if !self.webviews.lock().unwrap().contains_key(id) {
            self.hibernated
                .lock()
                .unwrap()
                .insert(id.to_string(), reason);
        }
    }

    pub fn wake_if_reason(&self, id: &str, reasons: &[HibernateReason]) -> bool {
        let mut sleeping = self.hibernated.lock().unwrap();
        if sleeping
            .get(id)
            .map(|reason| reasons.contains(reason))
            .unwrap_or(false)
        {
            sleeping.remove(id);
            true
        } else {
            false
        }
    }

    pub fn media_map(&self) -> HashMap<String, bool> {
        self.media.lock().unwrap().clone()
    }

    pub fn is_media_playing(&self, id: &str) -> bool {
        self.media.lock().unwrap().get(id).copied().unwrap_or(false)
    }

    /// Returns true when the media state changed.
    pub fn set_media_playing(&self, id: &str, playing: bool) -> bool {
        let mut media = self.media.lock().unwrap();
        if media.get(id).copied() == Some(playing) {
            return false;
        }
        media.insert(id.to_string(), playing);
        true
    }

    pub fn last_used_at(&self, id: &str) -> Option<Instant> {
        self.last_used.lock().unwrap().get(id).copied()
    }

    /// Loaded views ordered oldest-to-newest. This is the LRU eviction order.
    pub fn lru_order(&self) -> Vec<String> {
        let mut loaded: Vec<(String, Instant)> = {
            let webviews = self.webviews.lock().unwrap();
            let last_used = self.last_used.lock().unwrap();
            webviews
                .keys()
                .map(|id| {
                    (
                        id.clone(),
                        last_used.get(id).copied().unwrap_or_else(Instant::now),
                    )
                })
                .collect()
        };
        loaded.sort_by_key(|(_, used)| *used);
        loaded.into_iter().map(|(id, _)| id).collect()
    }

    pub fn set_last_url(&self, id: &str, url: &str) {
        if let Ok(parsed) = Url::parse(url) {
            if matches!(parsed.scheme(), "http" | "https")
                && parsed.host_str().map(str::is_empty) == Some(false)
            {
                self.last_urls
                    .lock()
                    .unwrap()
                    .insert(id.to_string(), url.to_string());
            }
        }
    }

    pub fn take_last_urls(&self) -> Vec<(String, String)> {
        self.last_urls.lock().unwrap().drain().collect()
    }

    pub fn periodic_active(&self) -> Option<String> {
        self.periodic
            .lock()
            .unwrap()
            .as_ref()
            .map(|check| check.service_id.clone())
    }

    pub fn last_periodic_at(&self, id: &str) -> Option<Instant> {
        self.last_periodic.lock().unwrap().get(id).copied()
    }

    pub fn start_periodic(
        &self,
        app: &AppHandle,
        service: &Service,
        window: Duration,
    ) -> Result<bool, String> {
        if self.periodic.lock().unwrap().is_some() {
            return Ok(false);
        }

        if self.webviews.lock().unwrap().contains_key(&service.id) {
            self.close(&service.id);
        }

        let webview = self.ensure(app, service, BackgroundThrottlingPolicy::Disabled)?;
        self.hibernated.lock().unwrap().remove(&service.id);
        self.inactive_since
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());
        self.last_periodic
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());
        self.last_used
            .lock()
            .unwrap()
            .insert(service.id.clone(), Instant::now());
        let _ = webview.hide();

        // Claim the slot last, after every operation that may need to take
        // the periodic lock (close/hibernate) has finished.
        let mut slot = self.periodic.lock().unwrap();
        if slot.is_some() {
            drop(slot);
            self.hibernate(&service.id, HibernateReason::Periodic);
            return Ok(false);
        }
        *slot = Some(PeriodicCheck {
            service_id: service.id.clone(),
            until: Instant::now() + window,
        });
        Ok(true)
    }

    pub fn cancel_periodic_for(&self, id: &str) {
        let mut slot = self.periodic.lock().unwrap();
        if slot
            .as_ref()
            .map(|check| check.service_id == id)
            .unwrap_or(false)
        {
            *slot = None;
        }
    }

    /// Ends the periodic poll if its window has elapsed. If the user activated
    /// the service in the meantime, keep it loaded and just clear the timer.
    pub fn finish_periodic_if_due(&self, active: Option<&str>) -> Option<String> {
        let id = {
            let mut slot = self.periodic.lock().unwrap();
            let due = slot
                .as_ref()
                .map(|check| Instant::now() >= check.until)
                .unwrap_or(false);
            if !due {
                return None;
            }
            slot.take().map(|check| check.service_id)?
        };
        if Some(id.as_str()) != active {
            self.hibernate(&id, HibernateReason::Periodic);
        }
        Some(id)
    }

    pub fn abort_periodic(&self, active: Option<&str>, reason: HibernateReason) -> Option<String> {
        let id = {
            let mut slot = self.periodic.lock().unwrap();
            slot.take().map(|check| check.service_id)?
        };
        if Some(id.as_str()) != active {
            self.hibernate(&id, reason);
        }
        Some(id)
    }

    /// Enforces `1 active + max_inactive` loaded views before a new view is
    /// created. Pinned, media-playing, and Live services are protected; the
    /// current active view is the last candidate. Returns the evicted ids.
    /// The memory guard can still unload Live services at emergency pressure.
    pub fn evict_for_capacity(
        &self,
        incoming: &str,
        active: Option<&str>,
        services: &[Service],
        max_inactive: u32,
    ) -> Vec<String> {
        if self.webviews.lock().unwrap().contains_key(incoming) {
            return Vec::new();
        }
        // Before creating the incoming view, leave room for it: the final
        // count is 1 active + max_inactive. The previous active may be
        // evicted if the cap is 0.
        self.evict_until(Some(incoming), active, services, max_inactive, true)
    }

    /// Applies a newly lowered cap without creating a view. The active view
    /// is never evicted here.
    pub fn enforce_capacity(
        &self,
        active: Option<&str>,
        services: &[Service],
        max_inactive: u32,
    ) -> Vec<String> {
        self.evict_until(None, active, services, 1 + max_inactive, false)
    }

    fn evict_until(
        &self,
        incoming: Option<&str>,
        active: Option<&str>,
        services: &[Service],
        max_loaded: u32,
        allow_active_eviction: bool,
    ) -> Vec<String> {
        let media = self.media_map();
        let mut evicted = Vec::new();
        loop {
            let loaded_count = self.webviews.lock().unwrap().len() as u32;
            if loaded_count <= max_loaded {
                break;
            }

            let last_used = self.last_used.lock().unwrap().clone();
            let mut candidates: Vec<(String, Instant, bool)> = self
                .loaded_ids()
                .into_iter()
                .filter(|id| Some(id.as_str()) != incoming)
                .filter(|id| allow_active_eviction || Some(id.as_str()) != active)
                .filter(|id| !media.get(id).copied().unwrap_or(false))
                .filter_map(|id| {
                    let service = services.iter().find(|service| service.id == id)?;
                    if service.keep_loaded || service.notification_policy.is_live() {
                        return None;
                    }
                    Some((
                        id.clone(),
                        last_used.get(&id).copied().unwrap_or_else(Instant::now),
                        Some(id.as_str()) == active,
                    ))
                })
                .collect();

            candidates.sort_by_key(|(_, used, is_active)| (*is_active, *used));

            let Some((victim, _, _)) = candidates.into_iter().next() else {
                break;
            };
            if !self.hibernate(&victim, HibernateReason::Lru) {
                break;
            }
            evicted.push(victim);
        }
        evicted
    }

    /// Hibernates for background suspension. Live services (and explicit pins
    /// or media) are exempt unless memory pressure is high.
    pub fn hibernate_for_background(&self, services: &[Service], include_live: bool) -> bool {
        let media = self.media_map();
        let mut changed = false;
        for id in self.loaded_ids() {
            let Some(service) = services.iter().find(|service| service.id == id) else {
                continue;
            };
            if service.keep_loaded || media.get(&id).copied().unwrap_or(false) {
                continue;
            }
            if service.notification_policy.is_live() && !include_live {
                continue;
            }
            changed |= self.hibernate(&id, HibernateReason::Background);
        }
        changed
    }

    /// Closes a service webview and remembers why it is sleeping. Manual
    /// hibernation can also mark a never-opened service as sleeping.
    pub fn hibernate(&self, id: &str, reason: HibernateReason) -> bool {
        self.cancel_periodic_for(id);
        let was_loaded = self.webviews.lock().unwrap().contains_key(id);
        if was_loaded {
            self.close(id);
        }
        if was_loaded || reason == HibernateReason::Manual {
            self.hibernated
                .lock()
                .unwrap()
                .insert(id.to_string(), reason);
        }
        self.inactive_since.lock().unwrap().remove(id);
        self.media.lock().unwrap().remove(id);
        was_loaded
    }

    pub fn hibernate_inactive(&self, active: Option<&str>, reason: HibernateReason) -> bool {
        let ids = self.loaded_ids();
        let mut changed = false;
        for id in ids {
            if Some(id.as_str()) != active {
                changed |= self.hibernate(&id, reason);
            }
        }
        changed
    }

    pub fn hibernate_all(&self, reason: HibernateReason) -> bool {
        let ids = self.loaded_ids();
        let mut changed = false;
        for id in ids {
            changed |= self.hibernate(&id, reason);
        }
        changed
    }

    /// Used for screen lock / fast-user-switch: release views but keep media
    /// playing (music, calls) alive. A full system sleep still uses
    /// `hibernate_all`.
    pub fn hibernate_all_but_media(&self, reason: HibernateReason) -> bool {
        let media = self.media_map();
        let mut changed = false;
        for id in self.loaded_ids() {
            if media.get(&id).copied().unwrap_or(false) {
                continue;
            }
            changed |= self.hibernate(&id, reason);
        }
        changed
    }

    /// Called when the window regains focus. Only services unloaded because
    /// of background suspension are woken automatically; manual/idle sleep
    /// stays asleep until the user clicks it.
    pub fn wake_background_active(&self, id: &str) -> bool {
        let mut sleeping = self.hibernated.lock().unwrap();
        if sleeping.get(id) == Some(&HibernateReason::Background) {
            sleeping.remove(id);
            true
        } else {
            false
        }
    }

    /// Returns loaded, non-active services that have been inactive for at
    /// least `cutoff`.
    pub fn inactive_ready(&self, cutoff: Duration, active: Option<&str>) -> Vec<String> {
        let loaded: std::collections::HashSet<String> =
            self.webviews.lock().unwrap().keys().cloned().collect();
        let now = Instant::now();
        self.inactive_since
            .lock()
            .unwrap()
            .iter()
            .filter(|(id, since)| {
                Some(id.as_str()) != active
                    && loaded.contains(*id)
                    && now.duration_since(**since) >= cutoff
            })
            .map(|(id, _)| id.clone())
            .collect()
    }

    pub fn unread_map(&self) -> HashMap<String, Unread> {
        self.unread.lock().unwrap().clone()
    }

    /// Returns true when the stored value changed.
    pub fn set_unread(&self, id: &str, unread: Unread) -> bool {
        let mut map = self.unread.lock().unwrap();
        if map.get(id) == Some(&unread) {
            return false;
        }
        map.insert(id.to_string(), unread);
        true
    }

    pub fn clear_unread(&self, id: &str) {
        self.unread.lock().unwrap().remove(id);
    }

    /// Removes all runtime state for a deleted service.
    pub fn forget(&self, id: &str) {
        self.close(id);
        self.hibernated.lock().unwrap().remove(id);
        self.inactive_since.lock().unwrap().remove(id);
        self.last_used.lock().unwrap().remove(id);
        self.unread.lock().unwrap().remove(id);
        self.media.lock().unwrap().remove(id);
        self.last_urls.lock().unwrap().remove(id);
        self.last_periodic.lock().unwrap().remove(id);
    }

    /// Hides the active view while a shell dialog is open, then shows it again.
    pub fn set_overlay(&self, hidden: bool, active: Option<&Service>) {
        self.overlay_hidden.store(hidden, Ordering::SeqCst);

        let Some(service) = active else {
            return;
        };
        let Some(webview) = self.get(&service.id) else {
            return;
        };

        if hidden {
            let _ = webview.hide();
        } else {
            self.apply_bounds(&webview);
            let _ = webview.show();
            let _ = webview.set_focus();
        }
    }

    pub fn close(&self, id: &str) {
        self.cancel_periodic_for(id);
        if let Some(webview) = self.webviews.lock().unwrap().remove(id) {
            let _ = webview.close();
        }
        self.media.lock().unwrap().remove(id);
    }

    pub fn close_all(&self) {
        let mut webviews = self.webviews.lock().unwrap();
        for (_, webview) in webviews.drain() {
            let _ = webview.close();
        }
        drop(webviews);
        self.hibernated.lock().unwrap().clear();
        self.inactive_since.lock().unwrap().clear();
        self.last_used.lock().unwrap().clear();
        self.unread.lock().unwrap().clear();
        self.media.lock().unwrap().clear();
        self.last_urls.lock().unwrap().clear();
        self.periodic.lock().unwrap().take();
        self.last_periodic.lock().unwrap().clear();
    }

    /// Current page URL for a live view, falling back to `None` when the view
    /// has not been created yet.
    pub fn url(&self, id: &str) -> Option<String> {
        self.get(id)?.url().ok().map(|url| url.to_string())
    }

    pub fn back(&self, id: &str) -> Result<(), String> {
        self.eval(id, "window.history.back()")
    }

    pub fn forward(&self, id: &str) -> Result<(), String> {
        self.eval(id, "window.history.forward()")
    }

    pub fn reload(&self, id: &str) -> Result<(), String> {
        let webview = self.live(id)?;
        webview
            .reload()
            .map_err(|error| format!("Could not reload the service: {error}"))
    }

    pub fn home(&self, id: &str, url: &str) -> Result<(), String> {
        let parsed = Url::parse(url).map_err(|_| {
            "This service has an invalid home URL. Edit it and try again.".to_string()
        })?;
        let webview = self.live(id)?;
        webview
            .navigate(parsed)
            .map_err(|error| format!("Could not navigate home: {error}"))
    }

    fn eval(&self, id: &str, script: &str) -> Result<(), String> {
        let webview = self.live(id)?;
        webview
            .eval(script)
            .map_err(|error| format!("Could not run the navigation command: {error}"))
    }

    fn live(&self, id: &str) -> Result<Webview, String> {
        self.get(id)
            .ok_or_else(|| "This service is not loaded yet. Select it first.".to_string())
    }

    fn get(&self, id: &str) -> Option<Webview> {
        self.webviews.lock().ok()?.get(id).cloned()
    }

    fn apply_bounds(&self, webview: &Webview) {
        let bounds = *self.bounds.lock().unwrap();
        let _ = webview.set_position(LogicalPosition::new(bounds.x, bounds.y));
        let _ = webview.set_size(LogicalSize::new(bounds.width, bounds.height));
    }

    fn ensure(
        &self,
        app: &AppHandle,
        service: &Service,
        throttling: BackgroundThrottlingPolicy,
    ) -> Result<Webview, String> {
        let mut webviews = self.webviews.lock().unwrap();
        if let Some(webview) = webviews.get(&service.id) {
            return Ok(webview.clone());
        }

        let window = app
            .get_window(MAIN_WINDOW)
            .ok_or_else(|| "The main window is not available.".to_string())?;

        let url = Url::parse(service.wake_url())
            .map_err(|_| format!("“{}” has an invalid URL. Edit the service.", service.name))?;

        let bounds = *self.bounds.lock().unwrap();

        let mut builder = WebviewBuilder::new(service.webview_label(), WebviewUrl::External(url))
            .focused(false)
            .accept_first_mouse(true)
            .background_throttling(throttling)
            .initialization_script(UNREAD_OBSERVER_SCRIPT)
            .initialization_script(MEDIA_OBSERVER_SCRIPT)
            // Keep embedded content on the web. This blocks file://, tauri:// and
            // javascript: navigation from a misbehaving page.
            .on_navigation(|url| matches!(url.scheme(), "http" | "https" | "about"))
            .on_permission_request(|_webview, kind| match kind {
                PermissionKind::Microphone | PermissionKind::Camera => PermissionResponse::Allow,
                _ => PermissionResponse::Default,
            });

        if let Some(user_agent) = service.resolved_user_agent() {
            builder = builder.user_agent(&user_agent);
        }

        if let Some(profile) = service.profile_identifier() {
            builder = builder.profile_identifier(profile);
        }

        // target="_blank" links, OAuth popups and share dialogs go to the
        // user's real browser instead of spawning an unmanaged window.
        let popup_app = app.clone();
        builder = builder.on_new_window(move |url, _features| {
            let _ = open_in_browser(&popup_app, url.as_str());
            NewWindowResponse::Deny
        });

        let load_app = app.clone();
        let service_id = service.id.clone();
        let last_url_app = app.clone();
        let last_url_id = service.id.clone();
        builder = builder.on_page_load(move |_webview, payload| {
            let event = match payload.event() {
                PageLoadEvent::Started => "service-loading",
                PageLoadEvent::Finished => "service-url",
            };
            let url = payload.url().as_str();

            if matches!(payload.event(), PageLoadEvent::Finished) {
                if let Some(state) = last_url_app.try_state::<AppState>() {
                    state.webviews.set_last_url(&last_url_id, url);
                }
            }

            let payload = serde_json::json!({
                "id": service_id.as_str(),
                "url": url,
            });
            let _ = load_app.emit_to(MAIN_WEBVIEW, event, payload);
        });

        let webview = window
            .add_child(
                builder,
                LogicalPosition::new(bounds.x, bounds.y),
                LogicalSize::new(bounds.width, bounds.height),
            )
            .map_err(|error| {
                format!(
                    "Could not create the “{}” view: {error}. Check its URL and try again.",
                    service.name
                )
            })?;

        self.apply_bounds(&webview);
        webviews.insert(service.id.clone(), webview.clone());
        Ok(webview)
    }
}

pub fn open_in_browser(app: &AppHandle, url: &str) -> Result<(), String> {
    use tauri_plugin_opener::OpenerExt;
    app.opener()
        .open_url(url, None::<&str>)
        .map_err(|error| format!("Could not open the default browser: {error}"))
}
