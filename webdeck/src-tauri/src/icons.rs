use crate::config::{IconMode, Service, UA_CHROME};
use crate::{commands, AppState, MAIN_WEBVIEW};
use base64::{engine::general_purpose::STANDARD, Engine as _};
use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};
use url::Url;

const MAX_ICON_BYTES: usize = 4 * 1024 * 1024;

/// Icons live under `<app data>/icons/<service-id>.<ext>`. The shell receives
/// them as data URLs in snapshots, so no asset protocol/CSP changes are needed.
pub struct IconManager {
    dir: PathBuf,
    in_flight: Mutex<HashSet<String>>,
}

impl IconManager {
    pub fn new(app: &AppHandle) -> Result<Self, String> {
        let dir = app
            .path()
            .app_data_dir()
            .map_err(|error| format!("Could not locate the app data directory: {error}"))?
            .join("icons");
        fs::create_dir_all(&dir)
            .map_err(|error| format!("Could not create the icon cache: {error}"))?;
        Ok(Self {
            dir,
            in_flight: Mutex::new(HashSet::new()),
        })
    }

    pub fn snapshot(&self, services: &[Service]) -> HashMap<String, String> {
        services
            .iter()
            .filter_map(|service| {
                self.data_url(&service.id)
                    .map(|url| (service.id.clone(), url))
            })
            .collect()
    }

    pub fn data_url(&self, id: &str) -> Option<String> {
        let path = find_icon_file(&self.dir, id)?;
        let mime = mime_for_path(&path)?;
        let bytes = fs::read(&path).ok()?;
        if bytes.is_empty() {
            return None;
        }
        Some(format!("data:{mime};base64,{}", STANDARD.encode(bytes)))
    }

    pub fn cached(&self, id: &str) -> bool {
        find_icon_file(&self.dir, id).is_some()
    }

    pub fn remove_cache(&self, id: &str) {
        remove_existing(&self.dir, id);
    }

    /// Fetch/copy an icon in the background. `notify_errors` is true for
    /// explicit user actions, false for silent startup favicon discovery.
    pub fn schedule(&self, app: &AppHandle, service: Service, notify_errors: bool) {
        if service.icon_mode == IconMode::File {
            return;
        }

        let id = service.id.clone();
        if !self.in_flight.lock().unwrap().insert(id.clone()) {
            return;
        }

        let app = app.clone();
        let dir = self.dir.clone();
        std::thread::spawn(move || {
            let result = fetch_for(&dir, &service);
            let state = app.state::<AppState>();
            state.icons.finish(&id);

            match result {
                Ok(()) => {
                    let snapshot = commands::snapshot(&state, None);
                    let _ = app.emit_to(MAIN_WEBVIEW, "state-changed", snapshot);
                }
                Err(error) => {
                    eprintln!("webdeck: icon fetch failed for {}: {error}", service.name);
                    if notify_errors {
                        let _ = app.emit_to(MAIN_WEBVIEW, "icon-error", error);
                    }
                }
            }
        });
    }

    pub fn apply_local_bytes(&self, id: &str, bytes: &[u8], filename: &str) -> Result<(), String> {
        if bytes.len() > MAX_ICON_BYTES {
            return Err("That icon is larger than 4 MB.".into());
        }

        let ext = Path::new(filename)
            .extension()
            .and_then(|ext| ext.to_str())
            .unwrap_or("")
            .to_lowercase();

        let allowed = matches!(ext.as_str(), "png" | "svg" | "icns");
        if !allowed {
            return Err("Choose a PNG, SVG, or ICNS file.".into());
        }

        let format = detect_format(bytes, "")
            .ok_or_else(|| "That file does not look like a supported image.".to_string())?;

        match (ext.as_str(), format) {
            ("png", ImageFormat::Png) | ("svg", ImageFormat::Svg) | ("icns", ImageFormat::Icns) => {
            }
            _ => return Err("The file contents do not match its extension.".into()),
        }

        write_icon(&self.dir, id, bytes, format)
    }

    fn finish(&self, id: &str) {
        self.in_flight.lock().unwrap().remove(id);
    }
}

/// Called once at startup for services whose icon cache is missing.
pub fn spawn_startup_fetch(app: AppHandle) {
    let services = {
        let state = app.state::<AppState>();
        let store = state.store.lock().unwrap();
        store.config().services.clone()
    };

    for service in services {
        if service.icon_mode == IconMode::File {
            continue;
        }
        let state = app.state::<AppState>();
        if !state.icons.cached(&service.id) {
            state.icons.schedule(&app, service, false);
        }
    }
}

