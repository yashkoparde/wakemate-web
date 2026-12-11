import { useState } from 'react';
import {
  Bluetooth,
  Check,
  Code2,
  Copy,
  Cpu,
  Power,
  RotateCcw,
  Terminal,
  Usb,
  X,
} from 'lucide-react';
import {
  ARDUINO_FIRMWARE_SKETCH,
  hardwareLink,
  type HardwareState,
} from '../lib/hardwareLink';

interface HardwareModalProps {
  open: boolean;
  onClose: () => void;
  hardware: HardwareState;
}

export function HardwareModal({ open, onClose, hardware }: HardwareModalProps) {
  const [tab, setTab] = useState<'link' | 'sketch'>('link');
  const [statusError, setStatusError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [copiedSketch, setCopiedSketch] = useState(false);

  if (!open) return null;

  const isConnected = hardware.mode !== 'disconnected';

  const handleUsb = async () => {
    setBusy(true);
    setStatusError(null);
    const res = await hardwareLink.connectUsbSerial();
    if (!res.ok && res.error) setStatusError(res.error);
    setBusy(false);
  };

  const handleBle = async () => {
    setBusy(true);
    setStatusError(null);
    const res = await hardwareLink.connectBluetooth();
    if (!res.ok && res.error) setStatusError(res.error);
    setBusy(false);
  };

  const handleVirtual = () => {
    setStatusError(null);
    hardwareLink.connectVirtualBench();
  };

  const handleDisconnect = async () => {
    setStatusError(null);
    await hardwareLink.disconnect();
  };

  const handleCopySketch = async () => {
    try {
      await navigator.clipboard.writeText(ARDUINO_FIRMWARE_SKETCH);
      setCopiedSketch(true);
      window.setTimeout(() => setCopiedSketch(false), 1800);
    } catch {
      // Clipboard unavailable
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Arduino Hardware Link"
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/80 backdrop-blur-sm p-0 sm:p-4"
    >
      <div className="w-full sm:max-w-2xl max-h-[90vh] flex flex-col rounded-t-3xl sm:rounded-3xl bg-[#0C0E13] border border-white/12 shadow-2xl overflow-hidden">
        <div className="sm:hidden pt-3 pb-1 flex justify-center shrink-0">
          <div className="w-10 h-1.5 rounded-full bg-zinc-700" />
        </div>

        {/* Header */}
        <div className="flex items-center justify-between gap-4 px-5 py-4 border-b border-white/8 shrink-0">
          <div className="flex items-center gap-3">
            <div className="h-10 w-10 rounded-xl bg-zinc-900 border border-white/10 flex items-center justify-center">
              <Cpu className="h-5 w-5 text-emerald-400" />
            </div>
            <div>
              <h2 className="font-display text-lg font-semibold text-white">
                Arduino Hardware Link
              </h2>
              <p className="text-xs text-zinc-400">
                9600 baud · 8N1 · Line-delimited (\n) USB OTG &amp; BLE UART
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Close hardware drawer"
            className="min-h-[44px] min-w-[44px] -mr-2 rounded-xl text-zinc-400 hover:text-white flex items-center justify-center cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        {/* Mode Segmented Switch */}
        <div className="px-5 pt-3 shrink-0">
          <div className="inline-flex items-center gap-1 p-1 rounded-xl bg-black border border-white/10">
            <button
              type="button"
              onClick={() => setTab('link')}
              className={`min-h-[38px] px-3.5 rounded-lg text-xs font-medium flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                tab === 'link' ? 'bg-zinc-100 text-black' : 'text-zinc-400 hover:text-white'
              }`}
            >
              <Terminal className="h-3.5 w-3.5" />
              Connection &amp; Monitor
            </button>
            <button
              type="button"
              onClick={() => setTab('sketch')}
              className={`min-h-[38px] px-3.5 rounded-lg text-xs font-medium flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap ${
                tab === 'sketch' ? 'bg-zinc-100 text-black' : 'text-zinc-400 hover:text-white'
              }`}
            >
              <Code2 className="h-3.5 w-3.5" />
              Arduino .ino Sketch
            </button>
          </div>
        </div>

        {/* Scrollable Content */}
        <div className="p-5 overflow-y-auto space-y-4">
          {tab === 'link' ? (
            <>
              {/* Connection Buttons */}
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                <button
                  type="button"
                  disabled={busy}
                  onClick={handleUsb}
                  className={`min-h-[56px] px-3.5 py-2.5 rounded-2xl border text-left transition-colors cursor-pointer ${
                    hardware.mode === 'usb'
                      ? 'bg-emerald-500/15 border-emerald-500/50 text-white'
                      : 'bg-black/70 border-white/10 hover:border-white/25 text-zinc-200'
                  }`}
                >
                  <div className="flex items-center gap-2 text-xs font-semibold">
                    <Usb className="h-4 w-4 text-emerald-400" />
                    USB OTG Serial
                  </div>
                  <p className="text-[11px] text-zinc-400 mt-1">9600 baud, 8N1</p>
                </button>

                <button
                  type="button"
                  disabled={busy}
                  onClick={handleBle}
                  className={`min-h-[56px] px-3.5 py-2.5 rounded-2xl border text-left transition-colors cursor-pointer ${
                    hardware.mode === 'ble'
                      ? 'bg-blue-500/15 border-blue-500/50 text-white'
                      : 'bg-black/70 border-white/10 hover:border-white/25 text-zinc-200'
                  }`}
                >
                  <div className="flex items-center gap-2 text-xs font-semibold">
                    <Bluetooth className="h-4 w-4 text-blue-400" />
                    Bluetooth BLE
                  </div>
                  <p className="text-[11px] text-zinc-400 mt-1">Nordic / HM-10 / HC-05</p>
                </button>

                <button
                  type="button"
                  disabled={busy}
                  onClick={handleVirtual}
                  className={`min-h-[56px] px-3.5 py-2.5 rounded-2xl border text-left transition-colors cursor-pointer ${
                    hardware.mode === 'virtual'
                      ? 'bg-amber-500/15 border-amber-500/50 text-white'
                      : 'bg-black/70 border-white/10 hover:border-white/25 text-zinc-200'
                  }`}
                >
                  <div className="flex items-center gap-2 text-xs font-semibold">
                    <Cpu className="h-4 w-4 text-amber-400" />
                    Bench Loopback
                  </div>
                  <p className="text-[11px] text-zinc-400 mt-1">Verify LED &amp; Pin 2</p>
                </button>
              </div>

              {statusError && (
                <div className="rounded-xl bg-amber-950/50 border border-amber-500/40 px-3.5 py-2.5 text-xs text-amber-200">
                  {statusError}
                </div>
              )}

              {/* Live Pin States (Pin 8 RED_LED, Pin 9 BUZZER, Pin 2 RESET_BUTTON) */}
              <div className="rounded-2xl bg-black border border-white/10 p-4 space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <div className="text-xs text-zinc-400">
                    Active Device:{' '}
                    <span className="text-zinc-100 font-medium">
                      {hardware.deviceName ?? 'Not connected'}
                    </span>
                  </div>
                  {isConnected && (
                    <button
                      type="button"
                      onClick={handleDisconnect}
                      className="min-h-[36px] px-3 rounded-lg bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-xs text-zinc-300 flex items-center gap-1.5 cursor-pointer"
                    >
                      <Power className="h-3.5 w-3.5" />
                      Disconnect
                    </button>
                  )}
                </div>

                <div className="grid grid-cols-3 gap-2.5 pt-1">
                  <div className="rounded-xl bg-[#0B0D12] border border-white/8 p-3">
                    <span className="text-[11px] text-zinc-500 block">Pin 8 · RED_LED</span>
                    <span
                      className={`telemetry-num text-sm font-semibold mt-1 block ${
                        hardware.redLedOn ? 'text-red-400' : 'text-zinc-400'
                      }`}
                    >
                      {hardware.redLedOn ? 'HIGH (ON)' : 'LOW (OFF)'}
                    </span>
                  </div>

                  <div className="rounded-xl bg-[#0B0D12] border border-white/8 p-3">
                    <span className="text-[11px] text-zinc-500 block">Pin 9 · BUZZER</span>
                    <span
                      className={`telemetry-num text-sm font-semibold mt-1 block ${
                        hardware.buzzerMode === 'CONTINUOUS'
                          ? 'text-red-400'
                          : hardware.buzzerMode === 'INTERMITTENT'
                            ? 'text-amber-400'
                            : 'text-zinc-400'
                      }`}
                    >
                      {hardware.buzzerMode}
                    </span>
                  </div>

                  <div className="rounded-xl bg-[#0B0D12] border border-white/8 p-3 flex flex-col justify-between">
                    <span className="text-[11px] text-zinc-500 block">Pin 2 · RESET</span>
                    <button
                      type="button"
                      disabled={!isConnected}
                      onClick={() => hardwareLink.triggerPin2ResetFromBench()}
                      className={`mt-1 min-h-[32px] px-2 rounded-lg text-xs font-medium flex items-center justify-center gap-1 transition-colors ${
                        isConnected
                          ? 'bg-emerald-500/20 hover:bg-emerald-500/30 text-emerald-300 border border-emerald-500/40 cursor-pointer'
                          : 'bg-zinc-900 text-zinc-600 cursor-not-allowed'
                      }`}
                    >
                      <RotateCcw className="h-3 w-3" />
                      Send RESET
                    </button>
                  </div>
                </div>
              </div>

              {/* Live Serial RX/TX Line Log */}
              <div className="rounded-2xl bg-black border border-white/10 overflow-hidden">
                <div className="px-3.5 py-2 border-b border-white/8 flex items-center justify-between text-xs text-zinc-400">
                  <span>Serial Protocol Stream</span>
                  <span className="telemetry-num text-[11px] text-zinc-500">
                    TX: NORMAL / WARNING / ALARM / CAMERA_OFF · RX: RESET
                  </span>
                </div>
                <div className="max-h-44 overflow-y-auto p-3 space-y-1.5 telemetry-num text-xs">
                  {hardware.logs.length === 0 ? (
                    <p className="text-zinc-500">
                      No serial frames yet. Connect USB OTG, BLE, or Bench Loopback to inspect commands.
                    </p>
                  ) : (
                    hardware.logs.map((entry) => {
                      const timeStr = new Date(entry.timestamp).toLocaleTimeString([], {
                        hour12: false,
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit',
                      });
                      const dirColor =
                        entry.direction === 'TX'
                          ? 'text-emerald-400'
                          : entry.direction === 'RX'
                            ? 'text-blue-400'
                            : 'text-zinc-500';
                      return (
                        <div key={entry.id} className="flex items-center gap-2.5">
                          <span className="text-zinc-600">{timeStr}</span>
                          <span className={`font-semibold w-7 ${dirColor}`}>{entry.direction}</span>
                          <span className="text-zinc-200">{entry.payload}</span>
                        </div>
                      );
                    })
                  )}
                </div>
              </div>
            </>
          ) : (
            <div className="space-y-3">
              <div className="flex items-center justify-between gap-2">
                <p className="text-xs text-zinc-400">
                  Flash onto Arduino Uno / Nano / ESP32 (Pin 2 RESET_BUTTON, Pin 8 RED_LED, Pin 9 BUZZER).
                </p>
                <button
                  type="button"
                  onClick={handleCopySketch}
                  className="min-h-[38px] px-3 rounded-xl bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-xs font-medium text-zinc-200 flex items-center gap-1.5 cursor-pointer whitespace-nowrap shrink-0"
                >
                  {copiedSketch ? <Check className="h-3.5 w-3.5 text-emerald-400" /> : <Copy className="h-3.5 w-3.5" />}
                  {copiedSketch ? 'Copied' : 'Copy Sketch'}
                </button>
              </div>
              <pre className="rounded-2xl bg-black border border-white/10 p-4 overflow-x-auto telemetry-num text-[11px] leading-relaxed text-zinc-300">
                <code>{ARDUINO_FIRMWARE_SKETCH}</code>
              </pre>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
