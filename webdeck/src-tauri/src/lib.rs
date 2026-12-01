mod commands;
mod config;
mod menu;
mod webviews;

use config::ConfigStore;
use std::sync::Mutex;
use tauri::Manager;
use webviews::WebviewManager;

pub const MAIN_WINDOW: &str = "main";
pub const MAIN_WEBVIEW: &str = "main";

pub struct AppState {
    pub store: Mutex<ConfigStore>,
    pub webviews: WebviewManager,
}

pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let config_dir = app.path().app_config_dir()?;
            let store = ConfigStore::load(config_dir)?;

            app.manage(AppState {
                store: Mutex::new(store),
                webviews: WebviewManager::default(),
            });

            menu::install(app.handle())?;

            Ok(())
        })
        .on_menu_event(menu::on_menu_event)
        .invoke_handler(tauri::generate_handler![
            commands::get_snapshot,
            commands::restore_session,
            commands::activate_service,
            commands::save_service,
            commands::delete_service,
            commands::reorder_services,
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