/// Keeps auto icons in sync when a service URL changes and fills a missing
/// custom-URL icon.
pub fn refresh_after_save(app: &AppHandle, service: &Service, url_changed: bool) {
    if service.icon_mode == IconMode::File {
        return;
    }

    let state = app.state::<AppState>();
    if url_changed && service.icon_mode == IconMode::Auto {
        state.icons.remove_cache(&service.id);
    }

    let needs_fetch =
        !state.icons.cached(&service.id) || (url_changed && service.icon_mode == IconMode::Auto);
    if needs_fetch {
        state.icons.schedule(app, service.clone(), false);
    }
}

fn fetch_for(dir: &Path, service: &Service) -> Result<(), String> {
    match service.icon_mode {
        IconMode::File => Err("Local icons are applied from a selected file.".into()),
        IconMode::Url => {
            if service.icon_value.trim().is_empty() {
                return Err("The custom icon URL is empty.".into());
            }
            let (bytes, content_type) = download(service.icon_value.trim())?;
            let format = detect_format(&bytes, &content_type)
                .ok_or_else(|| "The custom icon URL did not return an image.".to_string())?;
            write_icon(dir, &service.id, &bytes, format)
        }
        IconMode::Auto => {
            let candidates = auto_candidates(&service.url)?;
            let mut last_error = "No favicon was found.".to_string();
            for url in candidates {
                match download(&url) {
                    Ok((bytes, content_type)) => {
                        if let Some(format) = detect_format(&bytes, &content_type) {
                            return write_icon(dir, &service.id, &bytes, format);
                        }
                        last_error = format!("{url} did not return an image.");
                    }
                    Err(error) => last_error = error,
                }
            }
            Err(last_error)
        }
    }
}

fn auto_candidates(service_url: &str) -> Result<Vec<String>, String> {
    let mut base = Url::parse(service_url).map_err(|_| {
        "The service URL is not valid, so its favicon cannot be fetched.".to_string()
    })?;
    base.set_path("/");
    base.set_query(None);
    base.set_fragment(None);

    let mut candidates = Vec::new();
    for path in [
        "favicon.ico",
        "apple-touch-icon.png",
        "favicon.png",
        "favicon.svg",
    ] {
        if let Ok(url) = base.join(path) {
            candidates.push(url.to_string());
        }
    }
    Ok(candidates)
}

fn download(url: &str) -> Result<(Vec<u8>, String), String> {
    let client = reqwest::blocking::Client::builder()
        .timeout(Duration::from_secs(10))
        .user_agent(UA_CHROME)
        .build()
        .map_err(|error| format!("Could not start the icon downloader: {error}"))?;

    let response = client
        .get(url)
        .send()
        .map_err(|error| format!("Could not download {url}: {error}"))?;

    if !response.status().is_success() {
        return Err(format!("{url} returned HTTP {}.", response.status()));
    }

    let content_type = response
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok())
        .unwrap_or("")
        .to_lowercase();

    let bytes = response
        .bytes()
        .map_err(|error| format!("Could not read {url}: {error}"))?
        .to_vec();

    if bytes.is_empty() {
        return Err(format!("{url} returned an empty file."));
    }
    if bytes.len() > MAX_ICON_BYTES {
        return Err(format!("{url} returned an icon larger than 4 MB."));
    }

    Ok((bytes, content_type))
}

#[derive(Clone, Copy)]
enum ImageFormat {
    Png,
    Svg,
    Jpeg,
    Gif,
    Webp,
    Ico,
    Icns,
}

impl ImageFormat {
    fn ext(self) -> &'static str {
        match self {
            Self::Png => "png",
            Self::Svg => "svg",
            Self::Jpeg => "jpg",
            Self::Gif => "gif",
            Self::Webp => "webp",
            Self::Ico => "ico",
            Self::Icns => "icns",
        }
    }
}

