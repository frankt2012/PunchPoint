mod commands;
mod config;
mod governor;
mod icons;
mod menu;
mod power;
mod unread;
mod webviews;

use config::ConfigStore;
use governor::Governor;
use icons::IconManager;
use std::sync::atomic::AtomicU64;
use std::sync::Mutex;
use tauri::Manager;
use webviews::WebviewManager;

pub const MAIN_WINDOW: &str = "main";
pub const MAIN_WEBVIEW: &str = "main";

pub struct AppState {
    pub store: Mutex<ConfigStore>,
    pub webviews: WebviewManager,
    pub icons: IconManager,
    pub governor: Governor,
    pub focus_epoch: AtomicU64,
}

pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let config_dir = app.path().app_config_dir()?;
            let store = ConfigStore::load(config_dir)?;
            let icons = IconManager::new(app.handle()).map_err(std::io::Error::other)?;

            app.manage(AppState {
                store: Mutex::new(store),
                webviews: WebviewManager::default(),
                icons,
                governor: Governor::default(),
                focus_epoch: AtomicU64::new(0),
            });

            menu::install(app.handle())?;

            icons::spawn_startup_fetch(app.handle().clone());
            governor::spawn(app.handle().clone());
            power::install(app.handle().clone());
            unread::spawn_poller(app.handle().clone());
            unread::update_dock_badge(app.handle());

            Ok(())
        })
        .on_window_event(|window, event| {
            if let tauri::WindowEvent::Focused(focused) = event {
                commands::handle_window_focus(window.app_handle(), *focused);
            }
        })
        .on_menu_event(menu::on_menu_event)
        .invoke_handler(tauri::generate_handler![
            commands::get_snapshot,
            commands::restore_session,
            commands::activate_service,
            commands::save_service,
            commands::delete_service,
            commands::reorder_services,
            commands::hibernate_service,
            commands::wake_service,
            commands::hibernate_inactive,
            commands::set_service_muted,
            commands::save_settings,
            governor::get_governor_status,
            commands::set_icon_auto,
            commands::set_icon_url,
            commands::set_icon_from_bytes,
            commands::refresh_service_icon,
            commands::set_sidebar,
            commands::set_bounds,
            commands::set_overlay_hidden,
            commands::go_back,
            commands::go_forward,
            commands::reload_service,
            commands::go_home,
            commands::copy_active_url,
            commands::open_active_external,
        ])
        .run(tauri::generate_context!())
        .expect("error while running WebDeck");
}
