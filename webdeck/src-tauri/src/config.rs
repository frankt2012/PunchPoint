use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::fs;
use std::io;
use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};
use url::Url;
use uuid::Uuid;

pub const CONFIG_VERSION: u32 = 3;

fn default_true() -> bool {
    true
}

/// Safari's public macOS user agent. WKWebView's stock agent omits the
/// `Version/... Safari/...` tokens, which several sites use to detect an
/// embedded browser.
pub const UA_SAFARI: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.6 Safari/605.1.15";

/// A current desktop Chrome agent on macOS. This is the most reliable preset
/// for WhatsApp Web and Google Messages.
pub const UA_CHROME: &str = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36";

const MAX_NAME_CHARS: usize = 64;
const MAX_UA_CHARS: usize = 1024;
const MAX_URL_CHARS: usize = 2048;

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum UaPreset {
    /// Use WKWebView's stock User-Agent (no override).
    #[default]
    Default,
    /// Replace it with a Safari macOS agent.
    Safari,
    /// Replace it with a Chrome macOS agent.
    Chrome,
    /// Replace it with a user-supplied agent.
    Custom,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum IconMode {
    /// Fetch `<origin>/favicon.ico` automatically.
    #[default]
    Auto,
    /// Download a user-supplied image URL.
    Url,
    /// A local PNG/SVG/ICNS selected through the shell.
    File,
}

/// How a service is allowed to check for notifications while it is inactive.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, Default, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum NotificationPolicy {
    /// Keep the webview loaded and let WebKit run it while hidden.
    Live,
    /// Hibernate, then wake for a short poll window on an interval.
    Periodic,
    /// Hibernate until the user clicks it. No checks while asleep.
    #[default]
    Manual,
}

impl NotificationPolicy {
    pub fn is_live(self) -> bool {
        self == Self::Live
    }