fn detect_format(bytes: &[u8], content_type: &str) -> Option<ImageFormat> {
    let content_type = content_type
        .split(';')
        .next()
        .unwrap_or("")
        .trim()
        .to_lowercase();

    if bytes.starts_with(&[0x89, b'P', b'N', b'G', 0x0d, 0x0a, 0x1a, 0x0a]) {
        return Some(ImageFormat::Png);
    }
    if bytes.starts_with(&[0xff, 0xd8, 0xff]) {
        return Some(ImageFormat::Jpeg);
    }
    if bytes.starts_with(b"GIF87a") || bytes.starts_with(b"GIF89a") {
        return Some(ImageFormat::Gif);
    }
    if bytes.len() > 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return Some(ImageFormat::Webp);
    }
    if bytes.starts_with(&[0x00, 0x00, 0x01, 0x00]) {
        return Some(ImageFormat::Ico);
    }
    if bytes.starts_with(b"icns") {
        return Some(ImageFormat::Icns);
    }

    let head = String::from_utf8_lossy(&bytes[..bytes.len().min(1024)]).to_lowercase();
    if head.contains("<svg") {
        return Some(ImageFormat::Svg);
    }

    match content_type.as_str() {
        "image/png" => Some(ImageFormat::Png),
        "image/svg+xml" => Some(ImageFormat::Svg),
        "image/jpeg" => Some(ImageFormat::Jpeg),
        "image/gif" => Some(ImageFormat::Gif),
        "image/webp" => Some(ImageFormat::Webp),
        "image/x-icon" | "image/vnd.microsoft.icon" => Some(ImageFormat::Ico),
        "image/icns" | "image/x-icns" => Some(ImageFormat::Icns),
        _ => None,
    }
}

fn write_icon(dir: &Path, id: &str, bytes: &[u8], format: ImageFormat) -> Result<(), String> {
    remove_existing(dir, id);

    match format {
        ImageFormat::Ico => {
            // Prefer PNG (Safari renders it everywhere); keep the ICO if sips
            // cannot decode it.
            let ico_path = dir.join(format!("{id}.ico"));
            fs::write(&ico_path, bytes)
                .map_err(|error| format!("Could not cache the ICO: {error}"))?;
            let png_path = dir.join(format!("{id}.png"));
            if convert_with_sips(&ico_path, &png_path).is_ok() {
                let _ = fs::remove_file(&ico_path);
            }
            Ok(())
        }
        ImageFormat::Icns => {
            let icns_path = dir.join(format!("{id}.icns"));
            fs::write(&icns_path, bytes)
                .map_err(|error| format!("Could not cache the ICNS: {error}"))?;
            let png_path = dir.join(format!("{id}.png"));
            let converted = convert_with_sips(&icns_path, &png_path);
            let _ = fs::remove_file(&icns_path);
            converted.map_err(|_| "Could not convert that ICNS file.".to_string())
        }
        other => {
            let path = dir.join(format!("{id}.{}", other.ext()));
            fs::write(path, bytes).map_err(|error| format!("Could not cache the icon: {error}"))
        }
    }
}

fn convert_with_sips(input: &Path, output: &Path) -> Result<(), String> {
    let status = std::process::Command::new("sips")
        .args(["-s", "format", "png"])
        .arg(input)
        .arg("--out")
        .arg(output)
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null())
        .status()
        .map_err(|error| format!("Could not run sips: {error}"))?;

    if status.success() && output.is_file() {
        Ok(())
    } else {
        let _ = fs::remove_file(output);
        Err("sips could not convert the image.".into())
    }
}

fn remove_existing(dir: &Path, id: &str) {
    if let Ok(entries) = fs::read_dir(dir) {
        for entry in entries.flatten() {
            let path = entry.path();
            if path.file_stem().and_then(|stem| stem.to_str()) == Some(id) {
                let _ = fs::remove_file(path);
            }
        }
    }
}

fn find_icon_file(dir: &Path, id: &str) -> Option<PathBuf> {
    let entries = fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if path.file_stem().and_then(|stem| stem.to_str()) == Some(id) && path.is_file() {
            return Some(path);
        }
    }
    None
}

fn mime_for_path(path: &Path) -> Option<&'static str> {
    match path
        .extension()
        .and_then(|ext| ext.to_str())
        .unwrap_or("")
        .to_lowercase()
        .as_str()
    {
        "png" => Some("image/png"),
        "svg" => Some("image/svg+xml"),
        "jpg" | "jpeg" => Some("image/jpeg"),
        "gif" => Some("image/gif"),
        "webp" => Some("image/webp"),
        "ico" => Some("image/x-icon"),
        _ => None,
    }
}
