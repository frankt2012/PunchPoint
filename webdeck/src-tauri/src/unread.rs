use crate::webviews::Unread;
use crate::{AppState, MAIN_WEBVIEW, MAIN_WINDOW};
use serde::Serialize;
use serde_json::Value;
use std::collections::HashMap;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct UnreadPayload {
    pub unread: HashMap<String, Unread>,
}

/// Reads the normalized object maintained by UNREAD_OBSERVER_SCRIPT. This keeps
/// remote service pages away from Tauri IPC entirely.
pub fn spawn_poller(app: AppHandle) {
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(2));
        loop {
            let views = {
                let state = app.state::<AppState>();
                state.webviews.loaded_views()
            };

            for (id, webview) in views {
                let app_callback = app.clone();
                let id_callback = id.clone();
                let _ = webview.eval_with_callback(
                    "({ unread: window.__WEBDECK_UNREAD__ || null, media: window.__WEBDECK_MEDIA_PLAYING__ === true })",
                    move |result| {
                        let Some((unread, media)) = parse_state(&result) else {
                            return;
                        };
                        let state = app_callback.state::<AppState>();
                        state.webviews.set_media_playing(&id_callback, media);

                        let Some(unread) = unread else {
                            return;
                        };
                        if state.webviews.set_unread(&id_callback, unread) {
                            let payload = UnreadPayload {
                                unread: state.webviews.unread_map(),
                            };
                            update_dock_badge(&app_callback);
                            let _ = app_callback.emit_to(MAIN_WEBVIEW, "unread-changed", payload);
                        }
                    },
                );
            }

            std::thread::sleep(Duration::from_secs(4));
        }
    });
}

fn parse_state(result: &str) -> Option<(Option<Unread>, bool)> {
    let value: Value = serde_json::from_str(result).ok()?;
    let value = match value {
        Value::Null => return None,
        Value::String(inner) => serde_json::from_str(&inner).ok()?,
        other => other,
    };
    let object = value.as_object()?;

    // Current format: { unread: {...} | null, media: bool }
    if object.contains_key("unread") || object.contains_key("media") {
        let media = object
            .get("media")
            .and_then(Value::as_bool)
            .unwrap_or(false);
        let unread = object
            .get("unread")
            .and_then(Value::as_object)
            .map(|unread| Unread {
                count: unread
                    .get("count")
                    .and_then(Value::as_u64)
                    .unwrap_or(0)
                    .min(9999) as u32,
                dot: unread.get("dot").and_then(Value::as_bool).unwrap_or(false),
            });
        return Some((unread, media));
    }

    // Compatibility with a direct unread object.
    Some((
        Some(Unread {
            count: object
                .get("count")
                .and_then(Value::as_u64)
                .unwrap_or(0)
                .min(9999) as u32,
            dot: object.get("dot").and_then(Value::as_bool).unwrap_or(false),
        }),
        false,
    ))
}

/// Aggregates non-muted services onto the macOS Dock icon. Dot-only activity
/// uses a bullet label; explicit counts use the numeric badge.
pub fn update_dock_badge(app: &AppHandle) {
    let (settings, services) = {
        let state = app.state::<AppState>();
        let store = state.store.lock().unwrap();
        let config = store.config();
        (config.settings.clone(), config.services.clone())
    };
    let unread = {
        let state = app.state::<AppState>();
        state.webviews.unread_map()
    };

    let mut total: u32 = 0;
    let mut any_dot = false;
    for service in &services {
        if service.muted {
            continue;
        }
        if let Some(state) = unread.get(&service.id) {
            total = total.saturating_add(state.count);
            any_dot |= state.dot;
        }
    }

    let Some(window) = app.get_window(MAIN_WINDOW) else {
        return;
    };

    if !settings.show_dock_badge {
        let _ = window.set_badge_count(None);
        clear_badge_label(&window);
        return;
    }

    if total > 0 {
        clear_badge_label(&window);
        let _ = window.set_badge_count(Some(total as i64));
    } else if any_dot {
        let _ = window.set_badge_count(None);
        set_dot_badge(&window);
    } else {
        let _ = window.set_badge_count(None);
        clear_badge_label(&window);
    }
}

#[cfg(target_os = "macos")]
fn set_dot_badge(window: &tauri::Window) {
    let _ = window.set_badge_label(Some("•".to_string()));
}

#[cfg(not(target_os = "macos"))]
fn set_dot_badge(window: &tauri::Window) {
    let _ = window.set_badge_count(Some(1));
}

#[cfg(target_os = "macos")]
fn clear_badge_label(window: &tauri::Window) {
    let _ = window.set_badge_label(None);
}

#[cfg(not(target_os = "macos"))]
fn clear_badge_label(_window: &tauri::Window) {}
