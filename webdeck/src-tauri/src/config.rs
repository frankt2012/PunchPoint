use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::fs;
use std::io;
use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};
use url::Url;
use uuid::Uuid;

pub const CONFIG_VERSION: u32 = 1;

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
pub struct Config {
    pub version: u32,
    pub services: Vec<Service>,
    pub active_service_id: Option<String>,
    pub ui: UiState,
}

impl Default for Config {
    fn default() -> Self {
        Self {
            version: CONFIG_VERSION,
            services: Vec::new(),
            active_service_id: None,
            ui: UiState::default(),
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
