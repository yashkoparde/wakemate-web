import type { EmergencyContact, ScreeningState, TripRecord, WakeMateSettings } from '../types';

const SETTINGS_KEY = 'wakemate_settings_v1';
const TRIPS_KEY = 'wakemate_trips_v1';

export const DEFAULT_EMERGENCY_PHONE = '+917418901630';

export const DEFAULT_SETTINGS: WakeMateSettings = {
  contacts: [
    {
      id: 'primary-default',
      name: 'Primary Emergency Contact',
      phone: '+91 7418901630',
      isPrimary: true,
    },
  ],
  autoSosEnabled: true,
  autoSosDelaySec: 15,
  sensitivity: 'standard',
  voiceAlertsEnabled: true,
  buzzerEnabled: true,
  vibrationEnabled: true,
};

export function loadSettings(): WakeMateSettings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<WakeMateSettings>;
    const contacts =
      Array.isArray(parsed.contacts) && parsed.contacts.length > 0
        ? parsed.contacts
        : DEFAULT_SETTINGS.contacts;
    return {
      ...DEFAULT_SETTINGS,
      ...parsed,
      contacts,
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function saveSettings(settings: WakeMateSettings): void {
  try {
    localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
  } catch {
    // Storage quota unavailable
  }
}

export function loadTripHistory(): TripRecord[] {
  try {
    const raw = localStorage.getItem(TRIPS_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as TripRecord[]) : [];
  } catch {
    return [];
  }
}

export function saveTripHistory(trips: TripRecord[]): void {
  try {
    localStorage.setItem(TRIPS_KEY, JSON.stringify(trips.slice(0, 60)));
  } catch {
    // Ignore
  }
}

export function normalizeDigitsForWhatsApp(phone: string): string {
  return phone.replace(/[^\d]/g, '');
}

export function normalizePhoneForSms(phone: string): string {
  const trimmed = phone.trim();
  const hasPlus = trimmed.startsWith('+');
  const digits = trimmed.replace(/[^\d]/g, '');
  return hasPlus ? `+${digits}` : digits;
}

export function getPrimaryContact(contacts: EmergencyContact[]): EmergencyContact {
  return contacts.find((c) => c.isPrimary) ?? contacts[0] ?? DEFAULT_SETTINGS.contacts[0];
}

export function formatSosMessage(
  state: ScreeningState,
  lat: number | null,
  lng: number | null,
  date = new Date()
): string {
  const hh = String(date.getHours()).padStart(2, '0');
  const mm = String(date.getMinutes()).padStart(2, '0');
  const locText =
    lat !== null && lng !== null
      ? `https://maps.google.com/?q=${lat.toFixed(6)},${lng.toFixed(6)}`
      : 'GPS acquiring';
  return `SOS! WakeMate Alert [State: ${state}]. Driver needs help. Live Location: ${locText} (Time: ${hh}:${mm})`;
}

export function buildWhatsAppSosUrl(phone: string, message: string): string {
  const clean = normalizeDigitsForWhatsApp(phone) || '917418901630';
  return `https://wa.me/${clean}?text=${encodeURIComponent(message)}`;
}

export function buildSmsSosUrl(phone: string, message: string): string {
  const clean = normalizePhoneForSms(phone) || DEFAULT_EMERGENCY_PHONE;
  return `sms:${clean}?body=${encodeURIComponent(message)}`;
}
