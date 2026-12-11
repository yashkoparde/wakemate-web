import { useState } from 'react';
import { Bell, Plus, Shield, Star, Trash2, Vibrate, Volume2 } from 'lucide-react';
import type { EmergencyContact, SensitivityPreset, WakeMateSettings } from '../types';
import { SENSITIVITY_PRESETS } from '../lib/stateMachine';

interface SettingsViewProps {
  settings: WakeMateSettings;
  onUpdateSettings: (next: WakeMateSettings) => void;
}

export function SettingsView({ settings, onUpdateSettings }: SettingsViewProps) {
  const [newName, setNewName] = useState('');
  const [newPhone, setNewPhone] = useState('');

  const activePreset = SENSITIVITY_PRESETS[settings.sensitivity];

  const handleAddContact = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanedPhone = newPhone.trim();
    if (!cleanedPhone) return;
    const contact: EmergencyContact = {
      id: `contact-${Date.now()}`,
      name: newName.trim() || 'Emergency Contact',
      phone: cleanedPhone,
      isPrimary: settings.contacts.length === 0,
    };
    onUpdateSettings({
      ...settings,
      contacts: [...settings.contacts, contact],
    });
    setNewName('');
    setNewPhone('');
  };

  const handleContactFieldChange = (id: string, field: 'name' | 'phone', value: string) => {
    onUpdateSettings({
      ...settings,
      contacts: settings.contacts.map((c) => (c.id === id ? { ...c, [field]: value } : c)),
    });
  };

  const handleSetPrimary = (id: string) => {
    onUpdateSettings({
      ...settings,
      contacts: settings.contacts.map((c) => ({ ...c, isPrimary: c.id === id })),
    });
  };

  const handleDeleteContact = (id: string) => {
    if (settings.contacts.length <= 1) return;
    const remaining = settings.contacts.filter((c) => c.id !== id);
    if (!remaining.some((c) => c.isPrimary)) {
      remaining[0] = { ...remaining[0], isPrimary: true };
    }
    onUpdateSettings({ ...settings, contacts: remaining });
  };

  return (
    <div className="space-y-6">
      {/* Emergency Contacts */}
      <section className="rounded-2xl bg-[#0B0D12] border border-white/10 p-5 space-y-4">
        <div>
          <h2 className="font-display text-lg font-semibold text-white">Emergency Contacts</h2>
          <p className="text-xs text-zinc-400 mt-0.5">
            Default +91 7418901630 · Used for one-click WhatsApp and native SMS fallback SOS alerts.
          </p>
        </div>

        <div className="space-y-3">
          {settings.contacts.map((contact) => (
            <div
              key={contact.id}
              className="rounded-xl bg-black border border-white/10 p-3 flex flex-col sm:flex-row sm:items-center gap-2.5"
            >
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 flex-1">
                <input
                  type="text"
                  value={contact.name}
                  onChange={(e) => handleContactFieldChange(contact.id, 'name', e.target.value)}
                  aria-label="Contact label"
                  className="min-h-[42px] px-3 rounded-lg bg-[#0E1016] border border-white/10 text-sm text-white focus:outline-none focus:border-emerald-500/60"
                />
                <input
                  type="tel"
                  value={contact.phone}
                  onChange={(e) => handleContactFieldChange(contact.id, 'phone', e.target.value)}
                  aria-label="Contact phone number"
                  className="min-h-[42px] px-3 rounded-lg bg-[#0E1016] border border-white/10 telemetry-num text-sm text-white focus:outline-none focus:border-emerald-500/60"
                />
              </div>

              <div className="flex items-center gap-1.5 shrink-0">
                <button
                  type="button"
                  onClick={() => handleSetPrimary(contact.id)}
                  className={`min-h-[42px] px-3 rounded-lg border text-xs font-medium flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                    contact.isPrimary
                      ? 'bg-emerald-500/15 border-emerald-500/50 text-emerald-300'
                      : 'bg-zinc-900 border-white/10 text-zinc-400 hover:text-white'
                  }`}
                >
                  <Star className="h-3.5 w-3.5" />
                  {contact.isPrimary ? 'Primary' : 'Make Primary'}
                </button>
                <button
                  type="button"
                  disabled={settings.contacts.length <= 1}
                  onClick={() => handleDeleteContact(contact.id)}
                  aria-label="Remove emergency contact"
                  className="min-h-[42px] min-w-[42px] rounded-lg bg-zinc-900 border border-white/10 text-zinc-400 hover:text-red-400 disabled:opacity-35 disabled:cursor-not-allowed flex items-center justify-center cursor-pointer"
                >
                  <Trash2 className="h-4 w-4" />
                </button>
              </div>
            </div>
          ))}
        </div>

        {/* Add Additional Contact */}
        <form onSubmit={handleAddContact} className="pt-2 border-t border-white/8 flex flex-col sm:flex-row gap-2.5">
          <input
            type="text"
            placeholder="Contact name (e.g. Family / Dispatch)"
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            className="min-h-[44px] flex-1 px-3.5 rounded-xl bg-black border border-white/10 text-sm text-white placeholder:text-zinc-500 focus:outline-none focus:border-emerald-500/60"
          />
          <input
            type="tel"
            placeholder="+91 9876543210"
            value={newPhone}
            onChange={(e) => setNewPhone(e.target.value)}
            className="min-h-[44px] flex-1 px-3.5 rounded-xl bg-black border border-white/10 telemetry-num text-sm text-white placeholder:text-zinc-500 focus:outline-none focus:border-emerald-500/60"
          />
          <button
            type="submit"
            className="min-h-[44px] px-4 rounded-xl bg-zinc-100 hover:bg-white text-black text-xs font-semibold flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap shrink-0"
          >
            <Plus className="h-4 w-4" />
            Add Contact
          </button>
        </form>
      </section>

      {/* Auto-SOS Timer */}
      <section className="rounded-2xl bg-[#0B0D12] border border-white/10 p-5 space-y-4">
        <div className="flex items-start justify-between gap-4">
          <div className="flex items-start gap-3">
            <Shield className="h-5 w-5 text-red-400 mt-0.5 shrink-0" />
            <div>
              <h2 className="font-display text-lg font-semibold text-white">Auto-SOS Timer</h2>
              <p className="text-xs text-zinc-400 mt-0.5">
                Automatically triggers emergency SOS dispatch if ALARM remains unacknowledged.
              </p>
            </div>
          </div>

          <button
            type="button"
            role="switch"
            aria-checked={settings.autoSosEnabled}
            onClick={() =>
              onUpdateSettings({ ...settings, autoSosEnabled: !settings.autoSosEnabled })
            }
            className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
              settings.autoSosEnabled ? 'bg-red-600' : 'bg-zinc-800'
            }`}
          >
            <span
              className={`inline-block h-5 w-5 transform rounded-full bg-white transition-transform ${
                settings.autoSosEnabled ? 'translate-x-6' : 'translate-x-1'
              }`}
            />
          </button>
        </div>

        {settings.autoSosEnabled && (
          <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-white/8">
            <span className="text-xs text-zinc-300">Unacknowledged alarm countdown</span>
            <div className="inline-flex items-center gap-1 p-1 rounded-xl bg-black border border-white/10">
              {[10, 15, 20, 30].map((sec) => (
                <button
                  key={sec}
                  type="button"
                  onClick={() => onUpdateSettings({ ...settings, autoSosDelaySec: sec })}
                  className={`min-h-[38px] px-3.5 rounded-lg telemetry-num text-xs font-medium transition-colors cursor-pointer ${
                    settings.autoSosDelaySec === sec
                      ? 'bg-red-600 text-white'
                      : 'text-zinc-400 hover:text-white'
                  }`}
                >
                  {sec}s
                </button>
              ))}
            </div>
          </div>
        )}
      </section>

      {/* Sensitivity Presets */}
      <section className="rounded-2xl bg-[#0B0D12] border border-white/10 p-5 space-y-4">
        <div>
          <h2 className="font-display text-lg font-semibold text-white">Detection Sensitivity</h2>
          <p className="text-xs text-zinc-400 mt-0.5">
            Adjusts EAR, MAR, head tilt, and occlusion trigger thresholds.
          </p>
        </div>

        <div className="grid grid-cols-3 gap-2 p-1 rounded-xl bg-black border border-white/10">
          {(['strict', 'standard', 'relaxed'] as SensitivityPreset[]).map((presetKey) => {
            const p = SENSITIVITY_PRESETS[presetKey];
            const active = settings.sensitivity === presetKey;
            return (
              <button
                key={presetKey}
                type="button"
                onClick={() => onUpdateSettings({ ...settings, sensitivity: presetKey })}
                className={`min-h-[44px] px-3 rounded-lg text-xs sm:text-sm font-medium transition-colors cursor-pointer whitespace-nowrap ${
                  active ? 'bg-zinc-100 text-black font-semibold' : 'text-zinc-400 hover:text-white'
                }`}
              >
                {p.label}
                {presetKey === 'standard' ? ' (Default)' : ''}
              </button>
            );
          })}
        </div>

        <p className="text-xs text-zinc-400">{activePreset.description}</p>

        <div className="grid grid-cols-2 sm:grid-cols-3 gap-2.5 telemetry-num text-xs">
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Eye Closure (EAR)</span>
            <span className="text-zinc-100 font-semibold mt-1 block">
              &lt; {activePreset.earThreshold.toFixed(2)} for {activePreset.earDurationSec.toFixed(1)}s
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Yawning (MAR)</span>
            <span className="text-zinc-100 font-semibold mt-1 block">
              &gt; {activePreset.marThreshold.toFixed(2)} for {activePreset.marDurationSec.toFixed(1)}s
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Head Pose Tilt</span>
            <span className="text-zinc-100 font-semibold mt-1 block">
              Y {activePreset.yawThresholdDeg}° · P {activePreset.pitchThresholdDeg}° · R {activePreset.rollThresholdDeg}°
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Camera Occluded</span>
            <span className="text-zinc-100 font-semibold mt-1 block">
              ≥ {activePreset.cameraOffDurationSec.toFixed(1)}s
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Warning Cooldown</span>
            <span className="text-zinc-100 font-semibold mt-1 block">
              {activePreset.warningCooldownSec.toFixed(1)}s
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3">
            <span className="text-zinc-500 block font-sans">Alarm Escalation</span>
            <span className="text-zinc-100 font-semibold mt-1 block">3 / 3 Warnings</span>
          </div>
        </div>
      </section>

      {/* Alerts & Haptics */}
      <section className="rounded-2xl bg-[#0B0D12] border border-white/10 p-5 space-y-3">
        <h2 className="font-display text-lg font-semibold text-white">In-Cabin Alerts</h2>
        <div className="divide-y divide-white/8">
          {(
            [
              {
                key: 'voiceAlertsEnabled',
                label: 'Voice Alerts (TTS)',
                desc: 'Speaks warning and pull-over instructions on device speaker.',
                icon: Volume2,
              },
              {
                key: 'buzzerEnabled',
                label: 'Audible Alarm Tone',
                desc: 'Intermittent warning tone and continuous siren during ALARM.',
                icon: Bell,
              },
              {
                key: 'vibrationEnabled',
                label: 'Haptic Vibration',
                desc: 'Pulses device vibration motor on warnings and alarm.',
                icon: Vibrate,
              },
            ] as const
          ).map(({ key, label, desc, icon: Icon }) => (
            <div key={key} className="py-3.5 first:pt-1 last:pb-0 flex items-center justify-between gap-4">
              <div className="flex items-start gap-3">
                <Icon className="h-4.5 w-4.5 text-zinc-400 mt-0.5 shrink-0" />
                <div>
                  <p className="text-sm font-medium text-zinc-100">{label}</p>
                  <p className="text-xs text-zinc-500">{desc}</p>
                </div>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={settings[key]}
                onClick={() => onUpdateSettings({ ...settings, [key]: !settings[key] })}
                className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
                  settings[key] ? 'bg-emerald-500' : 'bg-zinc-800'
                }`}
              >
                <span
                  className={`inline-block h-5 w-5 transform rounded-full bg-white transition-transform ${
                    settings[key] ? 'translate-x-6' : 'translate-x-1'
                  }`}
                />
              </button>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
