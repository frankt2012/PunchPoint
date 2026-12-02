import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import type {
  Bounds,
  GovernorStatus,
  IconMode,
  NotificationPolicy,
  Service,
  ServiceInput,
  ServiceUrlEvent,
  Settings,
  Snapshot,
  UaPreset,
  UnreadPayload,
} from "./types";

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

const $ = <T extends HTMLElement = HTMLElement>(selector: string): T => {
  const el = document.querySelector<T>(selector);
  if (!el) throw new Error(`Missing element: ${selector}`);
  return el;
};

const byId = <T extends HTMLElement = HTMLElement>(id: string): T => {
  const el = document.getElementById(id);
  if (!el) throw new Error(`Missing element: #${id}`);
  return el as T;
};

const nextFrame = (): Promise<void> =>
  new Promise((resolve) => requestAnimationFrame(() => resolve()));

const esc = (value: string): string =>
  value.replace(
    /[&<>"']/g,
    (char) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[char] ??
      char,
  );

const hostOf = (url: string): string => {
  try {
    return new URL(url).host.replace(/^www\./, "");
  } catch {
    return url;
  }
};

const initialOf = (name: string): string =>
  Array.from(name.trim())[0]?.toUpperCase() ?? "?";

const hueOf = (seed: string): number => {
  let hash = 0;
  for (const char of seed) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  return hash % 360;
};

const errorMessage = (error: unknown): string => {
  if (typeof error === "string") return error;
  if (error instanceof Error) return error.message;
  return String(error);
};

/* -------------------------------------------------------------------------- */
/* Icons and templates                                                        */
/* -------------------------------------------------------------------------- */

const ICONS = {
  edit: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4Z"/></svg>`,
  trash: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"><path d="M3 6h18"/><path d="M8 6V4h8v2"/><path d="M19 6l-1 14H6L5 6"/><path d="M10 11v6M14 11v6"/></svg>`,
  sleep: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.4 14.4A8 8 0 0 1 9.6 3.6 8 8 0 1 0 20.4 14.4Z"/></svg>`,
  wake: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 2v3M12 19v3M4.2 4.2l2.1 2.1M17.7 17.7l2.1 2.1M2 12h3M19 12h3M4.2 19.8l2.1-2.1M17.7 6.3l2.1-2.1"/><circle cx="12" cy="12" r="4"/></svg>`,
  muted: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M11 5 6 9H3v6h3l5 4V5Z"/><path d="m16 9 5 6M21 9l-5 6"/></svg>`,
};

interface Template {
  name: string;
  url: string;
  uaPreset: UaPreset;
}

const TEMPLATES: Template[] = [
  { name: "WhatsApp Web", url: "https://web.whatsapp.com/", uaPreset: "chrome" },
  { name: "Google Messages", url: "https://messages.google.com/web/", uaPreset: "chrome" },
  { name: "Telegram", url: "https://web.telegram.org/a/", uaPreset: "chrome" },
  { name: "Slack", url: "https://app.slack.com/client", uaPreset: "chrome" },
  { name: "Discord", url: "https://discord.com/app", uaPreset: "chrome" },
  { name: "Gmail", url: "https://mail.google.com/", uaPreset: "safari" },
];

/* -------------------------------------------------------------------------- */
/* State                                                                      */
/* -------------------------------------------------------------------------- */

let state: Snapshot = {
  services: [],
  ui: { sidebarWidth: 260, sidebarCollapsed: false },
  settings: {
    autoHibernate: true,
    idleSeconds: 1800,
    hibernateOnStartup: true,
    suspendInBackground: false,
    showDockBadge: true,
    maxLoadedInactive: 2,
    memoryGuardEnabled: true,
    hibernateActiveUnderPressure: false,
    periodicIntervalSeconds: 600,
    periodicWindowSeconds: 45,
    periodicJitterSeconds: 120,
  },
  activeServiceId: null,
  activeUrl: null,
  sleepingServiceIds: [],
  loadedServiceIds: [],
  unread: {},
  icons: {},
  error: null,
};

let editingId: string | null = null;
let pendingDeleteId: string | null = null;
let pendingGoogleFixId: string | null = null;
let menuServiceId: string | null = null;
let iconServiceId: string | null = null;
let selectedIconMode: IconMode = "auto";
let pendingIconFile: { base64: string; name: string; preview: string } | null = null;
let memoryPollTimer: number | undefined;
let booted = false;
let lastBoundsKey = "";
let boundsFrame = 0;
let loadingId: string | null = null;
let loadingTimer: number | undefined;
let copiedTimer: number | undefined;
let dragId: string | null = null;
let dropTargetId: string | null = null;
let dropAfter = false;

/* -------------------------------------------------------------------------- */
/* DOM references                                                             */
/* -------------------------------------------------------------------------- */

const app = byId("app");
const topbar = $(".topbar");
const content = byId("content");
const serviceList = byId("service-list");
const serviceDialog = byId<HTMLDialogElement>("service-dialog");
const serviceForm = byId<HTMLFormElement>("service-form");
const serviceDialogTitle = byId("service-dialog-title");
const serviceDialogSubtitle = byId("service-dialog-subtitle");
const serviceName = byId<HTMLInputElement>("service-name");
const serviceUrl = byId<HTMLInputElement>("service-url");
const googleHelp = byId("google-help");
const googleUseSafari = byId<HTMLButtonElement>("google-use-safari");
const serviceHibernate = byId<HTMLInputElement>("service-hibernate");
const serviceKeepLoaded = byId<HTMLInputElement>("service-keep-loaded");
const servicePolicy = byId<HTMLSelectElement>("service-policy");
const servicePolicyHelp = byId("service-policy-help");
const serviceLastUrl = byId("service-last-url");
const customUaWrap = byId("custom-ua-wrap");
const customUa = byId<HTMLTextAreaElement>("custom-ua");
const templateWrap = byId("template-wrap");
const templateList = byId("template-list");
const emptyTemplates = byId("empty-templates");
const formError = byId("form-error");
const serviceSave = byId<HTMLButtonElement>("service-save");
const confirmDialog = byId<HTMLDialogElement>("confirm-dialog");
const confirmText = byId("confirm-text");
const confirmRemove = byId<HTMLButtonElement>("confirm-remove");
const errorDialog = byId<HTMLDialogElement>("error-dialog");
const errorTitle = byId("error-title");
const errorSubtitle = byId("error-subtitle");
const errorText = byId("error-text");
const noticeExternal = byId<HTMLButtonElement>("notice-external");
const noticeFix = byId<HTMLButtonElement>("notice-fix");
const urlPill = byId<HTMLButtonElement>("url-pill");
const urlText = byId("url-text");
const copyButton = byId<HTMLButtonElement>("copy-url");
const bootOverlay = byId("boot");

const sleepingState = byId("sleeping-state");
const sleepingTitle = byId("sleeping-title");
const sleepingText = byId("sleeping-text");
const wakeActive = byId<HTMLButtonElement>("wake-active");

const serviceMenu = byId("service-menu");
const menuSleepLabel = byId("menu-sleep-label");
const menuMuteLabel = byId("menu-mute-label");

const openSettings = byId<HTMLButtonElement>("open-settings");
const openMemory = byId<HTMLButtonElement>("open-memory");
const settingsDialog = byId<HTMLDialogElement>("settings-dialog");
const settingsForm = byId<HTMLFormElement>("settings-form");
const settingAutoHibernate = byId<HTMLInputElement>("setting-auto-hibernate");
const settingIdleSeconds = byId<HTMLSelectElement>("setting-idle-seconds");
const settingHibernateStartup = byId<HTMLInputElement>("setting-hibernate-startup");
const settingMaxLoaded = byId<HTMLInputElement>("setting-max-loaded");
const settingMemoryGuard = byId<HTMLInputElement>("setting-memory-guard");
const settingActivePressure = byId<HTMLInputElement>("setting-active-pressure");
const settingSuspendBackground = byId<HTMLInputElement>("setting-suspend-background");
const settingPeriodicMinutes = byId<HTMLInputElement>("setting-periodic-minutes");
const settingPeriodicWindow = byId<HTMLInputElement>("setting-periodic-window");
const settingDockBadge = byId<HTMLInputElement>("setting-dock-badge");
const settingsSave = byId<HTMLButtonElement>("settings-save");
const hibernateInactiveButton = byId<HTMLButtonElement>("hibernate-inactive-now");
const hibernateStatus = byId("hibernate-status");

const iconDialog = byId<HTMLDialogElement>("icon-dialog");
const iconForm = byId<HTMLFormElement>("icon-form");
const iconPreview = byId("icon-preview");
const iconServiceName = byId("icon-service-name");
const iconModeLabel = byId("icon-mode-label");
const iconModeGrid = byId("icon-mode-grid");
const iconUrlWrap = byId("icon-url-wrap");
const iconUrl = byId<HTMLInputElement>("icon-url");
const iconFileWrap = byId("icon-file-wrap");
const iconFileInput = byId<HTMLInputElement>("icon-file");
const iconFileButton = byId<HTMLButtonElement>("icon-file-button");
const iconFileName = byId("icon-file-name");
const iconError = byId("icon-error");
const iconSave = byId<HTMLButtonElement>("icon-save");

const memoryDialog = byId<HTMLDialogElement>("memory-dialog");
const memoryAvailable = byId("memory-available");
const memoryAvailableDetail = byId("memory-available-detail");
const memoryLevel = byId("memory-level");
const memoryLevelDetail = byId("memory-level-detail");
const memoryLoaded = byId("memory-loaded");
const memorySleeping = byId("memory-sleeping");
const memoryLastAction = byId("memory-last-action");
const memoryList = byId("memory-list");
const memorySleepInactive = byId<HTMLButtonElement>("memory-sleep-inactive");

const DIALOGS = [
  serviceDialog,
  confirmDialog,
  errorDialog,
  settingsDialog,
  iconDialog,
  memoryDialog,
];

/**
 * Google refuses account sign-in from embedded WKWebViews by policy, and a
 * User-Agent override cannot reliably defeat that. We surface it clearly
 * instead of letting users type credentials into a page Google will reject.
 */
const GOOGLE_ACCOUNT_HOSTS = [
  "mail.google.com",
  "drive.google.com",
  "docs.google.com",
  "calendar.google.com",
  "photos.google.com",
  "accounts.google.com",
  "myaccount.google.com",
];

const googleNoticeShown = new Set<string>();

/* -------------------------------------------------------------------------- */
/* Rendering                                                                  */
/* -------------------------------------------------------------------------- */

function syncSidebarWidth(): void {
  const width = state.ui.sidebarCollapsed ? 0 : state.ui.sidebarWidth;
  app.classList.toggle("sidebar-collapsed", state.ui.sidebarCollapsed);
  app.style.setProperty("--sidebar-w", `${width}px`);
}

function isSleeping(id: string | null | undefined): boolean {
  return Boolean(id) && state.sleepingServiceIds.includes(id as string);
}

function isLoaded(id: string | null | undefined): boolean {
  return Boolean(id) && state.loadedServiceIds.includes(id as string);
}

function unreadBadgeMarkup(serviceId: string): string {
  const unread = state.unread[serviceId];
  if (!unread || (!unread.count && !unread.dot)) return "";
  if (unread.count > 0) {
    const label = unread.count > 99 ? "99+" : String(unread.count);
    return `<span class="unread-badge" title="${label} unread">${label}</span>`;
  }
  return `<span class="unread-badge dot" title="Unread activity"></span>`;
}

function renderSidebar(): void {
  const focusedId = (
    document.activeElement as HTMLElement | null
  )?.closest<HTMLElement>(".service-item")?.dataset.id;
  const scrollTop = serviceList.scrollTop;

  serviceList.innerHTML = state.services
    .map((service, index) => {
      const active = service.id === state.activeServiceId;
      const sleeping = isSleeping(service.id);
      const loaded = isLoaded(service.id);
      const icon = state.icons[service.id];
      const iconMarkup = icon
        ? `<img src="${esc(icon)}" alt="" draggable="false" />`
        : esc(initialOf(service.name));
      const muted = service.muted
        ? `<span class="muted-flag" title="Muted">${ICONS.muted}</span>`
        : "";
      const sleepAction = sleeping
        ? `<button class="mini-btn" type="button" data-action="wake" data-id="${esc(service.id)}" title="Wake ${esc(service.name)}" aria-label="Wake ${esc(service.name)}">${ICONS.wake}</button>`
        : loaded
          ? `<button class="mini-btn" type="button" data-action="sleep" data-id="${esc(service.id)}" title="Hibernate ${esc(service.name)}" aria-label="Hibernate ${esc(service.name)}">${ICONS.sleep}</button>`
          : "";
      const title = sleeping
        ? "Sleeping — click to wake"
        : "Drag to reorder · right-click for more";

      return `
        <div
          class="service-item${active ? " active" : ""}${sleeping ? " sleeping" : ""}"
          role="listitem"
          tabindex="0"
          draggable="true"
          data-id="${esc(service.id)}"
          title="${title}"
        >
          <span class="service-icon-wrap">
            <span class="service-icon${icon ? " has-icon" : ""}" style="--h:${hueOf(service.id)}">${iconMarkup}</span>
            ${unreadBadgeMarkup(service.id)}
          </span>
          <span class="service-meta">
            <span class="service-name-row">
              <span class="service-name">${esc(service.name)}</span>
              ${muted}
            </span>
            <span class="service-host">${sleeping ? "Sleeping — click to wake" : esc(hostOf(service.url))}</span>
          </span>
          <span class="service-tail">
            <span class="idx">${index < 9 ? `⌘${index + 1}` : ""}</span>
            <span class="row-actions">
              ${sleepAction}
              <button class="mini-btn" type="button" data-action="edit" data-id="${esc(service.id)}" title="Edit ${esc(service.name)}" aria-label="Edit ${esc(service.name)}">${ICONS.edit}</button>
              <button class="mini-btn" type="button" data-action="delete" data-id="${esc(service.id)}" title="Remove ${esc(service.name)}" aria-label="Remove ${esc(service.name)}">${ICONS.trash}</button>
            </span>
          </span>
        </div>`;
    })
    .join("");

  byId("service-count").textContent = String(state.services.length);
  byId("sidebar-empty").classList.toggle("hidden", state.services.length > 0);
  serviceList.scrollTop = scrollTop;

  if (focusedId) {
    requestAnimationFrame(() => {
      serviceList
        .querySelector<HTMLElement>(`.service-item[data-id="${CSS.escape(focusedId)}"]`)
        ?.focus();
    });
  }
}

function renderContentState(): void {
  const active = state.services.find((service) => service.id === state.activeServiceId);
  const sleeping = isSleeping(state.activeServiceId);
  const noServices = state.services.length === 0;

  byId("empty-state").classList.toggle("hidden", !noServices);
  sleepingState.classList.toggle("hidden", !sleeping);

  if (sleeping && active) {
    sleepingTitle.textContent = `${active.name} is sleeping`;
    sleepingText.textContent =
      "WebDeck unloaded this WebKit view to free memory. Wake it to reload the service — its cookies and profile are kept.";
    wakeActive.disabled = false;
  } else {
    wakeActive.disabled = true;
  }
}

function renderTopbar(): void {
  const active = state.services.find((service) => service.id === state.activeServiceId);
  const sleeping = isSleeping(state.activeServiceId);
  const url = state.activeUrl ?? active?.url ?? "";

  urlText.textContent = url || "No service selected";
  urlText.title = url;
  document.title = active ? `${active.name} — WebDeck` : "WebDeck";

  const navDisabled = !active || sleeping;
  for (const selector of [
    "#nav-back",
    "#nav-forward",
    "#nav-reload",
    "#nav-home",
  ]) {
    ($(selector) as HTMLButtonElement).disabled = navDisabled;
  }

  for (const selector of ["#url-pill", "#copy-url", "#open-external"]) {
    ($(selector) as HTMLButtonElement).disabled = !active;
  }

  renderContentState();
  updateLoading();
}

function updateLoading(): void {
  const visible = Boolean(loadingId) && loadingId === state.activeServiceId;
  topbar.classList.toggle("loading", visible);
}

function markLoading(id: string | null): void {
  const changed = loadingId !== id;
  loadingId = id;
  updateLoading();

  // Do not let repeated "load started" events (redirect chains) keep the
  // spinner alive forever; the timer is per loading session, not per event.
  if (!changed) return;
  window.clearTimeout(loadingTimer);
  if (id) {
    loadingTimer = window.setTimeout(() => {
      if (loadingId === id) {
        loadingId = null;
        updateLoading();
      }
    }, 12000);
  }
}

function applySnapshot(snapshot: Snapshot): void {
  state = { ...snapshot, error: null };

  syncSidebarWidth();
  renderSidebar();
  renderTopbar();

  if (menuServiceId && !state.services.some((service) => service.id === menuServiceId)) {
    closeServiceMenu(true);
  }
  if (iconDialog.open) renderIconPreview();

  if (snapshot.error) showError(snapshot.error);
}

/* -------------------------------------------------------------------------- */
/* Bounds + window chrome                                                     */
/* -------------------------------------------------------------------------- */

function currentBounds(): Bounds {
  const rect = content.getBoundingClientRect();
  return {
    x: Math.round(rect.left),
    y: Math.round(rect.top),
    width: Math.max(1, Math.round(rect.width)),
    height: Math.max(1, Math.round(rect.height)),
  };
}

const boundsKey = (bounds: Bounds): string =>
  `${bounds.x},${bounds.y},${bounds.width},${bounds.height}`;

function scheduleBounds(): void {
  if (!booted || boundsFrame) return;

  boundsFrame = requestAnimationFrame(() => {
    boundsFrame = 0;
    const bounds = currentBounds();
    const key = boundsKey(bounds);
    if (key === lastBoundsKey) return;
    lastBoundsKey = key;
    void invoke("set_bounds", { bounds }).catch((error) => {
      console.warn("Could not update webview bounds", error);
    });
  });
}

async function toggleSidebar(): Promise<void> {
  state.ui.sidebarCollapsed = !state.ui.sidebarCollapsed;
  syncSidebarWidth();
  scheduleBounds();

  try {
    await invoke("set_sidebar", {
      width: Math.round(state.ui.sidebarWidth),
      collapsed: state.ui.sidebarCollapsed,
    });
  } catch (error) {
    showError(errorMessage(error));
  }
}

/* -------------------------------------------------------------------------- */
/* Dialogs + webview overlay                                                  */
/* -------------------------------------------------------------------------- */

function syncOverlay(): void {
  const hidden =
    DIALOGS.some((dialog) => dialog.open) ||
    !serviceMenu.classList.contains("hidden");
  void invoke("set_overlay_hidden", { hidden }).catch((error) => {
    console.warn("Could not toggle webview overlay", error);
  });
}

function showError(message: string): void {
  const text = message.trim();
  if (!text) return;
  errorTitle.textContent = "Something went wrong";
  errorSubtitle.textContent = "The rest of WebDeck keeps running.";
  errorText.textContent = text;
  noticeExternal.classList.add("hidden");
  noticeFix.classList.add("hidden");
  if (!errorDialog.open) errorDialog.showModal();
  syncOverlay();
}

function showNotice(
  title: string,
  message: string,
  offerExternal = false,
  offerFix = false,
): void {
  const text = message.trim();
  if (!text) return;
  errorTitle.textContent = title;
  errorSubtitle.textContent = offerFix
    ? "Fix it here, without leaving WebDeck."
    : offerExternal
      ? "This is Google's embedded-browser policy."
      : "A note from WebDeck.";
  errorText.textContent = text;
  noticeExternal.classList.toggle("hidden", !offerExternal);
  noticeFix.classList.toggle("hidden", !offerFix);
  if (!errorDialog.open) errorDialog.showModal();
  syncOverlay();
}

function isGoogleAccountUrl(raw: string): boolean {
  try {
    const candidate = raw.includes("://") ? raw : `https://${raw}`;
    const host = new URL(candidate).hostname.toLowerCase();
    return GOOGLE_ACCOUNT_HOSTS.some(
      (known) => host === known || host.endsWith(`.${known}`),
    );
  } catch {
    return false;
  }
}

function updateGoogleHelp(): void {
  const google = isGoogleAccountUrl(serviceUrl.value);
  googleHelp.classList.toggle("hidden", !google);

  // Default WebKit is guaranteed to fail Google's account check; move it to
  // Safari as soon as we recognize a Google account host. Explicit Chrome or
  // Custom choices are left alone (the warning and one-click fix handle them).
  if (google && selectedPreset() === "default") {
    setPreset("safari");
  }
}

function maybeGoogleAccountNotice(id: string, url: string): void {
  if (googleNoticeShown.has(id)) return;

  const service = state.services.find((item) => item.id === id);
  if (!service) return;
  // Safari (or a custom agent the user deliberately chose) is not the
  // Chrome/Default combination Google rejects.
  if (service.uaPreset === "safari" || service.uaPreset === "custom") return;

  let host = "";
  try {
    host = new URL(url).hostname.toLowerCase();
  } catch {
    return;
  }
  if (host !== "accounts.google.com") return;

  googleNoticeShown.add(id);
  pendingGoogleFixId = id;
  showNotice(
    "Use Safari for Google sign-in",
    "Google rejects the Chrome and Default WKWebView User-Agents for account sign-in — that's the “browser or app may not be secure” page. Safari is accepted by Google's browser check. Switch this service to the Safari macOS preset; its cookies and profile are kept.",
    true,
    true,
  );
}

async function switchActiveServiceToSafari(): Promise<void> {
  const id = pendingGoogleFixId ?? state.activeServiceId;
  const service = state.services.find((item) => item.id === id);
  if (!service) return;

  noticeFix.disabled = true;
  noticeFix.textContent = "Switching…";
  try {
    const input: ServiceInput = {
      id: service.id,
      name: service.name,
      url: service.url,
      uaPreset: "safari",
      customUserAgent: "",
      hibernateEnabled: service.hibernateEnabled,
      keepLoaded: service.keepLoaded,
      notificationPolicy: service.notificationPolicy,
    };
    const snapshot = await invoke<Snapshot>("save_service", { input });
    pendingGoogleFixId = null;
    errorDialog.close();
    applySnapshot(snapshot);
  } catch (error) {
    showError(errorMessage(error));
  } finally {
    noticeFix.disabled = false;
    noticeFix.textContent = "Switch to Safari macOS";
  }
}

function setFormError(message: string | null): void {
  if (!message) {
    formError.textContent = "";
    formError.classList.add("hidden");
    return;
  }
  formError.textContent = message;
  formError.classList.remove("hidden");
}

function selectedPreset(): UaPreset {
  const checked = serviceForm.querySelector<HTMLInputElement>(
    'input[name="uaPreset"]:checked',
  );
  return (checked?.value ?? "default") as UaPreset;
}

function setPreset(preset: UaPreset): void {
  serviceForm
    .querySelectorAll<HTMLInputElement>('input[name="uaPreset"]')
    .forEach((input) => {
      input.checked = input.value === preset;
    });
  toggleCustomUa();
}

function toggleCustomUa(): void {
  customUaWrap.classList.toggle("hidden", selectedPreset() !== "custom");
}

const POLICY_HELP: Record<NotificationPolicy, string> = {
  manual:
    "Sleeps when inactive and checks nothing until you open it. Badges freeze while asleep.",
  periodic:
    "Sleeps, then wakes briefly on a staggered interval to refresh badges/notifications. Notifications are delayed by up to the interval.",
  live:
    "Keeps WebKit running while hidden so the page can receive WebSocket messages and update badges. Uses the most memory; pin it if it should never idle-hibernate.",
};

function selectedNotificationPolicy(): NotificationPolicy {
  return (servicePolicy.value || "manual") as NotificationPolicy;
}

function updatePolicyHelp(): void {
  const policy = selectedNotificationPolicy();
  const notes = [POLICY_HELP[policy]];
  if (serviceKeepLoaded.checked) {
    notes.push("Pinned: never auto-hibernates except under critical memory pressure.");
  }
  if (!serviceHibernate.checked) {
    notes.push("Automatic hibernation is off for this service.");
  }
  servicePolicyHelp.textContent = notes.join(" ");
}

function openServiceDialog(service?: Service, template?: Template): void {
  editingId = service?.id ?? null;
  serviceForm.reset();
  setFormError(null);

  serviceName.value = service?.name ?? template?.name ?? "";
  serviceUrl.value = service?.url ?? template?.url ?? "";
  customUa.value = service?.customUserAgent ?? "";
  setPreset(service?.uaPreset ?? template?.uaPreset ?? "default");
  serviceHibernate.checked = service?.hibernateEnabled ?? true;
  serviceKeepLoaded.checked = service?.keepLoaded ?? false;
  servicePolicy.value = service?.notificationPolicy ?? "manual";
  updateGoogleHelp();
  updatePolicyHelp();

  serviceLastUrl.classList.toggle("hidden", !service?.lastUrl);
  serviceLastUrl.textContent = service?.lastUrl
    ? `Will resume at: ${service.lastUrl}`
    : "";

  serviceDialogTitle.textContent = service ? "Edit service" : "Add service";
  serviceDialogSubtitle.textContent = service
    ? "Changes to the URL, User-Agent, or notification policy reload the view. Cookies are kept."
    : "A name, a URL, how it should identify itself, and how it may sleep.";
  serviceSave.textContent = service ? "Save changes" : "Add service";
  templateWrap.classList.toggle("hidden", Boolean(service));

  serviceDialog.showModal();
  syncOverlay();
  requestAnimationFrame(() => serviceName.focus());
}

function applyTemplate(template: Template): void {
  serviceName.value = template.name;
  serviceUrl.value = template.url;
  setPreset(template.uaPreset);
  updateGoogleHelp();
  setFormError(null);
  requestAnimationFrame(() => serviceName.focus());
}

function askDelete(id: string): void {
  const service = state.services.find((item) => item.id === id);
  if (!service) return;

  pendingDeleteId = id;
  confirmText.textContent = `Remove “${service.name}” from WebDeck? Its WebKit profile (cookies and local storage) stays on disk until you delete it manually.`;
  confirmDialog.showModal();
  syncOverlay();
}

/* -------------------------------------------------------------------------- */
/* Service context menu                                                       */
/* -------------------------------------------------------------------------- */

function openServiceMenu(event: MouseEvent, id: string): void {
  const service = state.services.find((item) => item.id === id);
  if (!service) return;

  menuServiceId = id;
  menuSleepLabel.textContent = isSleeping(id) ? "Wake service" : "Hibernate service";
  menuMuteLabel.textContent = service.muted ? "Unmute notifications" : "Mute notifications";

  const sleepButton = serviceMenu.querySelector<HTMLButtonElement>(
    '[data-menu-action="toggle-sleep"]',
  );
  if (sleepButton) sleepButton.disabled = !isSleeping(id) && !isLoaded(id);

  const refreshButton = serviceMenu.querySelector<HTMLButtonElement>(
    '[data-menu-action="refresh-icon"]',
  );
  if (refreshButton) refreshButton.disabled = service.iconMode === "file";

  serviceMenu.classList.remove("hidden");
  serviceMenu.style.left = "0px";
  serviceMenu.style.top = "0px";
  const rect = serviceMenu.getBoundingClientRect();
  const left = Math.min(Math.max(8, event.clientX), window.innerWidth - rect.width - 8);
  const top = Math.min(Math.max(8, event.clientY), window.innerHeight - rect.height - 8);
  serviceMenu.style.left = `${left}px`;
  serviceMenu.style.top = `${top}px`;
  syncOverlay();
}

function closeServiceMenu(restoreOverlay = true): void {
  if (serviceMenu.classList.contains("hidden")) return;
  serviceMenu.classList.add("hidden");
  menuServiceId = null;
  if (restoreOverlay) syncOverlay();
}

/* -------------------------------------------------------------------------- */
/* Settings                                                                   */
/* -------------------------------------------------------------------------- */

function syncSettingsControls(): void {
  settingIdleSeconds.disabled = !settingAutoHibernate.checked;
  settingActivePressure.disabled = !settingMemoryGuard.checked;
}

function openSettingsDialog(): void {
  closeServiceMenu(false);
  const settings = state.settings;
  settingAutoHibernate.checked = settings.autoHibernate;
  settingIdleSeconds.value = String(settings.idleSeconds);
  settingHibernateStartup.checked = settings.hibernateOnStartup;
  settingMaxLoaded.value = String(settings.maxLoadedInactive);
  settingMemoryGuard.checked = settings.memoryGuardEnabled;
  settingActivePressure.checked = settings.hibernateActiveUnderPressure;
  settingSuspendBackground.checked = settings.suspendInBackground;
  settingPeriodicMinutes.value = String(
    Math.max(1, Math.round(settings.periodicIntervalSeconds / 60)),
  );
  settingPeriodicWindow.value = String(settings.periodicWindowSeconds);
  settingDockBadge.checked = settings.showDockBadge;
  syncSettingsControls();
  hibernateStatus.textContent = "";
  settingsDialog.showModal();
  syncOverlay();
}

async function saveSettings(): Promise<void> {
  const periodicMinutes = Math.min(
    60,
    Math.max(1, Number(settingPeriodicMinutes.value) || 10),
  );
  const settings: Settings = {
    autoHibernate: settingAutoHibernate.checked,
    idleSeconds: Math.min(
      3600,
      Math.max(10, Number(settingIdleSeconds.value) || 1800),
    ),
    hibernateOnStartup: settingHibernateStartup.checked,
    suspendInBackground: settingSuspendBackground.checked,
    showDockBadge: settingDockBadge.checked,
    maxLoadedInactive: Math.min(
      8,
      Math.max(0, Number(settingMaxLoaded.value) || 0),
    ),
    memoryGuardEnabled: settingMemoryGuard.checked,
    hibernateActiveUnderPressure: settingActivePressure.checked,
    periodicIntervalSeconds: periodicMinutes * 60,
    periodicWindowSeconds: Math.min(
      120,
      Math.max(10, Number(settingPeriodicWindow.value) || 45),
    ),
    periodicJitterSeconds: state.settings.periodicJitterSeconds,
  };

  settingsSave.disabled = true;
  settingsSave.textContent = "Saving…";
  try {
    const snapshot = await invoke<Snapshot>("save_settings", { settings });
    settingsDialog.close();
    applySnapshot(snapshot);
  } catch (error) {
    showError(errorMessage(error));
  } finally {
    settingsSave.disabled = false;
    settingsSave.textContent = "Save settings";
  }
}

async function hibernateInactiveNow(): Promise<void> {
  const before = state.loadedServiceIds.length;
  hibernateInactiveButton.disabled = true;
  hibernateStatus.textContent = "Hibernating…";
  try {
    const snapshot = await invoke<Snapshot>("hibernate_inactive");
    applySnapshot(snapshot);
    const count = Math.max(0, before - snapshot.loadedServiceIds.length);
    hibernateStatus.textContent =
      count > 0
        ? `Hibernated ${count} inactive service${count === 1 ? "" : "s"}.`
        : "No inactive services are loaded.";
  } catch (error) {
    hibernateStatus.textContent = errorMessage(error);
  } finally {
    hibernateInactiveButton.disabled = false;
  }
}

/* -------------------------------------------------------------------------- */
/* Memory governor view                                                       */
/* -------------------------------------------------------------------------- */

function openMemoryDialog(): void {
  closeServiceMenu(false);
  memoryDialog.showModal();
  syncOverlay();
  void refreshGovernorStatus();
  window.clearInterval(memoryPollTimer);
  memoryPollTimer = window.setInterval(() => {
    void refreshGovernorStatus();
  }, 2000);
}

function stopMemoryPolling(): void {
  window.clearInterval(memoryPollTimer);
  memoryPollTimer = undefined;
}

async function refreshGovernorStatus(): Promise<void> {
  if (!memoryDialog.open) return;
  try {
    const status = await invoke<GovernorStatus>("get_governor_status");
    renderGovernorStatus(status);
  } catch (error) {
    console.warn("Could not refresh governor status", error);
  }
}

function renderGovernorStatus(status: GovernorStatus): void {
  const memory = status.memory;
  memoryAvailable.textContent = `${memory.availablePercent.toFixed(1)}%`;
  memoryAvailableDetail.textContent = `${memory.availableMb} MB of ${memory.totalMb} MB`;
  memoryLevel.textContent = memory.level;
  memoryLevel.className = `memory-level ${memory.level}`;
  memoryLevelDetail.textContent = status.settings.memoryGuardEnabled
    ? "guard enabled"
    : "guard disabled";
  memoryLoaded.textContent = String(status.loadedServiceIds.length);
  memorySleeping.textContent = String(status.sleepingServiceIds.length);
  memoryLastAction.textContent = memory.lastAction
    ? memory.lastAction
    : "No memory-pressure eviction has run in this session.";

  const lruRank = new Map<string, number>();
  status.lruOrder.forEach((id, index) => lruRank.set(id, index + 1));

  memoryList.innerHTML = state.services
    .map((service) => {
      const loaded = status.loadedServiceIds.includes(service.id);
      const sleeping = status.sleepingServiceIds.includes(service.id);
      const checking = status.periodicActive === service.id;
      const media = status.mediaPlaying[service.id] === true;

      let stateLabel = "idle";
      let stateClass = "idle";
      if (checking) {
        stateLabel = "checking";
        stateClass = "checking";
      } else if (loaded) {
        stateLabel = `awake · LRU ${lruRank.get(service.id) ?? "?"}`;
        stateClass = "awake";
      } else if (sleeping) {
        stateLabel = status.sleepingReasons[service.id] ?? "sleeping";
        stateClass = "sleeping";
      }

      const policy = service.notificationPolicy;
      const pinned = service.keepLoaded ? "<small>PIN</small>" : "";
      return `
        <div class="memory-row">
          <span class="memory-name">${esc(service.name)}${pinned}</span>
          <span class="memory-state ${stateClass}">${esc(stateLabel)}</span>
          <span class="memory-policy ${policy}">${policy}</span>
          <span class="memory-media${media ? " yes" : ""}">${media ? "playing" : "—"}</span>
        </div>`;
    })
    .join("");
}

async function sleepInactiveFromMemory(): Promise<void> {
  memorySleepInactive.disabled = true;
  try {
    const snapshot = await invoke<Snapshot>("hibernate_inactive");
    applySnapshot(snapshot);
    await refreshGovernorStatus();
  } catch (error) {
    showError(errorMessage(error));
  } finally {
    memorySleepInactive.disabled = false;
  }
}

/* -------------------------------------------------------------------------- */
/* Icon editor                                                                */
/* -------------------------------------------------------------------------- */

function iconModeName(mode: IconMode): string {
  if (mode === "url") return "Custom image URL";
  if (mode === "file") return "Local file";
  return "Automatic favicon";
}

function setIconMode(mode: IconMode): void {
  selectedIconMode = mode;
  iconModeGrid.querySelectorAll<HTMLElement>("[data-icon-mode]").forEach((button) => {
    button.classList.toggle("active", button.dataset.iconMode === mode);
  });
  iconUrlWrap.classList.toggle("hidden", mode !== "url");
  iconFileWrap.classList.toggle("hidden", mode !== "file");
  iconModeLabel.textContent = iconModeName(mode);
}

function renderIconPreview(): void {
  if (!iconServiceId) return;
  const service = state.services.find((item) => item.id === iconServiceId);
  if (!service) return;

  const source = pendingIconFile?.preview ?? state.icons[service.id];
  iconPreview.style.setProperty("--h", String(hueOf(service.id)));
  iconPreview.classList.toggle("has-icon", Boolean(source));

  if (source) {
    iconPreview.textContent = "";
    const image = document.createElement("img");
    image.src = source;
    image.alt = "";
    iconPreview.append(image);
  } else {
    iconPreview.textContent = initialOf(service.name);
  }
}

function openIconDialog(service: Service): void {
  closeServiceMenu(false);
  iconServiceId = service.id;
  pendingIconFile = null;
  iconServiceName.textContent = service.name;
  iconUrl.value = service.iconMode === "url" ? service.iconValue : "";
  iconFileInput.value = "";
  iconFileName.textContent =
    service.iconMode === "file"
      ? service.iconValue || "Current cached icon"
      : "";
  iconError.textContent = "";
  iconError.classList.add("hidden");
  setIconMode(service.iconMode);
  renderIconPreview();
  iconDialog.showModal();
  syncOverlay();
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = "";
  const chunk = 0x8000;
  for (let index = 0; index < bytes.length; index += chunk) {
    binary += String.fromCharCode(...bytes.subarray(index, index + chunk));
  }
  return btoa(binary);
}

async function chooseIconFile(): Promise<void> {
  const file = iconFileInput.files?.[0];
  if (!file) return;

  if (!/\.(png|svg|icns)$/i.test(file.name)) {
    iconError.textContent = "Choose a PNG, SVG, or ICNS file.";
    iconError.classList.remove("hidden");
    return;
  }
  if (file.size > 4 * 1024 * 1024) {
    iconError.textContent = "That icon is larger than 4 MB.";
    iconError.classList.remove("hidden");
    return;
  }

  const bytes = new Uint8Array(await file.arrayBuffer());
  if (pendingIconFile) URL.revokeObjectURL(pendingIconFile.preview);
  pendingIconFile = {
    base64: bytesToBase64(bytes),
    name: file.name,
    preview: URL.createObjectURL(file),
  };

  iconError.classList.add("hidden");
  iconFileName.textContent = file.name;
  setIconMode("file");
  renderIconPreview();
}

async function saveIcon(): Promise<void> {
  if (!iconServiceId) return;
  const id = iconServiceId;

  iconSave.disabled = true;
  iconSave.textContent = "Saving…";
  iconError.classList.add("hidden");

  try {
    let snapshot: Snapshot;

    if (selectedIconMode === "auto") {
      snapshot = await invoke<Snapshot>("set_icon_auto", { id });
    } else if (selectedIconMode === "url") {
      const url = iconUrl.value.trim();
      if (!url) throw new Error("Enter an image URL.");
      snapshot = await invoke<Snapshot>("set_icon_url", { id, url });
    } else {
      if (!pendingIconFile) throw new Error("Choose a PNG, SVG, or ICNS file.");
      snapshot = await invoke<Snapshot>("set_icon_from_bytes", {
        id,
        data: pendingIconFile.base64,
        filename: pendingIconFile.name,
      });
    }

    applySnapshot(snapshot);
    iconDialog.close();
    if (pendingIconFile) URL.revokeObjectURL(pendingIconFile.preview);
    pendingIconFile = null;
  } catch (error) {
    iconError.textContent = errorMessage(error);
    iconError.classList.remove("hidden");
  } finally {
    iconSave.disabled = false;
    iconSave.textContent = "Save icon";
  }
}

/* -------------------------------------------------------------------------- */
/* Service actions                                                            */
/* -------------------------------------------------------------------------- */

async function activateService(id: string): Promise<void> {
  if (id === state.activeServiceId && !isSleeping(id)) return;

  try {
    const snapshot = await invoke<Snapshot>("activate_service", { id });
    applySnapshot(snapshot);
  } catch (error) {
    markLoading(null);
    showError(errorMessage(error));
  }
}

async function hibernateService(id: string): Promise<void> {
  try {
    const snapshot = await invoke<Snapshot>("hibernate_service", { id });
    if (id === state.activeServiceId) markLoading(null);
    applySnapshot(snapshot);
  } catch (error) {
    showError(errorMessage(error));
  }
}

async function toggleMute(id: string): Promise<void> {
  const service = state.services.find((item) => item.id === id);
  if (!service) return;
  try {
    const snapshot = await invoke<Snapshot>("set_service_muted", {
      id,
      muted: !service.muted,
    });
    applySnapshot(snapshot);
  } catch (error) {
    showError(errorMessage(error));
  }
}

async function refreshIcon(id: string): Promise<void> {
  try {
    const snapshot = await invoke<Snapshot>("refresh_service_icon", { id });
    applySnapshot(snapshot);
  } catch (error) {
    showError(errorMessage(error));
  }
}

async function saveService(): Promise<void> {
  const name = serviceName.value.trim();
  const url = serviceUrl.value.trim();
  const preset = selectedPreset();
  const custom = customUa.value.trim();

  if (!name) {
    setFormError("Give the service a name.");
    serviceName.focus();
    return;
  }
  if (!url) {
    setFormError("Enter the service URL.");
    serviceUrl.focus();
    return;
  }
  if (preset === "custom" && !custom) {
    setFormError("Paste a User-Agent string or choose a preset.");
    customUa.focus();
    return;
  }

  const input: ServiceInput = {
    id: editingId,
    name,
    url,
    uaPreset: preset,
    customUserAgent: custom,
    hibernateEnabled: serviceHibernate.checked,
    keepLoaded: serviceKeepLoaded.checked,
    notificationPolicy: selectedNotificationPolicy(),
  };

  serviceSave.disabled = true;
  serviceSave.textContent = "Saving…";
  setFormError(null);

  try {
    const snapshot = await invoke<Snapshot>("save_service", { input });
    serviceDialog.close();
    applySnapshot(snapshot);
  } catch (error) {
    setFormError(errorMessage(error));
  } finally {
    serviceSave.disabled = false;
    serviceSave.textContent = editingId ? "Save changes" : "Add service";
  }
}

async function removeService(): Promise<void> {
  if (!pendingDeleteId) return;
  const id = pendingDeleteId;

  confirmRemove.disabled = true;
  confirmRemove.textContent = "Removing…";
  try {
    const snapshot = await invoke<Snapshot>("delete_service", { id });
    pendingDeleteId = null;
    confirmDialog.close();
    applySnapshot(snapshot);
  } catch (error) {
    confirmDialog.close();
    showError(errorMessage(error));
  } finally {
    confirmRemove.disabled = false;
    confirmRemove.textContent = "Remove";
  }
}

async function reorderIds(ids: string[], focusId?: string): Promise<void> {
  try {
    const snapshot = await invoke<Snapshot>("reorder_services", { ids });
    applySnapshot(snapshot);
    if (focusId) {
      requestAnimationFrame(() => {
        serviceList
          .querySelector<HTMLElement>(`.service-item[data-id="${CSS.escape(focusId)}"]`)
          ?.focus();
      });
    }
  } catch (error) {
    showError(errorMessage(error));
  }
}

async function reorder(sourceId: string, targetId: string, after: boolean): Promise<void> {
  const ids = state.services.map((service) => service.id).filter((id) => id !== sourceId);
  const targetIndex = ids.indexOf(targetId);
  if (targetIndex < 0) return;
  ids.splice(after ? targetIndex + 1 : targetIndex, 0, sourceId);
  await reorderIds(ids, sourceId);
}

async function nav(command: string): Promise<void> {
  try {
    await invoke(command);
  } catch (error) {
    showError(errorMessage(error));
  }
}

function flashCopied(): void {
  copyButton.classList.add("copied");
  copyButton.title = "Copied";
  window.clearTimeout(copiedTimer);
  copiedTimer = window.setTimeout(() => {
    copyButton.classList.remove("copied");
    copyButton.title = "Copy URL";
  }, 1400);
}

async function copyUrl(): Promise<void> {
  try {
    await invoke<string>("copy_active_url");
    flashCopied();
  } catch (error) {
    showError(errorMessage(error));
  }
}

async function openExternal(): Promise<void> {
  try {
    await invoke("open_active_external");
  } catch (error) {
    showError(errorMessage(error));
  }
}

/* -------------------------------------------------------------------------- */
/* Drag to reorder                                                            */
/* -------------------------------------------------------------------------- */

function clearDropMarkers(): void {
  serviceList
    .querySelectorAll(".drop-above, .drop-below")
    .forEach((el) => el.classList.remove("drop-above", "drop-below"));
}

function resetDrag(): void {
  dragId = null;
  dropTargetId = null;
  dropAfter = false;
  serviceList.querySelector(".dragging")?.classList.remove("dragging");
  clearDropMarkers();
}

/* -------------------------------------------------------------------------- */
/* Templates                                                                  */
/* -------------------------------------------------------------------------- */

function templateMarkup(): string {
  return TEMPLATES.map(
    (template, index) => `
      <button type="button" class="template-card" data-template-index="${index}" title="Add ${esc(template.name)}">
        <span class="template-icon" style="--h:${hueOf(template.name)}">${esc(initialOf(template.name))}</span>
        <span class="template-meta">
          <span class="template-name">${esc(template.name)}</span>
          <span class="template-host">${esc(hostOf(template.url))}</span>
        </span>
      </button>`,
  ).join("");
}

/* -------------------------------------------------------------------------- */
/* Events                                                                     */
/* -------------------------------------------------------------------------- */

function wireEvents(): void {
  byId("sidebar-toggle").addEventListener("click", () => void toggleSidebar());
  byId("add-service").addEventListener("click", () => openServiceDialog());
  byId("sidebar-empty-add").addEventListener("click", () => openServiceDialog());

  byId("nav-back").addEventListener("click", () => void nav("go_back"));
  byId("nav-forward").addEventListener("click", () => void nav("go_forward"));
  byId("nav-reload").addEventListener("click", () => void nav("reload_service"));
  byId("nav-home").addEventListener("click", () => void nav("go_home"));
  byId("open-external").addEventListener("click", () => void openExternal());

  urlPill.addEventListener("click", () => void copyUrl());
  copyButton.addEventListener("click", () => void copyUrl());

  serviceList.addEventListener("click", (event) => {
    const target = event.target as HTMLElement;
    const action = target.closest<HTMLElement>("[data-action]");
    if (action) {
      event.stopPropagation();
      const id = action.dataset.id;
      if (action.dataset.action === "edit" && id) {
        const service = state.services.find((item) => item.id === id);
        if (service) openServiceDialog(service);
      } else if (action.dataset.action === "delete" && id) {
        askDelete(id);
      } else if (action.dataset.action === "sleep" && id) {
        void hibernateService(id);
      } else if (action.dataset.action === "wake" && id) {
        void activateService(id);
      }
      return;
    }

    const item = target.closest<HTMLElement>(".service-item");
    if (item?.dataset.id) void activateService(item.dataset.id);
  });

  serviceList.addEventListener("contextmenu", (event) => {
    const item = (event.target as HTMLElement).closest<HTMLElement>(".service-item");
    if (!item?.dataset.id) return;
    event.preventDefault();
    openServiceMenu(event, item.dataset.id);
  });

  serviceMenu.addEventListener("click", (event) => {
    const button = (event.target as HTMLElement).closest<HTMLElement>(
      "[data-menu-action]",
    );
    const id = menuServiceId;
    if (!button || !id) return;

    const action = button.dataset.menuAction;
    const service = state.services.find((item) => item.id === id);

    if (action === "edit") {
      closeServiceMenu(false);
      if (service) openServiceDialog(service);
      return;
    }
    if (action === "icon") {
      closeServiceMenu(false);
      if (service) openIconDialog(service);
      return;
    }
    if (action === "delete") {
      closeServiceMenu(false);
      askDelete(id);
      return;
    }

    closeServiceMenu(true);
    if (action === "toggle-sleep") {
      if (isSleeping(id)) void activateService(id);
      else void hibernateService(id);
    } else if (action === "toggle-mute") {
      void toggleMute(id);
    } else if (action === "refresh-icon") {
      void refreshIcon(id);
    }
  });

  wakeActive.addEventListener("click", () => {
    if (state.activeServiceId) void activateService(state.activeServiceId);
  });

  serviceList.addEventListener("keydown", (event) => {
    const item = (event.target as HTMLElement).closest<HTMLElement>(".service-item");
    if (!item?.dataset.id) return;
    const id = item.dataset.id;

    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      void activateService(id);
      return;
    }

    if (event.altKey && (event.key === "ArrowUp" || event.key === "ArrowDown")) {
      event.preventDefault();
      const index = state.services.findIndex((service) => service.id === id);
      const swapIndex = event.key === "ArrowUp" ? index - 1 : index + 1;
      if (index < 0 || swapIndex < 0 || swapIndex >= state.services.length) return;
      const ids = state.services.map((service) => service.id);
      [ids[index], ids[swapIndex]] = [ids[swapIndex], ids[index]];
      void reorderIds(ids, id);
    }
  });

  serviceList.addEventListener("dragstart", (event) => {
    const item = (event.target as HTMLElement).closest<HTMLElement>(".service-item");
    if (!item?.dataset.id) return;
    dragId = item.dataset.id;
    item.classList.add("dragging");
    event.dataTransfer?.setData("text/plain", dragId);
    if (event.dataTransfer) event.dataTransfer.effectAllowed = "move";
  });

  serviceList.addEventListener("dragover", (event) => {
    if (!dragId) return;
    event.preventDefault();
    clearDropMarkers();

    const item = (event.target as HTMLElement).closest<HTMLElement>(".service-item");
    if (!item?.dataset.id || item.dataset.id === dragId) return;

    const rect = item.getBoundingClientRect();
    dropAfter = event.clientY > rect.top + rect.height / 2;
    dropTargetId = item.dataset.id;
    item.classList.add(dropAfter ? "drop-below" : "drop-above");
  });

  serviceList.addEventListener("drop", (event) => {
    if (!dragId) return;
    event.preventDefault();
    const source = dragId;
    const target = dropTargetId;
    const after = dropAfter;
    resetDrag();
    if (target) void reorder(source, target, after);
  });

  serviceList.addEventListener("dragend", resetDrag);

  const resizer = byId("sidebar-resizer");
  let resizing = false;

  const startResize = (event: PointerEvent): void => {
    if (state.ui.sidebarCollapsed) return;
    resizing = true;
    resizer.setPointerCapture(event.pointerId);
    document.body.classList.add("resizing");
    // The native service view paints above the shell and would swallow
    // pointer moves as soon as the cursor crosses into the content area.
    // Hide it for the duration of the drag, then restore via syncOverlay().
    void invoke("set_overlay_hidden", { hidden: true }).catch(() => undefined);
    event.preventDefault();
  };

  const onResizeMove = (event: PointerEvent): void => {
    if (!resizing) return;
    const left = byId("sidebar").getBoundingClientRect().left;
    const width = Math.min(360, Math.max(200, event.clientX - left));
    state.ui.sidebarWidth = width;
    app.style.setProperty("--sidebar-w", `${width}px`);
    scheduleBounds();
  };

  const endResize = async (): Promise<void> => {
    if (!resizing) return;
    resizing = false;
    document.body.classList.remove("resizing");

    const bounds = currentBounds();
    lastBoundsKey = boundsKey(bounds);
    try {
      await invoke("set_bounds", { bounds });
      await invoke("set_sidebar", {
        width: Math.round(state.ui.sidebarWidth),
        collapsed: false,
      });
    } catch (error) {
      showError(errorMessage(error));
    }
    syncOverlay();
  };

  resizer.addEventListener("pointerdown", startResize);
  window.addEventListener("pointermove", onResizeMove);
  window.addEventListener("pointerup", () => void endResize());
  window.addEventListener("pointercancel", () => void endResize());
  window.addEventListener("blur", () => {
    if (resizing) void endResize();
    closeServiceMenu();
  });
  resizer.addEventListener("dblclick", () => {
    state.ui.sidebarWidth = 260;
    app.style.setProperty("--sidebar-w", "260px");
    scheduleBounds();
    void invoke("set_sidebar", { width: 260, collapsed: false }).catch(() => undefined);
  });

  serviceForm.addEventListener("submit", (event) => {
    event.preventDefault();
    void saveService();
  });

  serviceForm
    .querySelectorAll<HTMLInputElement>('input[name="uaPreset"]')
    .forEach((input) => input.addEventListener("change", toggleCustomUa));

  serviceUrl.addEventListener("input", updateGoogleHelp);

  googleUseSafari.addEventListener("click", () => {
    setPreset("safari");
    updateGoogleHelp();
  });

  confirmRemove.addEventListener("click", () => void removeService());

  noticeFix.addEventListener("click", () => void switchActiveServiceToSafari());

  noticeExternal.addEventListener("click", () => {
    void (async () => {
      try {
        await invoke("open_active_external");
        errorDialog.close();
      } catch (error) {
        showError(errorMessage(error));
      }
    })();
  });

  openSettings.addEventListener("click", () => openSettingsDialog());
  openMemory.addEventListener("click", () => openMemoryDialog());
  settingAutoHibernate.addEventListener("change", syncSettingsControls);
  settingMemoryGuard.addEventListener("change", syncSettingsControls);
  settingsForm.addEventListener("submit", (event) => {
    event.preventDefault();
    void saveSettings();
  });
  hibernateInactiveButton.addEventListener("click", () => void hibernateInactiveNow());
  memorySleepInactive.addEventListener("click", () => void sleepInactiveFromMemory());
  memoryDialog.addEventListener("close", stopMemoryPolling);

  serviceHibernate.addEventListener("change", updatePolicyHelp);
  serviceKeepLoaded.addEventListener("change", updatePolicyHelp);
  servicePolicy.addEventListener("change", updatePolicyHelp);

  iconForm.addEventListener("submit", (event) => {
    event.preventDefault();
    void saveIcon();
  });
  iconModeGrid.addEventListener("click", (event) => {
    const button = (event.target as HTMLElement).closest<HTMLElement>(
      "[data-icon-mode]",
    );
    if (!button?.dataset.iconMode) return;
    setIconMode(button.dataset.iconMode as IconMode);
  });
  iconFileButton.addEventListener("click", () => iconFileInput.click());
  iconFileInput.addEventListener("change", () => void chooseIconFile());
  iconDialog.addEventListener("close", () => {
    if (pendingIconFile) URL.revokeObjectURL(pendingIconFile.preview);
    pendingIconFile = null;
    syncOverlay();
  });

  emptyTemplates.addEventListener("click", (event) => {
    const card = (event.target as HTMLElement).closest<HTMLElement>("[data-template-index]");
    if (!card) return;
    const template = TEMPLATES[Number(card.dataset.templateIndex)];
    if (template) openServiceDialog(undefined, template);
  });

  templateList.addEventListener("click", (event) => {
    const card = (event.target as HTMLElement).closest<HTMLElement>("[data-template-index]");
    if (!card) return;
    const template = TEMPLATES[Number(card.dataset.templateIndex)];
    if (template) applyTemplate(template);
  });

  document.addEventListener("click", (event) => {
    if (
      !serviceMenu.classList.contains("hidden") &&
      !(event.target as HTMLElement).closest("#service-menu")
    ) {
      closeServiceMenu();
    }

    const closer = (event.target as HTMLElement).closest<HTMLElement>("[data-close]");
    if (!closer) return;
    const dialog = document.getElementById(closer.dataset.close ?? "");
    if (dialog instanceof HTMLDialogElement) dialog.close();
  });

  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && !serviceMenu.classList.contains("hidden")) {
      event.preventDefault();
      closeServiceMenu();
    }
  });

  for (const dialog of DIALOGS) {
    dialog.addEventListener("close", syncOverlay);
    dialog.addEventListener("click", (event) => {
      if (event.target === dialog) dialog.close();
    });
  }

  window.addEventListener("resize", () => {
    closeServiceMenu();
    scheduleBounds();
  });
}

