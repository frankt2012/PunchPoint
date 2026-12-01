import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import type {
  Bounds,
  Service,
  ServiceInput,
  ServiceUrlEvent,
  Snapshot,
  UaPreset,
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
  { name: "Gmail", url: "https://mail.google.com/", uaPreset: "chrome" },
];

/* -------------------------------------------------------------------------- */
/* State                                                                      */
/* -------------------------------------------------------------------------- */

let state: Snapshot = {
  services: [],
  ui: { sidebarWidth: 260, sidebarCollapsed: false },
  activeServiceId: null,
  activeUrl: null,
  error: null,
};

let editingId: string | null = null;
let pendingDeleteId: string | null = null;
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
const errorText = byId("error-text");
const urlPill = byId<HTMLButtonElement>("url-pill");
const urlText = byId("url-text");
const copyButton = byId<HTMLButtonElement>("copy-url");
const bootOverlay = byId("boot");

const DIALOGS = [serviceDialog, confirmDialog, errorDialog];

/* -------------------------------------------------------------------------- */
/* Rendering                                                                  */
/* -------------------------------------------------------------------------- */

function syncSidebarWidth(): void {
  const width = state.ui.sidebarCollapsed ? 0 : state.ui.sidebarWidth;
  app.classList.toggle("sidebar-collapsed", state.ui.sidebarCollapsed);
  app.style.setProperty("--sidebar-w", `${width}px`);
}

function renderSidebar(): void {
  const focusedId = (
    document.activeElement as HTMLElement | null
  )?.closest<HTMLElement>(".service-item")?.dataset.id;
  const scrollTop = serviceList.scrollTop;

  serviceList.innerHTML = state.services
    .map((service, index) => {
      const active = service.id === state.activeServiceId;
      return `
        <div
          class="service-item${active ? " active" : ""}"
          role="listitem"
          tabindex="0"
          draggable="true"
          data-id="${esc(service.id)}"
          title="Drag to reorder"
        >
          <span class="service-icon" style="--h:${hueOf(service.id)}">${esc(initialOf(service.name))}</span>
          <span class="service-meta">
            <span class="service-name">${esc(service.name)}</span>
            <span class="service-host">${esc(hostOf(service.url))}</span>
          </span>
          <span class="service-tail">
            <span class="idx">${index < 9 ? `⌘${index + 1}` : ""}</span>
            <span class="row-actions">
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

function renderTopbar(): void {
  const active = state.services.find((service) => service.id === state.activeServiceId);
  const url = state.activeUrl ?? active?.url ?? "";

  urlText.textContent = url || "No service selected";
  urlText.title = url;
  document.title = active ? `${active.name} — WebDeck` : "WebDeck";

  for (const selector of [
    "#nav-back",
    "#nav-forward",
    "#nav-reload",
    "#nav-home",
    "#url-pill",
    "#copy-url",
    "#open-external",
  ]) {
    ($(selector) as HTMLButtonElement).disabled = !active;
  }

  updateLoading();
}

function updateLoading(): void {
  const visible = Boolean(loadingId) && loadingId === state.activeServiceId;
  topbar.classList.toggle("loading", visible);
}

function markLoading(id: string | null): void {
  loadingId = id;
  updateLoading();
  window.clearTimeout(loadingTimer);
  if (id) {
    loadingTimer = window.setTimeout(() => {
      if (loadingId === id) {
        loadingId = null;
        updateLoading();
      }
    }, 15000);
  }
}

function applySnapshot(snapshot: Snapshot): void {
  state = { ...snapshot, error: null };

  syncSidebarWidth();
  renderSidebar();
  renderTopbar();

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
  const hidden = DIALOGS.some((dialog) => dialog.open);
  void invoke("set_overlay_hidden", { hidden }).catch((error) => {
    console.warn("Could not toggle webview overlay", error);
  });
}

function showError(message: string): void {
  const text = message.trim();
  if (!text) return;
  errorText.textContent = text;
  if (!errorDialog.open) errorDialog.showModal();
  syncOverlay();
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

function openServiceDialog(service?: Service, template?: Template): void {
  editingId = service?.id ?? null;
  serviceForm.reset();
  setFormError(null);

  serviceName.value = service?.name ?? template?.name ?? "";
  serviceUrl.value = service?.url ?? template?.url ?? "";
  customUa.value = service?.customUserAgent ?? "";
  setPreset(service?.uaPreset ?? template?.uaPreset ?? "default");

  serviceDialogTitle.textContent = service ? "Edit service" : "Add service";
  serviceDialogSubtitle.textContent = service
    ? "Changes to the URL or User-Agent reload the view. Cookies are kept."
    : "A name, a URL, and how it should identify itself.";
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
/* Service actions                                                            */
/* -------------------------------------------------------------------------- */

async function activateService(id: string): Promise<void> {
  if (id === state.activeServiceId) return;

  try {
    const snapshot = await invoke<Snapshot>("activate_service", { id });
    applySnapshot(snapshot);
  } catch (error) {
    markLoading(null);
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
      }
      return;
    }

    const item = target.closest<HTMLElement>(".service-item");
    if (item?.dataset.id) void activateService(item.dataset.id);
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

  confirmRemove.addEventListener("click", () => void removeService());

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
    const closer = (event.target as HTMLElement).closest<HTMLElement>("[data-close]");
    if (!closer) return;
    const dialog = document.getElementById(closer.dataset.close ?? "");
    if (dialog instanceof HTMLDialogElement) dialog.close();
  });

  for (const dialog of DIALOGS) {
    dialog.addEventListener("close", syncOverlay);
    dialog.addEventListener("click", (event) => {
      if (event.target === dialog) dialog.close();
    });
  }

  window.addEventListener("resize", scheduleBounds);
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
    }
  });

  void listen<Snapshot>("state-changed", (event) => {
    applySnapshot(event.payload);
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
