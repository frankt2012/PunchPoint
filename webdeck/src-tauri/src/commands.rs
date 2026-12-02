use crate::config::{validate_service, IconMode, Service, ServiceInput, Settings, UiState};
use crate::webviews::{Bounds, HibernateReason, Unread, WebviewManager};
use crate::{icons, menu, unread};
use crate::{AppState, MAIN_WEBVIEW};
use base64::{engine::general_purpose::STANDARD, Engine as _};
use serde::Serialize;
use std::collections::HashMap;
use std::sync::atomic::Ordering;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager, State};
use url::Url;

fn governance(state: &AppState) -> (Settings, Vec<Service>) {
    let store = state.store.lock().unwrap();
    let config = store.config();
    (config.settings.clone(), config.services.clone())
}

fn evict_for_incoming(state: &AppState, incoming: &str, previous_active: Option<&str>) {
    let (settings, services) = governance(state);
    state.webviews.evict_for_capacity(
        incoming,
        previous_active,
        &services,
        settings.max_loaded_inactive,
    );
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Snapshot {
    pub services: Vec<Service>,
    pub ui: UiState,
    pub settings: Settings,
    pub active_service_id: Option<String>,
    pub active_url: Option<String>,
    pub sleeping_service_ids: Vec<String>,
    pub loaded_service_ids: Vec<String>,
    pub unread: HashMap<String, Unread>,
    pub icons: HashMap<String, String>,
    pub error: Option<String>,
}

pub fn snapshot(state: &AppState, error: Option<String>) -> Snapshot {
    let (services, ui, settings, active_service_id) = {
        let store = state.store.lock().unwrap();
        let config = store.config();
        (
            config.services.clone(),
            config.ui.clone(),
            config.settings.clone(),
            config.active_service_id.clone(),
        )
    };

    let active_url = active_service_id.as_ref().and_then(|id| {
        state.webviews.url(id).or_else(|| {
            services
                .iter()
                .find(|service| &service.id == id)
                .map(|service| service.url.clone())
        })
    });

    Snapshot {
        icons: state.icons.snapshot(&services),
        services,
        ui,
        settings,
        active_service_id,
        active_url,
        sleeping_service_ids: state.webviews.sleeping_ids(),
        loaded_service_ids: state.webviews.loaded_ids(),
        unread: state.webviews.unread_map(),
        error,
    }
}

pub fn active_service(state: &AppState) -> Option<Service> {
    let store = state.store.lock().unwrap();
    let config = store.config();
    let id = config.active_service_id.as_deref()?;
    config
        .services
        .iter()
        .find(|service| service.id == id)
        .cloned()
}

/// Validates the service id, marks it active, and persists the choice.
/// Returns the previously active service id so its view can be hidden.
pub fn select_service(state: &AppState, id: &str) -> Result<Option<String>, String> {
    let mut store = state.store.lock().unwrap();
    let config = store.config();

    if !config.services.iter().any(|service| service.id == id) {
        return Err("That service no longer exists.".into());
    }

    let previous = config
        .active_service_id
        .clone()
        .filter(|previous| previous != id);

    store.config_mut().active_service_id = Some(id.to_string());
    store
        .save()
        .map_err(|error| format!("Could not save the active service: {error}"))?;

    Ok(previous)
}

fn no_active() -> String {
    "No service is selected. Add one to get started.".into()
}

fn save_error(error: std::io::Error) -> String {
    format!("Could not save the config file: {error}")
}

fn rebuild_menu(app: &AppHandle) {
    if let Err(error) = menu::install(app) {
        eprintln!("webdeck: could not rebuild the app menu: {error}");
    }
}

#[tauri::command]
pub fn get_snapshot(state: State<'_, AppState>) -> Snapshot {
    snapshot(&state, None)
}

/// Called by the shell after it knows its content rectangle. Picks the saved
/// active service (or the first one) and creates its webview.
#[tauri::command]
pub fn restore_session(
    app: AppHandle,
    state: State<'_, AppState>,
    bounds: Bounds,
) -> Result<Snapshot, String> {
    state.webviews.set_bounds(bounds);

    let target = {
        let store = state.store.lock().unwrap();
        let config = store.config();
        config
            .active_service_id
            .clone()
            .filter(|id| config.services.iter().any(|service| &service.id == id))
            .or_else(|| config.services.first().map(|service| service.id.clone()))
    };

    let mut error = None;
    if let Some(id) = target {
        let previous = select_service(&state, &id)?;
        if let Some(service) = active_service(&state) {
            error = state
                .webviews
                .activate(
                    &app,
                    &service,
                    previous.as_deref(),
                    state.webviews.overlay_hidden(),
                )
                .err();
        }
    }

    let (settings, services, active_id) = {
        let store = state.store.lock().unwrap();
        let config = store.config();
        (
            config.settings.clone(),
            config.services.clone(),
            config.active_service_id.clone(),
        )
    };

    for service in &services {
        if Some(&service.id) == active_id.as_ref() {
            continue;
        }

        if service.notification_policy.is_live() || service.keep_loaded {
            if let Err(error) = state.webviews.preload(&app, service) {
                eprintln!("webdeck: could not preload {}: {error}", service.name);
            }
        } else if settings.hibernate_on_startup && service.hibernate_enabled {
            state
                .webviews
                .mark_sleeping(&service.id, HibernateReason::Startup);
        }
    }

    Ok(snapshot(&state, error))
}

#[tauri::command]
pub fn activate_service(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
) -> Result<Snapshot, String> {
    let previous = select_service(&state, &id)?;
    let service = active_service(&state).ok_or_else(no_active)?;
    evict_for_incoming(&state, &service.id, previous.as_deref());

    let error = state
        .webviews
        .activate(
            &app,
            &service,
            previous.as_deref(),
            state.webviews.overlay_hidden(),
        )
        .err();

    Ok(snapshot(&state, error))
}

#[tauri::command]
pub fn save_service(
    app: AppHandle,
    state: State<'_, AppState>,
    input: ServiceInput,
) -> Result<Snapshot, String> {
    let (service, previous_active, was_active, requires_reload, url_changed, created) = {
        let mut store = state.store.lock().unwrap();
        let config = store.config();

        let existing_index = input
            .id
            .as_ref()
            .and_then(|id| config.services.iter().position(|service| &service.id == id));
        let existing = existing_index.map(|index| config.services[index].clone());
        let service = validate_service(&input, existing.as_ref())?;

        let requires_reload = existing.as_ref().is_some_and(|old| {
            old.url != service.url
                || old.resolved_user_agent() != service.resolved_user_agent()
                || old.notification_policy != service.notification_policy
        });
        let url_changed = existing.as_ref().is_some_and(|old| old.url != service.url);
        let created = existing.is_none();
        let was_active = config.active_service_id.as_deref() == Some(service.id.as_str());
        let previous_active = config.active_service_id.clone();

        {
            let config = store.config_mut();
            match existing_index {
                Some(index) => config.services[index] = service.clone(),
                None => config.services.push(service.clone()),
            }
            if created {
                config.active_service_id = Some(service.id.clone());
            }
        }

        store.save().map_err(save_error)?;

        (
            service,
            previous_active,
            was_active,
            requires_reload,
            url_changed,
            created,
        )
    };

    if requires_reload {
        state.webviews.close(&service.id);
    }

    let mut error = None;
    if created || was_active {
        let previous = if created {
            previous_active.as_deref()
        } else {
            None
        };
        evict_for_incoming(&state, &service.id, previous);
        error = state
            .webviews
            .activate(&app, &service, previous, state.webviews.overlay_hidden())
            .err();
    } else if service.notification_policy.is_live() || service.keep_loaded {
        if let Err(load_error) = state.webviews.preload(&app, &service) {
            eprintln!(
                "webdeck: could not preload edited service {}: {load_error}",
                service.name
            );
        }
    }

    icons::refresh_after_save(&app, &service, url_changed);
    rebuild_menu(&app);
    Ok(snapshot(&state, error))
}

#[tauri::command]
pub fn delete_service(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
) -> Result<Snapshot, String> {
    let (next_active, was_active, now_empty) = {
        let mut store = state.store.lock().unwrap();
        let config = store.config();

        let index = config
            .services
            .iter()
            .position(|service| service.id == id)
            .ok_or_else(|| "That service no longer exists.".to_string())?;
        let was_active = config.active_service_id.as_deref() == Some(id.as_str());

        let mut next_active = None;
        {
            let config = store.config_mut();
            config.services.remove(index);

            if was_active {
                let next = if config.services.is_empty() {
                    None
                } else {
                    Some(
                        config.services[index.min(config.services.len() - 1)]
                            .id
                            .clone(),
                    )
                };
                config.active_service_id = next.clone();
                next_active = next;
            }
        }

        store.save().map_err(save_error)?;
        (next_active, was_active, store.config().services.is_empty())
    };

    state.webviews.forget(&id);
    state.icons.remove_cache(&id);
    if now_empty {
        state.webviews.close_all();
    }

    let mut error = None;
    if was_active && next_active.is_some() {
        if let Some(service) = active_service(&state) {
            error = state
                .webviews
                .activate(&app, &service, None, state.webviews.overlay_hidden())
                .err();
        }
    }

    unread::update_dock_badge(&app);
    rebuild_menu(&app);
    Ok(snapshot(&state, error))
}

fn find_service(state: &AppState, id: &str) -> Option<Service> {
    let store = state.store.lock().unwrap();
    store
        .config()
        .services
        .iter()
        .find(|service| service.id == id)
        .cloned()
}

fn update_icon_config(
    state: &AppState,
    id: &str,
    mode: IconMode,
    value: String,
) -> Result<Service, String> {
    let mut store = state.store.lock().unwrap();
    let config = store.config_mut();
    let service = config
        .services
        .iter_mut()
        .find(|service| service.id == id)
        .ok_or_else(|| "That service no longer exists.".to_string())?;

    service.icon_mode = mode;
    service.icon_value = value.trim().to_string();
    let updated = service.clone();
    store.save().map_err(save_error)?;
    Ok(updated)
}

#[tauri::command]
pub fn hibernate_service(state: State<'_, AppState>, id: String) -> Result<Snapshot, String> {
    if find_service(&state, &id).is_none() {
        return Err("That service no longer exists.".into());
    }
    state.webviews.hibernate(&id, HibernateReason::Manual);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn wake_service(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
) -> Result<Snapshot, String> {
    let previous = select_service(&state, &id)?;
    let service = active_service(&state).ok_or_else(no_active)?;
    evict_for_incoming(&state, &service.id, previous.as_deref());
    let error = state
        .webviews
        .activate(
            &app,
            &service,
            previous.as_deref(),
            state.webviews.overlay_hidden(),
        )
        .err();
    Ok(snapshot(&state, error))
}

#[tauri::command]
pub fn hibernate_inactive(state: State<'_, AppState>) -> Result<Snapshot, String> {
    let (active, services) = {
        let store = state.store.lock().unwrap();
        let config = store.config();
        (config.active_service_id.clone(), config.services.clone())
    };
    let media = state.webviews.media_map();
    for id in state.webviews.loaded_ids() {
        if Some(id.as_str()) == active.as_deref() {
            continue;
        }
        let Some(service) = services.iter().find(|service| service.id == id) else {
            continue;
        };
        if service.keep_loaded || media.get(&id).copied().unwrap_or(false) {
            continue;
        }
        state.webviews.hibernate(&id, HibernateReason::Manual);
    }
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn set_service_muted(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
    muted: bool,
) -> Result<Snapshot, String> {
    {
        let mut store = state.store.lock().unwrap();
        let config = store.config_mut();
        let service = config
            .services
            .iter_mut()
            .find(|service| service.id == id)
            .ok_or_else(|| "That service no longer exists.".to_string())?;
        service.muted = muted;
        store.save().map_err(save_error)?;
    }

    unread::update_dock_badge(&app);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn save_settings(
    app: AppHandle,
    state: State<'_, AppState>,
    mut settings: Settings,
) -> Result<Snapshot, String> {
    settings.idle_minutes_legacy = None;
    settings.idle_seconds = settings.idle_seconds.clamp(10, 3600);
    settings.max_loaded_inactive = settings.max_loaded_inactive.min(8);
    settings.periodic_interval_seconds = settings.periodic_interval_seconds.clamp(60, 3600);
    settings.periodic_window_seconds = settings.periodic_window_seconds.clamp(10, 120);
    settings.periodic_jitter_seconds = settings.periodic_jitter_seconds.min(600);

    {
        let mut store = state.store.lock().unwrap();
        store.config_mut().settings = settings.clone();
        store.save().map_err(save_error)?;
    }

    let (_, services) = governance(&state);
    let active = {
        let store = state.store.lock().unwrap();
        store.config().active_service_id.clone()
    };
    state
        .webviews
        .enforce_capacity(active.as_deref(), &services, settings.max_loaded_inactive);

    unread::update_dock_badge(&app);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn set_icon_auto(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
) -> Result<Snapshot, String> {
    let service = update_icon_config(&state, &id, IconMode::Auto, String::new())?;
    state.icons.remove_cache(&id);
    state.icons.schedule(&app, service, false);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn set_icon_url(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
    url: String,
) -> Result<Snapshot, String> {
    let trimmed = url.trim();
    let parsed = Url::parse(trimmed).map_err(|_| "Enter a valid image URL.".to_string())?;
    if !matches!(parsed.scheme(), "http" | "https") {
        return Err("Icon URLs must start with http:// or https://.".into());
    }

    let service = update_icon_config(&state, &id, IconMode::Url, trimmed.to_string())?;
    state.icons.remove_cache(&id);
    state.icons.schedule(&app, service, true);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn set_icon_from_bytes(
    state: State<'_, AppState>,
    id: String,
    data: String,
    filename: String,
) -> Result<Snapshot, String> {
    if find_service(&state, &id).is_none() {
        return Err("That service no longer exists.".into());
    }
    let bytes = STANDARD
        .decode(data.as_bytes())
        .map_err(|_| "Could not read the selected image.".to_string())?;

    state.icons.apply_local_bytes(&id, &bytes, &filename)?;
    update_icon_config(&state, &id, IconMode::File, filename)?;
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn refresh_service_icon(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
) -> Result<Snapshot, String> {
    let service =
        find_service(&state, &id).ok_or_else(|| "That service no longer exists.".to_string())?;
    if service.icon_mode == IconMode::File {
        return Err("Choose the local file again to refresh this icon.".into());
    }

    state.icons.remove_cache(&id);
    state.icons.schedule(&app, service, true);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn reorder_services(
    app: AppHandle,
    state: State<'_, AppState>,
    ids: Vec<String>,
) -> Result<Snapshot, String> {
    {
        let mut store = state.store.lock().unwrap();
        let config = store.config();

        if ids.len() != config.services.len() {
            return Err("The reorder request did not include every service.".into());
        }

        let mut by_id: HashMap<String, Service> = config
            .services
            .iter()
            .cloned()
            .map(|service| (service.id.clone(), service))
            .collect();

        let mut ordered = Vec::with_capacity(ids.len());
        for id in &ids {
            let service = by_id
                .remove(id)
                .ok_or_else(|| "The reorder request named an unknown service.".to_string())?;
            ordered.push(service);
        }

        if !by_id.is_empty() {
            return Err("The reorder request was missing a service.".into());
        }

        store.config_mut().services = ordered;
        store.save().map_err(save_error)?;
    }

    rebuild_menu(&app);
    Ok(snapshot(&state, None))
}

#[tauri::command]
pub fn set_sidebar(state: State<'_, AppState>, width: f64, collapsed: bool) -> Result<(), String> {
    let mut store = state.store.lock().unwrap();
    let width = if width.is_finite() {
        width.clamp(200.0, 360.0)
    } else {
        260.0
    };

    {
        let ui = &mut store.config_mut().ui;
        ui.sidebar_width = width;
        ui.sidebar_collapsed = collapsed;
    }

    store.save().map_err(save_error)
}

#[tauri::command]
pub fn set_bounds(state: State<'_, AppState>, bounds: Bounds) {
    state.webviews.update_bounds(bounds);
}

#[tauri::command]
pub fn set_overlay_hidden(state: State<'_, AppState>, hidden: bool) -> Result<(), String> {
    let active = active_service(&state);
    state.webviews.set_overlay(hidden, active.as_ref());
    Ok(())
}

fn with_active<F>(state: &AppState, action: F) -> Result<(), String>
where
    F: FnOnce(&WebviewManager, &Service) -> Result<(), String>,
{
    let service = active_service(state).ok_or_else(no_active)?;
    action(&state.webviews, &service)
}

#[tauri::command]
pub fn go_back(state: State<'_, AppState>) -> Result<(), String> {
    with_active(&state, |manager, service| manager.back(&service.id))
}

#[tauri::command]
pub fn go_forward(state: State<'_, AppState>) -> Result<(), String> {
    with_active(&state, |manager, service| manager.forward(&service.id))
}

#[tauri::command]
pub fn reload_service(state: State<'_, AppState>) -> Result<(), String> {
    with_active(&state, |manager, service| manager.reload(&service.id))
}

#[tauri::command]
pub fn go_home(state: State<'_, AppState>) -> Result<(), String> {
    with_active(&state, |manager, service| {
        manager.home(&service.id, &service.url)
    })
}

#[tauri::command]
pub fn copy_active_url(state: State<'_, AppState>) -> Result<String, String> {
    let service = active_service(&state).ok_or_else(no_active)?;
    let url = state.webviews.url(&service.id).unwrap_or(service.url);
    write_clipboard(&url)?;
    Ok(url)
}

#[tauri::command]
pub fn open_active_external(app: AppHandle, state: State<'_, AppState>) -> Result<(), String> {
    let service = active_service(&state).ok_or_else(no_active)?;
    let url = state.webviews.url(&service.id).unwrap_or(service.url);
    crate::webviews::open_in_browser(&app, &url)
}

/// Menu-driven activation: persist, show, then tell the shell to re-render.
pub fn switch_from_menu(app: &AppHandle, id: &str) {
    let state = app.state::<AppState>();
    let previous = match select_service(&state, id) {
        Ok(previous) => previous,
        Err(error) => {
            let snapshot = snapshot(&state, Some(error));
            let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
            return;
        }
    };

    if let Some(service) = active_service(&state) {
        evict_for_incoming(&state, &service.id, previous.as_deref());
        let error = state
            .webviews
            .activate(
                app,
                &service,
                previous.as_deref(),
                state.webviews.overlay_hidden(),
            )
            .err();
        let snapshot = snapshot(&state, error);
        let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
    } else {
        let snapshot = snapshot(&state, None);
        let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
    }
}

const BACKGROUND_GRACE_SECONDS: u64 = 30;

/// Called from the Tauri window event handler. Background suspension is
/// opt-in; after 30 seconds without focus, every service view is destroyed.
/// Focus restoration wakes only views that were unloaded for that reason, so
/// manually/idle-hibernated services stay asleep.
pub fn handle_window_focus(app: &AppHandle, focused: bool) {
    let state = app.state::<AppState>();
    let epoch = state.focus_epoch.fetch_add(1, Ordering::SeqCst) + 1;

    if focused {
        if let Some(active) = active_service(&state) {
            if state.webviews.wake_background_active(&active.id) {
                let error = state
                    .webviews
                    .activate(app, &active, None, state.webviews.overlay_hidden())
                    .err();
                let snapshot = snapshot(&state, error);
                let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
            }
        }
        return;
    }

    let suspend = {
        let store = state.store.lock().unwrap();
        store.config().settings.suspend_in_background
    };
    if !suspend {
        return;
    }

    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(BACKGROUND_GRACE_SECONDS));

        let state = app.state::<AppState>();
        if state.focus_epoch.load(Ordering::SeqCst) != epoch {
            return;
        }

        let still_enabled = {
            let store = state.store.lock().unwrap();
            store.config().settings.suspend_in_background
        };
        if !still_enabled {
            return;
        }

        if let Some(window) = app.get_window(crate::MAIN_WINDOW) {
            if window.is_focused().unwrap_or(false) {
                return;
            }
        }

        let (services, include_live) = {
            let store = state.store.lock().unwrap();
            let services = store.config().services.clone();
            let include_live = state.governor.memory.lock().unwrap().level != "normal";
            (services, include_live)
        };

        if state
            .webviews
            .hibernate_for_background(&services, include_live)
        {
            let snapshot = snapshot(&state, None);
            let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
        }
    });
}

fn write_clipboard(text: &str) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    {
        use std::io::Write;
        use std::process::{Command, Stdio};

        let mut child = Command::new("pbcopy")
            .stdin(Stdio::piped())
            .spawn()
            .map_err(|error| format!("Could not start pbcopy: {error}"))?;

        if let Some(mut stdin) = child.stdin.take() {
            stdin
                .write_all(text.as_bytes())
                .map_err(|error| format!("Could not copy the URL: {error}"))?;
        }

        let status = child
            .wait()
            .map_err(|error| format!("Could not copy the URL: {error}"))?;
        if !status.success() {
            return Err("The clipboard command failed.".into());
        }

        Ok(())
    }

    #[cfg(not(target_os = "macos"))]
    {
        let _ = text;
        Err("Clipboard copy is currently implemented for macOS only.".into())
    }
}
