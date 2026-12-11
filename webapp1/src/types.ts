export type ScreeningState = 'NORMAL' | 'WARNING' | 'ALARM' | 'CAMERA_OFF';

export type SensitivityPreset = 'strict' | 'standard' | 'relaxed';

export interface SensitivityThresholds {
  preset: SensitivityPreset;
  label: string;
  description: string;
  earThreshold: number;
  earDurationSec: number;
  marThreshold: number;
  marDurationSec: number;
  yawThresholdDeg: number;
  pitchThresholdDeg: number;
  rollThresholdDeg: number;
  headDurationSec: number;
  cameraOffDurationSec: number;
  warningCooldownSec: number;
}

export interface Point2D {
  x: number;
  y: number;
}

export interface FaceMetrics {
  faceDetected: boolean;
  ear: number;
  mar: number;
  yaw: number;
  pitch: number;
  roll: number;
  fps: number;
  leftEyePoints: Point2D[];
  rightEyePoints: Point2D[];
  mouthPoints: Point2D[];
  faceOvalPoints: Point2D[];
  timestamp: number;
}

export type HardwareCommand = 'NORMAL' | 'WARNING' | 'ALARM' | 'CAMERA_OFF';

export type HardwareConnectionMode = 'disconnected' | 'usb' | 'ble' | 'virtual';

export interface SerialLogEntry {
  id: string;
  timestamp: number;
  direction: 'TX' | 'RX' | 'SYS';
  payload: string;
}

export type PullOverTier = 'near' | 'medium' | 'far';

export interface PullOverSpot {
  id: string;
  name: string;
  category: string;
  osmTag: string;
  lat: number;
  lng: number;
  distanceMeters: number;
  tier: PullOverTier;
  isEstimatedFallback?: boolean;
}

export interface GeoCoords {
  lat: number;
  lng: number;
  accuracy?: number;
  speedKmh?: number | null;
  heading?: number | null;
  source: 'gps' | 'fallback';
  updatedAt: number;
}

export interface EmergencyContact {
  id: string;
  name: string;
  phone: string;
  isPrimary: boolean;
}

export type TripEventType = 'WARNING' | 'ALARM' | 'CAMERA_OFF' | 'RESET' | 'SOS' | 'AUTO_SOS';

export interface TripEvent {
  id: string;
  timestamp: number;
  type: TripEventType;
  detail: string;
}

export interface TripRecord {
  id: string;
  startedAt: number;
  endedAt: number;
  durationSec: number;
  totalWarnings: number;
  alarmsTriggered: number;
  sosCount: number;
  preset: SensitivityPreset;
  events: TripEvent[];
}

export interface WakeMateSettings {
  contacts: EmergencyContact[];
  autoSosEnabled: boolean;
  autoSosDelaySec: number;
  sensitivity: SensitivityPreset;
  voiceAlertsEnabled: boolean;
  buzzerEnabled: boolean;
  vibrationEnabled: boolean;
}

export type InitStepStatus = 'pending' | 'loading' | 'ready' | 'fallback';

export interface InitChecklistItem {
  id: 'camera' | 'model' | 'location' | 'arduino';
  label: string;
  detail: string;
  status: InitStepStatus;
}

export type TestOverrideMode = 'none' | 'drowsy_eyes' | 'yawn' | 'head_tilt' | 'camera_off';
