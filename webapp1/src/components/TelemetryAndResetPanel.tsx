import { CheckCircle2, RotateCcw } from 'lucide-react';
import type { FaceMetrics, ScreeningState, SensitivityThresholds } from '../types';
import type { StateMachineSnapshot } from '../lib/stateMachine';

interface TelemetryAndResetPanelProps {
  metrics: FaceMetrics;
  machine: StateMachineSnapshot;
  thresholds: SensitivityThresholds;
  autoSosCountdownSec: number | null;
  onAcknowledgeReset: () => void;
}

function clampPct(value: number, max: number): number {
  if (max <= 0) return 0;
  return Math.max(0, Math.min(100, (value / max) * 100));
}

export function TelemetryAndResetPanel({
  metrics,
  machine,
  thresholds,
  autoSosCountdownSec,
  onAcknowledgeReset,
}: TelemetryAndResetPanelProps) {
  const state: ScreeningState = machine.state;
  const isNormal = state === 'NORMAL';
  const isAlarm = state === 'ALARM';

  const earAlert = metrics.faceDetected && metrics.ear < thresholds.earThreshold;
  const marAlert = metrics.faceDetected && metrics.mar > thresholds.marThreshold;
  const yawAlert = metrics.faceDetected && Math.abs(metrics.yaw) > thresholds.yawThresholdDeg;
  const pitchAlert = metrics.faceDetected && Math.abs(metrics.pitch) > thresholds.pitchThresholdDeg;
  const rollAlert = metrics.faceDetected && Math.abs(metrics.roll) > thresholds.rollThresholdDeg;
  const headAlert = yawAlert || pitchAlert || rollAlert;

  const earPct = clampPct(machine.earSustainedSec, thresholds.earDurationSec);
  const marPct = clampPct(machine.marSustainedSec, thresholds.marDurationSec);
  const headPct = clampPct(machine.headSustainedSec, thresholds.headDurationSec);

  return (
    <section aria-label="Live driver telemetry and alarm reset" className="space-y-3">
      {/* Live Telemetry Strip */}
      <div className="rounded-2xl bg-[#0B0D12] border border-white/10 p-3.5 sm:p-4">
        <div className="grid grid-cols-2 sm:grid-cols-3 gap-x-4 gap-y-3.5">
          {/* EAR */}
          <div className="space-y-1.5">
            <div className="flex items-baseline justify-between gap-2">
              <span className="text-xs font-medium text-zinc-400">EAR</span>
              <span className="text-[11px] text-zinc-500 telemetry-num">
                &lt;{thresholds.earThreshold.toFixed(2)} · {thresholds.earDurationSec.toFixed(1)}s
              </span>
            </div>
            <div className="flex items-baseline justify-between">
              <span
                className={`telemetry-num text-xl font-semibold ${
                  earAlert ? 'text-amber-400' : 'text-zinc-100'
                }`}
              >
                {metrics.faceDetected ? metrics.ear.toFixed(2) : '--'}
              </span>
              {earPct > 0 && (
                <span className="telemetry-num text-[11px] text-amber-400">
                  {machine.earSustainedSec.toFixed(1)}s
                </span>
              )}
            </div>
            <div className="h-1 w-full rounded-full bg-zinc-900 overflow-hidden">
              <div
                className={`h-full rounded-full transition-all duration-100 ${
                  earPct >= 75 ? 'bg-red-500' : 'bg-amber-400'
                }`}
                style={{ width: `${earPct}%` }}
              />
            </div>
          </div>

          {/* MAR */}
          <div className="space-y-1.5">
            <div className="flex items-baseline justify-between gap-2">
              <span className="text-xs font-medium text-zinc-400">MAR</span>
              <span className="text-[11px] text-zinc-500 telemetry-num">
                &gt;{thresholds.marThreshold.toFixed(2)} · {thresholds.marDurationSec.toFixed(1)}s
              </span>
            </div>
            <div className="flex items-baseline justify-between">
              <span
                className={`telemetry-num text-xl font-semibold ${
                  marAlert ? 'text-amber-400' : 'text-zinc-100'
                }`}
              >
                {metrics.faceDetected ? metrics.mar.toFixed(2) : '--'}
              </span>
              {marPct > 0 && (
                <span className="telemetry-num text-[11px] text-amber-400">
                  {machine.marSustainedSec.toFixed(1)}s
                </span>
              )}
            </div>
            <div className="h-1 w-full rounded-full bg-zinc-900 overflow-hidden">
              <div
                className={`h-full rounded-full transition-all duration-100 ${
                  marPct >= 75 ? 'bg-red-500' : 'bg-amber-400'
                }`}
                style={{ width: `${marPct}%` }}
              />
            </div>
          </div>

          {/* Warnings Counter */}
          <div className="col-span-2 sm:col-span-1 space-y-1.5">
            <div className="flex items-baseline justify-between gap-2">
              <span className="text-xs font-medium text-zinc-400">Warnings</span>
              <span className="text-[11px] text-zinc-500 telemetry-num">
                {machine.cooldownRemainingSec > 0
                  ? `Cooldown ${machine.cooldownRemainingSec.toFixed(1)}s`
                  : `${thresholds.preset[0].toUpperCase()}${thresholds.preset.slice(1)}`}
              </span>
            </div>
            <div className="flex items-center justify-between gap-2">
              <span
                className={`telemetry-num text-xl font-semibold ${
                  machine.warningCount >= 3
                    ? 'text-red-400'
                    : machine.warningCount > 0
                      ? 'text-amber-400'
                      : 'text-emerald-400'
                }`}
              >
                {machine.warningCount} / 3
              </span>
              <div className="flex items-center gap-1.5" aria-hidden="true">
                {[1, 2, 3].map((idx) => (
                  <span
                    key={idx}
                    className={`h-2 w-5 rounded-sm transition-colors ${
                      machine.warningCount >= idx
                        ? machine.warningCount >= 3
                          ? 'bg-red-500'
                          : 'bg-amber-400'
                        : 'bg-zinc-800'
                    }`}
                  />
                ))}
              </div>
            </div>
            <div className="h-1 w-full rounded-full bg-zinc-900 overflow-hidden">
              <div
                className={`h-full rounded-full transition-all duration-200 ${
                  machine.warningCount >= 3 ? 'bg-red-500' : 'bg-amber-400'
                }`}
                style={{ width: `${(machine.warningCount / 3) * 100}%` }}
              />
            </div>
          </div>
        </div>

        {/* Hairline Divider + Head Pose Angles (Yaw / Pitch / Roll) */}
        <div className="mt-3.5 pt-3 border-t border-white/8 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-4 sm:gap-6 flex-wrap">
            <div className="flex items-baseline gap-1.5">
              <span className="text-xs text-zinc-500">Yaw</span>
              <span
                className={`telemetry-num text-sm font-medium ${
                  yawAlert ? 'text-amber-400' : 'text-zinc-200'
                }`}
              >
                {metrics.faceDetected ? `${metrics.yaw >= 0 ? '+' : ''}${metrics.yaw.toFixed(0)}°` : '--'}
              </span>
              <span className="text-[11px] text-zinc-600 telemetry-num">±{thresholds.yawThresholdDeg}°</span>
            </div>

            <div className="flex items-baseline gap-1.5">
              <span className="text-xs text-zinc-500">Pitch</span>
              <span
                className={`telemetry-num text-sm font-medium ${
                  pitchAlert ? 'text-amber-400' : 'text-zinc-200'
                }`}
              >
                {metrics.faceDetected ? `${metrics.pitch >= 0 ? '+' : ''}${metrics.pitch.toFixed(0)}°` : '--'}
              </span>
              <span className="text-[11px] text-zinc-600 telemetry-num">±{thresholds.pitchThresholdDeg}°</span>
            </div>

            <div className="flex items-baseline gap-1.5">
              <span className="text-xs text-zinc-500">Roll</span>
              <span
                className={`telemetry-num text-sm font-medium ${
                  rollAlert ? 'text-amber-400' : 'text-zinc-200'
                }`}
              >
                {metrics.faceDetected ? `${metrics.roll >= 0 ? '+' : ''}${metrics.roll.toFixed(0)}°` : '--'}
              </span>
              <span className="text-[11px] text-zinc-600 telemetry-num">±{thresholds.rollThresholdDeg}°</span>
            </div>
          </div>

          {headAlert && (
            <span className="telemetry-num text-xs text-amber-400">
              Tilt {machine.headSustainedSec.toFixed(1)}s / {thresholds.headDurationSec.toFixed(1)}s ({Math.round(headPct)}%)
            </span>
          )}
        </div>
      </div>

      {/* Acknowledge & Reset Button */}
      <button
        type="button"
        disabled={isNormal}
        onClick={onAcknowledgeReset}
        className={`w-full min-h-[52px] px-5 rounded-2xl font-display text-sm sm:text-base font-semibold tracking-tight flex items-center justify-center gap-2.5 transition-all active:scale-[0.985] ${
          isAlarm
            ? 'bg-red-600 hover:bg-red-500 text-white animate-alarm-ring cursor-pointer'
            : !isNormal
              ? 'bg-amber-500 hover:bg-amber-400 text-black cursor-pointer'
              : 'bg-[#0B0D12] border border-white/10 text-zinc-500 cursor-not-allowed'
        }`}
      >
        {isNormal ? (
          <>
            <CheckCircle2 className="h-4.5 w-4.5 text-emerald-500/70 shrink-0" />
            <span className="whitespace-nowrap">Acknowledge &amp; Reset</span>
            <span className="text-xs font-sans font-normal text-zinc-500 hidden sm:inline">
              · Standby in Normal
            </span>
          </>
        ) : (
          <>
            <RotateCcw className="h-4.5 w-4.5 shrink-0" />
            <span className="whitespace-nowrap">
              {isAlarm ? 'Acknowledge & Reset Alarm' : 'Acknowledge & Reset'}
            </span>
            {isAlarm && autoSosCountdownSec !== null && (
              <span className="telemetry-num text-xs bg-black/30 px-2 py-0.5 rounded-md">
                SOS {autoSosCountdownSec}s
              </span>
            )}
          </>
        )}
      </button>
    </section>
  );
}
