use crate::config::Service;
use crate::{MAIN_WEBVIEW, MAIN_WINDOW};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use tauri::webview::{
    NewWindowResponse, PageLoadEvent, PermissionKind, PermissionResponse, WebviewBuilder,
};
use tauri::{AppHandle, Emitter, LogicalPosition, LogicalSize, Manager, Webview, WebviewUrl};
use url::Url;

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
        let webview = self.ensure(app, service)?;

        if let Some(previous) = previous {
            if previous != service.id {
                if let Some(old) = self.get(previous) {
                    let _ = old.hide();
                }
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
        if let Some(webview) = self.webviews.lock().unwrap().remove(id) {
            let _ = webview.close();
        }
    }

    pub fn close_all(&self) {
        let mut webviews = self.webviews.lock().unwrap();
        for (_, webview) in webviews.drain() {
            let _ = webview.close();
        }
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

    fn ensure(&self, app: &AppHandle, service: &Service) -> Result<Webview, String> {
        let mut webviews = self.webviews.lock().unwrap();
        if let Some(webview) = webviews.get(&service.id) {
            return Ok(webview.clone());
        }

        let window = app
            .get_window(MAIN_WINDOW)
            .ok_or_else(|| "The main window is not available.".to_string())?;

        let url = Url::parse(&service.url)
            .map_err(|_| format!("“{}” has an invalid URL. Edit the service.", service.name))?;

        let bounds = *self.bounds.lock().unwrap();

        let mut builder = WebviewBuilder::new(service.webview_label(), WebviewUrl::External(url))
            .focused(false)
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
        builder = builder.on_page_load(move |_webview, payload| {
            let event = match payload.event() {
                PageLoadEvent::Started => "service-loading",
                PageLoadEvent::Finished => "service-url",
            };
            let payload = serde_json::json!({
                "id": service_id.as_str(),
                "url": payload.url().as_str(),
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
