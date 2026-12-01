export type UaPreset = "default" | "safari" | "chrome" | "custom";

export interface Service {
  id: string;
  name: string;
  url: string;
  uaPreset: UaPreset;
  customUserAgent: string;
  profileId: string;
}

export interface UiState {
  sidebarWidth: number;
  sidebarCollapsed: boolean;
}

export interface Snapshot {
  services: Service[];
  ui: UiState;
  activeServiceId: string | null;
  activeUrl: string | null;
  error: string | null;
}

export interface ServiceInput {
  id?: string | null;
  name: string;
  url: string;
  uaPreset: UaPreset;
  customUserAgent: string;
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
