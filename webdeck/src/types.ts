export type UaPreset = "default" | "safari" | "chrome" | "custom";
export type IconMode = "auto" | "url" | "file";
export type NotificationPolicy = "live" | "periodic" | "manual";
export type MemoryLevel = "normal" | "warning" | "critical" | "emergency";

export interface Service {
  id: string;
  name: string;
  url: string;
  uaPreset: UaPreset;
  customUserAgent: string;
  profileId: string;
  muted: boolean;
  iconMode: IconMode;
  iconValue: string;
  hibernateEnabled: boolean;
  keepLoaded: boolean;
  lastUrl: string;
  notificationPolicy: NotificationPolicy;
}

export interface UiState {
  sidebarWidth: number;
  sidebarCollapsed: boolean;
}

export interface Settings {
  autoHibernate: boolean;
  idleSeconds: number;
  hibernateOnStartup: boolean;
  suspendInBackground: boolean;
  showDockBadge: boolean;
  maxLoadedInactive: number;
  memoryGuardEnabled: boolean;
  hibernateActiveUnderPressure: boolean;
  periodicIntervalSeconds: number;
  periodicWindowSeconds: number;
  periodicJitterSeconds: number;
}

export interface Unread {
  count: number;
  dot: boolean;
}

export interface Snapshot {
  services: Service[];
  ui: UiState;
  settings: Settings;
  activeServiceId: string | null;
  activeUrl: string | null;
  sleepingServiceIds: string[];
  loadedServiceIds: string[];
  unread: Record<string, Unread>;
  icons: Record<string, string>;
  error: string | null;
}

export interface UnreadPayload {
  unread: Record<string, Unread>;
}

export interface GovernorMemory {
  availablePercent: number;
  totalMb: number;
  availableMb: number;
  level: MemoryLevel;
  lastAction: string | null;
  lastActionAt: number | null;
}

export interface GovernorStatus {
  memory: GovernorMemory;
  loadedServiceIds: string[];
  sleepingServiceIds: string[];
  lruOrder: string[];
  mediaPlaying: Record<string, boolean>;
  sleepingReasons: Record<string, string>;
  periodicActive: string | null;
  settings: Settings;
}

export interface ServiceInput {
  id?: string | null;
  name: string;
  url: string;
  uaPreset: UaPreset;
  customUserAgent: string;
  hibernateEnabled: boolean;
  keepLoaded: boolean;
  notificationPolicy: NotificationPolicy;
}

export interface Bounds {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface ServiceUrlEvent {
  id: string;
  url?: string;
}