function wireBackendEvents(): void {
  void listen<ServiceUrlEvent>("service-loading", (event) => {
    markLoading(event.payload.id);
  });

  void listen<ServiceUrlEvent>("service-url", (event) => {
    if (loadingId === event.payload.id) markLoading(null);
    if (event.payload.id !== state.activeServiceId) return;
    if (event.payload.url) {
      state.activeUrl = event.payload.url;
      urlText.textContent = event.payload.url;
      urlText.title = event.payload.url;
      maybeGoogleAccountNotice(event.payload.id, event.payload.url);
    }
  });

  void listen<Snapshot>("state-changed", (event) => {
    applySnapshot(event.payload);
  });

  void listen<UnreadPayload>("unread-changed", (event) => {
    state.unread = event.payload.unread;
    renderSidebar();
  });

  void listen<string>("icon-error", (event) => {
    showError(event.payload);
  });

  void listen("toggle-sidebar", () => {
    void toggleSidebar();
  });

  void listen("add-service", () => {
    openServiceDialog();
  });
}

/* -------------------------------------------------------------------------- */
/* Boot                                                                       */
/* -------------------------------------------------------------------------- */

async function init(): Promise<void> {
  wireEvents();
  wireBackendEvents();
  emptyTemplates.innerHTML = templateMarkup();
  templateList.innerHTML = templateMarkup();

  try {
    const initial = await invoke<Snapshot>("get_snapshot");
    applySnapshot(initial);

    await nextFrame();
    await nextFrame();

    const bounds = currentBounds();
    lastBoundsKey = boundsKey(bounds);

    bootOverlay.classList.add("gone");
    window.setTimeout(() => bootOverlay.remove(), 260);

    await invoke("set_overlay_hidden", { hidden: false }).catch(() => undefined);
    const restored = await invoke<Snapshot>("restore_session", { bounds });
    applySnapshot(restored);

    new ResizeObserver(scheduleBounds).observe(content);
    booted = true;
  } catch (error) {
    bootOverlay.innerHTML = "";
    const label = document.createElement("div");
    label.className = "boot-label";
    label.textContent = `WebDeck could not start: ${errorMessage(error)}`;
    bootOverlay.append(label);
  }
}

void init();