    pub fn is_periodic(self) -> bool {
        self == Self::Periodic
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Live => "live",
            Self::Periodic => "periodic",
            Self::Manual => "manual",
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct Service {
    pub id: String,
    pub name: String,
    pub url: String,
    #[serde(default)]
    pub ua_preset: UaPreset,
    #[serde(default)]
    pub custom_user_agent: String,
    /// Stable WKWebsiteDataStore identifier. Kept per service so cookies and
    /// local storage are isolated, and so logins survive restarts.
    #[serde(default)]
    pub profile_id: String,
    /// Mute excludes a service from the aggregated Dock badge. It is also the
    /// hook for native notification muting in a later stage.
    #[serde(default)]
    pub muted: bool,
    #[serde(default)]
    pub icon_mode: IconMode,
    /// Image URL or original filename, depending on `icon_mode`.
    #[serde(default)]
    pub icon_value: String,
    /// Allow automatic (idle/LRU/background) hibernation.
    #[serde(default = "default_true")]
    pub hibernate_enabled: bool,
    /// Strong pin: never auto-hibernate except under critical memory pressure.
    #[serde(default)]
    pub keep_loaded: bool,
    /// Last successful top-level URL, used when waking.
    #[serde(default)]
    pub last_url: String,
    /// Notification/wake behavior while this service is inactive.
    #[serde(default)]
    pub notification_policy: NotificationPolicy,
}

impl Service {
    pub fn webview_label(&self) -> String {
        format!("svc-{}", self.id)
    }

    /// The User-Agent passed to wry, or `None` to leave WKWebView's default.
    pub fn resolved_user_agent(&self) -> Option<String> {
        match self.ua_preset {
            UaPreset::Default => None,
            UaPreset::Safari => Some(UA_SAFARI.to_string()),
            UaPreset::Chrome => Some(UA_CHROME.to_string()),
            UaPreset::Custom => {
                let agent = sanitize_user_agent(&self.custom_user_agent);
                if agent.is_empty() {
                    None
                } else {
                    Some(agent)
                }
            }
        }
    }

    /// 16-byte profile identifier for WKWebsiteDataStore on macOS 14+.
    pub fn profile_identifier(&self) -> Option<[u8; 16]> {
        Uuid::parse_str(&self.profile_id)
            .ok()
            .map(|uuid| *uuid.as_bytes())
    }

    /// Prefer the last successful URL, but only if it is a safe web URL.
    pub fn wake_url(&self) -> &str {
        if let Ok(parsed) = Url::parse(&self.last_url) {
            if matches!(parsed.scheme(), "http" | "https")
                && parsed.host_str().map(str::is_empty) == Some(false)
            {
                return self.last_url.as_str();
            }
        }
        self.url.as_str()
    }

    /// Active services are always allowed to run; this only answers whether
    /// background/idle eviction is allowed for an inactive service.
    pub fn can_hibernate(&self, media_playing: bool) -> bool {
        self.hibernate_enabled && !self.keep_loaded && !media_playing
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct UiState {
    pub sidebar_width: f64,
    pub sidebar_collapsed: bool,
}

impl Default for UiState {
    fn default() -> Self {
        Self {
            sidebar_width: 260.0,
            sidebar_collapsed: false,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct Settings {
    /// Hibernate services that have not been active for `idle_seconds`.
    pub auto_hibernate: bool,
    /// Idle timeout in seconds. Presets: 10, 30, 60, 300, 600, 1800, 3600.
    pub idle_seconds: u64,
    /// Migration shim for the Stage 2 key. Never serialized after normalize.
    #[serde(
        default,
        rename = "idleMinutes",
        skip_serializing_if = "Option::is_none"
    )]
    pub idle_minutes_legacy: Option<u32>,
    /// Mark non-active services asleep at launch (they are not preloaded).
    pub hibernate_on_startup: bool,
    /// Unload services after the app has been in the background.
    pub suspend_in_background: bool,
    /// Aggregate unread counts onto the macOS Dock icon.
    pub show_dock_badge: bool,
    /// Maximum inactive webviews kept alongside the active one.
    pub max_loaded_inactive: u32,
    pub memory_guard_enabled: bool,
    /// Allow the memory guard to hibernate the active service at <4% free.
    pub hibernate_active_under_pressure: bool,
    /// Periodic policy: how often a sleeping service is checked.
    pub periodic_interval_seconds: u64,
    /// Periodic policy: how long the temporary poll view stays alive.
    pub periodic_window_seconds: u64,
    /// Random-ish per-service staggering for periodic checks.
    pub periodic_jitter_seconds: u64,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            auto_hibernate: true,
            idle_seconds: 1800,
            idle_minutes_legacy: None,
            hibernate_on_startup: true,
            suspend_in_background: false,
            show_dock_badge: true,
            max_loaded_inactive: 2,
            memory_guard_enabled: true,
            hibernate_active_under_pressure: false,
            periodic_interval_seconds: 600,
            periodic_window_seconds: 45,
            periodic_jitter_seconds: 120,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase", default)]
pub struct Config {
    pub version: u32,
    pub services: Vec<Service>,
    pub active_service_id: Option<String>,
    pub ui: UiState,
    pub settings: Settings,
}

impl Default for Config {
    fn default() -> Self {
        Self {
            version: CONFIG_VERSION,
            services: Vec::new(),
            active_service_id: None,
            ui: UiState::default(),
            settings: Settings::default(),
        }
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServiceInput {
    pub id: Option<String>,
    pub name: String,
    pub url: String,
    #[serde(default)]
    pub ua_preset: UaPreset,
    #[serde(default)]
    pub custom_user_agent: String,
    #[serde(default = "default_true")]
    pub hibernate_enabled: bool,
    #[serde(default)]
    pub keep_loaded: bool,
    #[serde(default)]
    pub notification_policy: NotificationPolicy,
}

pub struct ConfigStore {
    path: PathBuf,
    config: Config,
}

impl ConfigStore {
    /// Loads `config.json` from `dir`, creating it when missing. A malformed
    /// file is moved aside rather than crashing the app.
    pub fn load(dir: PathBuf) -> io::Result<Self> {
        fs::create_dir_all(&dir)?;
        let path = dir.join("config.json");

        let mut config = match fs::read_to_string(&path) {
            Ok(raw) => match serde_json::from_str::<Config>(&raw) {
                Ok(config) => config,
                Err(error) => {
                    eprintln!("webdeck: could not parse config.json: {error}");
                    let backup =
                        path.with_file_name(format!("config.corrupt-{}.json", unix_secs()));
                    let _ = fs::rename(&path, backup);
                    Config::default()
                }
            },
            Err(error) if error.kind() == io::ErrorKind::NotFound => Config::default(),
            Err(error) => return Err(error),
        };

        normalize(&mut config);

        let store = Self { path, config };
        // Persist the normalized form (and create the file on first run).
        store.save()?;
        Ok(store)
    }

    pub fn config(&self) -> &Config {
        &self.config
    }

    pub fn config_mut(&mut self) -> &mut Config {
        &mut self.config
    }

    pub fn save(&self) -> io::Result<()> {
        let json = serde_json::to_vec_pretty(&self.config)
            .map_err(|error| io::Error::other(error.to_string()))?;
        let tmp = self.path.with_extension("json.tmp");
        fs::write(&tmp, json)?;
        fs::rename(&tmp, &self.path)?;
        Ok(())
    }
}

/// Validates and normalizes a service submitted from the UI.
pub fn validate_service(
    input: &ServiceInput,
    existing: Option<&Service>,
) -> Result<Service, String> {
    let name = input.name.trim();
    if name.is_empty() {
        return Err("Give the service a name.".into());
    }
    if name.chars().count() > MAX_NAME_CHARS {
        return Err(format!("Names are limited to {MAX_NAME_CHARS} characters."));
    }

    let url = normalize_url(&input.url)?;
    let custom_user_agent = sanitize_user_agent(&input.custom_user_agent);

    let last_url = existing
        .filter(|old| old.url == url)
        .map(|old| old.last_url.clone())
        .unwrap_or_default();

    if input.ua_preset == UaPreset::Custom && custom_user_agent.is_empty() {
        return Err("Paste a custom User-Agent or pick a preset.".into());
    }
    if custom_user_agent.chars().count() > MAX_UA_CHARS {
        return Err(format!(
            "User-Agent strings are limited to {MAX_UA_CHARS} characters."
        ));
    }

    let profile_id = existing
        .map(|service| service.profile_id.clone())
        .filter(|profile| Uuid::parse_str(profile).is_ok())
        .unwrap_or_else(|| Uuid::new_v4().to_string());

    Ok(Service {
        id: existing
            .map(|service| service.id.clone())
            .unwrap_or_else(|| Uuid::new_v4().to_string()),
        name: name.to_string(),
        url,
        ua_preset: input.ua_preset,
        custom_user_agent,
        profile_id,
        muted: existing.map(|service| service.muted).unwrap_or(false),
        icon_mode: existing
            .map(|service| service.icon_mode)
            .unwrap_or_default(),
        icon_value: existing
            .map(|service| service.icon_value.clone())
            .unwrap_or_default(),
        hibernate_enabled: input.hibernate_enabled,
        keep_loaded: input.keep_loaded,
        last_url,
        notification_policy: input.notification_policy,
    })
}

pub fn normalize_url(raw: &str) -> Result<String, String> {
    let raw = raw.trim();
    if raw.is_empty() {
        return Err("Enter the service URL.".into());
    }
    if raw.chars().count() > MAX_URL_CHARS {
        return Err("That URL is too long.".into());
    }

    let candidate = if raw.contains("://") {
        raw.to_string()
    } else {
        format!("https://{raw}")
    };

    let parsed = Url::parse(&candidate)
        .map_err(|_| "That doesn't look like a valid URL. Try https://example.com.".to_string())?;

    match parsed.scheme() {
        "http" | "https" => {}
        _ => return Err("Only http:// and https:// URLs are supported.".into()),
    }

    if parsed.host_str().map(str::is_empty).unwrap_or(true) {
        return Err("That URL is missing a host.".into());
    }

    Ok(parsed.to_string())
}

pub fn sanitize_user_agent(raw: &str) -> String {
    raw.chars()
        .filter(|character| !character.is_control())
        .collect::<String>()
        .trim()
        .to_string()
}

fn normalize(config: &mut Config) {
    config.version = CONFIG_VERSION;

    if !config.ui.sidebar_width.is_finite() {
        config.ui.sidebar_width = 260.0;
    }
    config.ui.sidebar_width = config.ui.sidebar_width.clamp(200.0, 360.0);

    if let Some(minutes) = config.settings.idle_minutes_legacy.take() {
        if config.settings.idle_seconds == Settings::default().idle_seconds {
            config.settings.idle_seconds = (minutes as u64).saturating_mul(60);
        }
    }
    config.settings.idle_seconds = config.settings.idle_seconds.clamp(10, 3600);
    config.settings.max_loaded_inactive = config.settings.max_loaded_inactive.min(8);
    config.settings.periodic_interval_seconds =
        config.settings.periodic_interval_seconds.clamp(60, 3600);
    config.settings.periodic_window_seconds =
        config.settings.periodic_window_seconds.clamp(10, 120);
    config.settings.periodic_jitter_seconds = config.settings.periodic_jitter_seconds.min(600);

    let mut seen = HashSet::new();
    for service in &mut config.services {
        if Uuid::parse_str(&service.id).is_err() || !seen.insert(service.id.clone()) {
            service.id = Uuid::new_v4().to_string();
            seen.insert(service.id.clone());
        }

        if Uuid::parse_str(&service.profile_id).is_err() {
            service.profile_id = Uuid::new_v4().to_string();
        }

        service.name = service.name.trim().to_string();
        if service.name.is_empty() {
            service.name = "Service".to_string();
        }
        if service.name.chars().count() > MAX_NAME_CHARS {
            service.name = service.name.chars().take(MAX_NAME_CHARS).collect();
        }

        service.url = service.url.trim().to_string();
        if service.url.is_empty() {
            // Leave it empty; activation will surface a clear error rather
            // than silently guessing a URL.
            service.url.clear();
        }

        service.custom_user_agent = sanitize_user_agent(&service.custom_user_agent);
        service.icon_value = service.icon_value.trim().to_string();
        if service.icon_mode == IconMode::Url && service.icon_value.is_empty() {
            service.icon_mode = IconMode::Auto;
        }
        service.last_url = service.last_url.trim().to_string();
        if let Ok(parsed) = Url::parse(&service.last_url) {
            if !matches!(parsed.scheme(), "http" | "https")
                || parsed.host_str().map(str::is_empty).unwrap_or(true)
            {
                service.last_url.clear();
            }
        } else {
            service.last_url.clear();
        }
    }

    let active_exists = config
        .active_service_id
        .as_ref()
        .is_some_and(|id| config.services.iter().any(|service| &service.id == id));

    if !active_exists {
        config.active_service_id = config.services.first().map(|service| service.id.clone());
    }
}

fn unix_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_secs())
        .unwrap_or(0)
}
