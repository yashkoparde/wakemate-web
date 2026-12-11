import { useState } from 'react';
import { ChevronDown, ChevronUp, Download, Play, Save, Trash2 } from 'lucide-react';
import type { TripEvent, TripRecord } from '../types';

interface TripHistoryViewProps {
  activeTripStartedAt: number;
  activeTripWarnings: number;
  activeTripAlarms: number;
  activeTripSos: number;
  activeTripEvents: TripEvent[];
  trips: TripRecord[];
  onSaveAndRestartTrip: () => void;
  onDeleteTrip: (id: string) => void;
  onClearHistory: () => void;
}

function formatDuration(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const hrs = Math.floor(s / 3600);
  const mins = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  if (hrs > 0) return `${hrs}h ${mins}m ${rem}s`;
  if (mins > 0) return `${mins}m ${rem}s`;
  return `${rem}s`;
}

function formatTimestamp(ms: number): string {
  return new Date(ms).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
}

function formatDate(ms: number): string {
  return new Date(ms).toLocaleDateString([], {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
  });
}

export function TripHistoryView({
  activeTripStartedAt,
  activeTripWarnings,
  activeTripAlarms,
  activeTripSos,
  activeTripEvents,
  trips,
  onSaveAndRestartTrip,
  onDeleteTrip,
  onClearHistory,
}: TripHistoryViewProps) {
  const [expandedTripId, setExpandedTripId] = useState<string | null>(null);
  const activeDurationSec = Math.max(1, Math.floor((Date.now() - activeTripStartedAt) / 1000));

  const handleExportJson = () => {
    const payload = JSON.stringify(trips, null, 2);
    const blob = new Blob([payload], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = `wakemate-trip-log-${new Date().toISOString().slice(0, 10)}.json`;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="space-y-6">
      {/* Current Active Trip Card */}
      <section className="rounded-2xl bg-[#0B0D12] border border-white/10 p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-display text-lg font-semibold text-white">Active Trip Session</h2>
            <p className="text-xs text-zinc-400 mt-0.5">
              Started {formatDate(activeTripStartedAt)} at {formatTimestamp(activeTripStartedAt)}
            </p>
          </div>
          <button
            type="button"
            onClick={onSaveAndRestartTrip}
            className="min-h-[44px] px-4 rounded-xl bg-zinc-100 hover:bg-white text-black text-xs font-semibold flex items-center gap-2 transition-colors cursor-pointer whitespace-nowrap"
          >
            <Save className="h-4 w-4" />
            Save &amp; Start New Trip
          </button>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 pt-1">
          <div className="rounded-xl bg-black border border-white/8 p-3.5">
            <span className="text-xs text-zinc-500 block">Duration</span>
            <span className="telemetry-num text-xl font-semibold text-white mt-1 block">
              {formatDuration(activeDurationSec)}
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3.5">
            <span className="text-xs text-zinc-500 block">Total Warnings</span>
            <span className="telemetry-num text-xl font-semibold text-amber-400 mt-1 block">
              {activeTripWarnings}
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3.5">
            <span className="text-xs text-zinc-500 block">Alarms Triggered</span>
            <span className="telemetry-num text-xl font-semibold text-red-400 mt-1 block">
              {activeTripAlarms}
            </span>
          </div>
          <div className="rounded-xl bg-black border border-white/8 p-3.5">
            <span className="text-xs text-zinc-500 block">SOS Dispatches</span>
            <span className="telemetry-num text-xl font-semibold text-zinc-100 mt-1 block">
              {activeTripSos}
            </span>
          </div>
        </div>

        {/* Live Events in Current Trip */}
        <div className="pt-2 border-t border-white/8">
          <p className="text-xs font-medium text-zinc-400 mb-2.5">
            Current Session Timeline ({activeTripEvents.length} events)
          </p>
          {activeTripEvents.length === 0 ? (
            <p className="text-xs text-zinc-500">
              No warnings, alarms, or camera-off events logged yet on this drive.
            </p>
          ) : (
            <div className="space-y-2 max-h-48 overflow-y-auto pr-1">
              {activeTripEvents.map((ev) => (
                <div
                  key={ev.id}
                  className="flex items-baseline gap-3 text-xs border-b border-white/5 pb-2 last:border-b-0"
                >
                  <span className="telemetry-num text-zinc-500 shrink-0">
                    {formatTimestamp(ev.timestamp)}
                  </span>
                  <span
                    className={`font-semibold shrink-0 w-20 ${
                      ev.type === 'ALARM' || ev.type === 'SOS' || ev.type === 'AUTO_SOS'
                        ? 'text-red-400'
                        : ev.type === 'WARNING' || ev.type === 'CAMERA_OFF'
                          ? 'text-amber-400'
                          : 'text-emerald-400'
                    }`}
                  >
                    {ev.type}
                  </span>
                  <span className="text-zinc-300">{ev.detail}</span>
                </div>
              ))}
            </div>
          )}
        </div>
      </section>

      {/* Saved Trip History List */}
      <section className="space-y-3">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h2 className="font-display text-lg font-semibold text-white">Saved Trip Logs</h2>
            <p className="text-xs text-zinc-400">
              Stored locally on device · {trips.length} recorded {trips.length === 1 ? 'trip' : 'trips'}
            </p>
          </div>
          {trips.length > 0 && (
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={handleExportJson}
                className="min-h-[40px] px-3 rounded-xl bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-xs font-medium text-zinc-200 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <Download className="h-3.5 w-3.5" />
                Export JSON
              </button>
              <button
                type="button"
                onClick={onClearHistory}
                className="min-h-[40px] px-3 rounded-xl bg-zinc-900 hover:bg-red-950/60 border border-white/10 text-xs font-medium text-zinc-400 hover:text-red-300 flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <Trash2 className="h-3.5 w-3.5" />
                Clear
              </button>
            </div>
          )}
        </div>

        {trips.length === 0 ? (
          <div className="rounded-2xl bg-[#0B0D12] border border-white/10 p-8 text-center">
            <Play className="h-6 w-6 text-zinc-600 mx-auto mb-2" />
            <p className="text-sm font-medium text-zinc-300">No archived trips yet</p>
            <p className="text-xs text-zinc-500 mt-1 max-w-sm mx-auto">
              Tap &ldquo;Save &amp; Start New Trip&rdquo; above to archive your current session with full warning and alarm timestamps.
            </p>
          </div>
        ) : (
          <div className="divide-y divide-white/8 rounded-2xl bg-[#0B0D12] border border-white/10 overflow-hidden">
            {trips.map((trip) => {
              const isOpen = expandedTripId === trip.id;
              return (
                <div key={trip.id} className="p-4">
                  <div className="flex items-center justify-between gap-3">
                    <button
                      type="button"
                      onClick={() => setExpandedTripId(isOpen ? null : trip.id)}
                      className="flex-1 text-left min-h-[44px] flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2 cursor-pointer"
                    >
                      <div>
                        <p className="text-sm font-medium text-white">
                          {formatDate(trip.startedAt)} · {formatTimestamp(trip.startedAt)} – {formatTimestamp(trip.endedAt)}
                        </p>
                        <p className="text-xs text-zinc-400 mt-0.5 telemetry-num">
                          Duration {formatDuration(trip.durationSec)} · Warnings {trip.totalWarnings} · Alarms {trip.alarmsTriggered} · Preset {trip.preset}
                        </p>
                      </div>
                      <div className="flex items-center gap-2 text-xs text-zinc-400 shrink-0">
                        <span>{trip.events.length} events</span>
                        {isOpen ? <ChevronUp className="h-4 w-4" /> : <ChevronDown className="h-4 w-4" />}
                      </div>
                    </button>

                    <button
                      type="button"
                      onClick={() => onDeleteTrip(trip.id)}
                      aria-label="Delete trip record"
                      className="min-h-[44px] min-w-[44px] rounded-xl text-zinc-500 hover:text-red-400 flex items-center justify-center cursor-pointer shrink-0"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  </div>

                  {isOpen && (
                    <div className="mt-3 pt-3 border-t border-white/8 space-y-2">
                      {trip.events.length === 0 ? (
                        <p className="text-xs text-zinc-500">Clean drive — zero incidents logged.</p>
                      ) : (
                        trip.events.map((ev) => (
                          <div key={ev.id} className="flex items-baseline gap-3 text-xs">
                            <span className="telemetry-num text-zinc-500 shrink-0">
                              {formatTimestamp(ev.timestamp)}
                            </span>
                            <span className="font-semibold text-zinc-200 shrink-0 w-20">{ev.type}</span>
                            <span className="text-zinc-400">{ev.detail}</span>
                          </div>
                        ))
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}
