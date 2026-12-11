import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Activity,
  Bluetooth,
  Clock,
  Cpu,
  PhoneCall,
  Settings,
  Usb,
} from 'lucide-react';
import type {
  EmergencyContact,
  FaceMetrics,
  GeoCoords,
  InitChecklistItem,
  PullOverSpot,
  ScreeningState,
  TestOverrideMode,
  TripEvent,
  TripEventType,
  TripRecord,
  WakeMateSettings,
} from './types';
import { WakeMateVisionEngine } from './lib/visionEngine';
import {
  createInitialMachineState,
  resetStateMachine,
  SENSITIVITY_PRESETS,
  stepStateMachine,
  type StateMachineSnapshot,
} from './lib/stateMachine';
import { alertEngine } from './lib/alerts';
import { hardwareLink, type HardwareState } from './lib/hardwareLink';
import { fetchPullOverSpotsWithin1Km, haversineMeters } from './lib/overpass';
import {
  getPrimaryContact,
  loadSettings,
  loadTripHistory,
  saveSettings,
  saveTripHistory,
} from './lib/storage';
import { SplashScreen } from './components/SplashScreen';
import { CameraScreeningCard } from './components/CameraScreeningCard';
import { TelemetryAndResetPanel } from './components/TelemetryAndResetPanel';
import { PullOverMapCard } from './components/PullOverMapCard';
import { SosModal } from './components/SosModal';
import { HardwareModal } from './components/HardwareModal';
import { TripHistoryView } from './components/TripHistoryView';
import { SettingsView } from './components/SettingsView';

type ActiveTab = 'live' | 'trips' | 'settings';

const DEFAULT_FALLBACK_COORDS: GeoCoords = {
  lat: 12.9716,
  lng: 77.5946,
  source: 'fallback',
  updatedAt: Date.now(),
};

const EMPTY_METRICS: FaceMetrics = {
  faceDetected: false,
  ear: 0,
  mar: 0,
  yaw: 0,
  pitch: 0,
  roll: 0,
  fps: 0,
  leftEyePoints: [],
  rightEyePoints: [],
  mouthPoints: [],
  faceOvalPoints: [],
  timestamp: 0,
};

const STATE_UI: Record<
  ScreeningState,
  { label: string; dotClass: string; textClass: string }
> = {
  NORMAL: {
    label: 'NORMAL',
    dotClass: 'bg-emerald-400 shadow-[0_0_8px_rgba(52,211,153,0.8)]',
    textClass: 'text-emerald-400',
  },
  WARNING: {
    label: 'WARNING',
    dotClass: 'bg-amber-400 shadow-[0_0_8px_rgba(251,191,36,0.85)]',
    textClass: 'text-amber-400',
  },
  ALARM: {
    label: 'ALARM',
    dotClass: 'bg-red-500 animate-pulse shadow-[0_0_10px_rgba(239,68,68,0.95)]',
    textClass: 'text-red-400',
  },
  CAMERA_OFF: {
    label: 'CAMERA_OFF',
    dotClass: 'bg-red-500 shadow-[0_0_10px_rgba(239,68,68,0.95)]',
    textClass: 'text-red-400',
  },
};

export default function App() {
  // Splash & sequential initialization state
  const [showSplash, setShowSplash] = useState(true);
  const [splashFading, setSplashFading] = useState(false);
  const [initProgress, setInitProgress] = useState(8);
  const [initSteps, setInitSteps] = useState<InitChecklistItem[]>([
    { id: 'camera', label: 'Camera Permission', detail: 'Requesting front-facing video stream', status: 'pending' },
    { id: 'model', label: 'ML Face Landmarker', detail: '468 facial landmarks + head pose matrix', status: 'pending' },
    { id: 'location', label: 'Live GPS Location', detail: 'Acquiring coordinates for 1 km pull-over search', status: 'pending' },
    { id: 'arduino', label: 'Arduino Hardware Link', detail: 'Checking paired USB OTG / BLE devices', status: 'pending' },
  ]);

  // Navigation & overlay sheets
  const [activeTab, setActiveTab] = useState<ActiveTab>('live');
  const [mapExpanded, setMapExpanded] = useState(false);
  const [sosModalOpen, setSosModalOpen] = useState(false);
  const [sosTriggeredByAuto, setSosTriggeredByAuto] = useState(false);
  const [hardwareModalOpen, setHardwareModalOpen] = useState(false);
  const [showTestBar, setShowTestBar] = useState(false);

  // Settings & Trip History
  const [settings, setSettings] = useState<WakeMateSettings>(() => loadSettings());
  const [trips, setTrips] = useState<TripRecord[]>(() => loadTripHistory());
  const [activeTripStartedAt, setActiveTripStartedAt] = useState<number>(() => Date.now());
  const [activeTripWarnings, setActiveTripWarnings] = useState(0);
  const [activeTripAlarms, setActiveTripAlarms] = useState(0);
  const [activeTripSos, setActiveTripSos] = useState(0);
  const [activeTripEvents, setActiveTripEvents] = useState<TripEvent[]>([]);

  // Vision & Camera refs/state
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const visionRef = useRef<WakeMateVisionEngine | null>(null);
  const [cameraActive, setCameraActive] = useState(false);
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [modelReady, setModelReady] = useState(false);
  const [testOverride, setTestOverride] = useState<TestOverrideMode>('none');

  // Detection & State Machine
  const [metrics, setMetrics] = useState<FaceMetrics>(EMPTY_METRICS);
  const [machine, setMachine] = useState<StateMachineSnapshot>(() => createInitialMachineState());
  const machineRef = useRef<StateMachineSnapshot>(machine);
  const settingsRef = useRef<WakeMateSettings>(settings);
  const testOverrideRef = useRef<TestOverrideMode>(testOverride);
  const cameraActiveRef = useRef<boolean>(cameraActive);

  // Auto-SOS Countdown
  const [autoSosCountdownSec, setAutoSosCountdownSec] = useState<number | null>(null);
  const autoSosFiredForAlarmRef = useRef<number | null>(null);

  // Hardware Link State
  const [hardware, setHardware] = useState<HardwareState>(() => hardwareLink.getState());

  // GPS & Overpass Pull-Over Spots
  const [coords, setCoords] = useState<GeoCoords>(DEFAULT_FALLBACK_COORDS);
  const [spots, setSpots] = useState<PullOverSpot[]>([]);
  const [selectedSpotId, setSelectedSpotId] = useState<string | null>(null);
  const [loadingSpots, setLoadingSpots] = useState(false);
  const [spotsSource, setSpotsSource] = useState<'overpass' | 'fallback'>('overpass');
  const lastOverpassCoordsRef = useRef<{ lat: number; lng: number } | null>(null);

  useEffect(() => {
    machineRef.current = machine;
  }, [machine]);

  useEffect(() => {
    settingsRef.current = settings;
    saveSettings(settings);
  }, [settings]);

  useEffect(() => {
    testOverrideRef.current = testOverride;
  }, [testOverride]);

  useEffect(() => {
    cameraActiveRef.current = cameraActive;
  }, [cameraActive]);

  const primaryContact = useMemo(() => getPrimaryContact(settings.contacts), [settings.contacts]);
  const thresholds = SENSITIVITY_PRESETS[settings.sensitivity];

  const appendTripEvent = useCallback((type: TripEventType, detail: string) => {
    const entry: TripEvent = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      timestamp: Date.now(),
      type,
      detail,
    };
    setActiveTripEvents((prev) => [entry, ...prev].slice(0, 120));
    if (type === 'WARNING') setActiveTripWarnings((n) => n + 1);
    if (type === 'ALARM') setActiveTripAlarms((n) => n + 1);
    if (type === 'SOS' || type === 'AUTO_SOS') setActiveTripSos((n) => n + 1);
  }, []);

  const updateInitStep = useCallback(
    (id: InitChecklistItem['id'], status: InitChecklistItem['status'], detail: string) => {
      setInitSteps((prev) => prev.map((s) => (s.id === id ? { ...s, status, detail } : s)));
    },
    []
  );

  // Camera starter (usable both at Splash and via Retry button)
  const startFrontCamera = useCallback(async (): Promise<boolean> => {
    if (!navigator.mediaDevices?.getUserMedia) {
      setCameraError('Browser camera API unavailable in this environment');
      setCameraActive(false);
      return false;
    }

    try {
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
      }
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          facingMode: 'user',
          width: { ideal: 640 },
          height: { ideal: 480 },
          frameRate: { ideal: 30, min: 24 },
        },
        audio: false,
      });
      streamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
        await videoRef.current.play().catch(() => {});
      }
      setCameraActive(true);
      setCameraError(null);
      return true;
    } catch (err) {
      const msg =
        err instanceof Error && err.name === 'NotAllowedError'
          ? 'Camera access was denied. Enable camera permission to run live eye screening.'
          : 'Front camera not detected. Attach a webcam or run a sensor drill.';
      setCameraError(msg);
      setCameraActive(false);
      return false;
    }
  }, []);

  // Re-attach live MediaStream to <video> whenever returning to the Live tab
  useEffect(() => {
    if (activeTab === 'live' && videoRef.current && streamRef.current) {
      if (videoRef.current.srcObject !== streamRef.current) {
        videoRef.current.srcObject = streamRef.current;
        videoRef.current.play().catch(() => {});
      }
    }
  }, [activeTab]);

  // Overpass pull-over loader
  const loadPullOverSpots = useCallback(async (lat: number, lng: number, force = false) => {
    if (
      !force &&
      lastOverpassCoordsRef.current &&
      haversineMeters(lastOverpassCoordsRef.current.lat, lastOverpassCoordsRef.current.lng, lat, lng) < 250
    ) {
      return;
    }
    lastOverpassCoordsRef.current = { lat, lng };
    setLoadingSpots(true);
    const result = await fetchPullOverSpotsWithin1Km(lat, lng);
    setSpots(result.spots);
    setSpotsSource(result.source);
    setSelectedSpotId((prev) =>
      prev && result.spots.some((s) => s.id === prev) ? prev : (result.spots[0]?.id ?? null)
    );
    setLoadingSpots(false);
  }, []);

  // Acknowledge & Reset handler (shared between in-app button & physical Arduino Pin 2 RESET\n)
  const handleAcknowledgeReset = useCallback(
    (source: 'app' | 'arduino' = 'app') => {
      alertEngine.silenceAll();
      setTestOverride('none');
      const transition = resetStateMachine(source);
      machineRef.current = transition.snapshot;
      setMachine(transition.snapshot);
      setAutoSosCountdownSec(null);
      autoSosFiredForAlarmRef.current = null;
      if (transition.hardwareCommand) {
        void hardwareLink.sendCommand(transition.hardwareCommand);
      }
      if (transition.eventToLog) {
        appendTripEvent(transition.eventToLog.type, transition.eventToLog.detail);
      }
    },
    [appendTripEvent]
  );

  // Subscribe to Arduino Hardware Link & physical Pin 2 RESET\n
  useEffect(() => {
    const unsubState = hardwareLink.subscribe(setHardware);
    const unsubReset = hardwareLink.onPhysicalReset(() => {
      handleAcknowledgeReset('arduino');
    });
    return () => {
      unsubState();
      unsubReset();
    };
  }, [handleAcknowledgeReset]);

  // Sequential Splash Initialization: Camera -> ML Face Landmarker -> GPS -> Arduino Auto-Reconnect
  useEffect(() => {
    let cancelled = false;
    let watchId: number | null = null;

    const finishSplash = () => {
      if (cancelled) return;
      setInitProgress(100);
      window.setTimeout(() => {
        if (cancelled) return;
        setSplashFading(true);
        window.setTimeout(() => {
          if (!cancelled) setShowSplash(false);
        }, 420);
      }, 320);
    };

    const runInit = async () => {
      // 1. Camera Permission
      updateInitStep('camera', 'loading', 'Requesting front camera permission...');
      setInitProgress(18);
      const camOk = await startFrontCamera();
      if (cancelled) return;
      updateInitStep(
        'camera',
        camOk ? 'ready' : 'fallback',
        camOk ? 'Front camera streaming (30 FPS target)' : 'Standby — sensor drills available'
      );
      setInitProgress(38);

      // 2. ML Face Landmarker Model
      updateInitStep('model', 'loading', 'Loading MediaPipe Face Landmarker...');
      const engine = new WakeMateVisionEngine();
      visionRef.current = engine;
      const modelOk = await engine.initialize();
      if (cancelled) return;
      setModelReady(modelOk);
      updateInitStep(
        'model',
        modelOk ? 'ready' : 'fallback',
        modelOk ? '468 landmarks + transformation matrix ready' : 'Offline fallback ready'
      );
      setInitProgress(65);

      // 3. Location Permission + Live GPS Watch
      updateInitStep('location', 'loading', 'Requesting high-accuracy GPS fix...');
      const acquiredCoords = await new Promise<GeoCoords>((resolve) => {
        if (!navigator.geolocation) {
          resolve(DEFAULT_FALLBACK_COORDS);
          return;
        }
        const safetyTimeout = window.setTimeout(() => resolve(DEFAULT_FALLBACK_COORDS), 4500);
        navigator.geolocation.getCurrentPosition(
          (pos) => {
            window.clearTimeout(safetyTimeout);
            resolve({
              lat: pos.coords.latitude,
              lng: pos.coords.longitude,
              accuracy: pos.coords.accuracy,
              speedKmh: pos.coords.speed !== null ? pos.coords.speed * 3.6 : null,
              heading: pos.coords.heading,
              source: 'gps',
              updatedAt: Date.now(),
            });
          },
          () => {
            window.clearTimeout(safetyTimeout);
            resolve(DEFAULT_FALLBACK_COORDS);
          },
          { enableHighAccuracy: true, timeout: 4000, maximumAge: 10000 }
        );
      });

      if (cancelled) return;
      setCoords(acquiredCoords);
      void loadPullOverSpots(acquiredCoords.lat, acquiredCoords.lng, true);

      updateInitStep(
        'location',
        acquiredCoords.source === 'gps' ? 'ready' : 'fallback',
        acquiredCoords.source === 'gps'
          ? `GPS locked (${acquiredCoords.lat.toFixed(4)}, ${acquiredCoords.lng.toFixed(4)})`
          : 'Location restricted — using reference coordinates'
      );
      setInitProgress(84);

      // Continuous GPS watch for real-time vehicle tracking & distance updates
      if (navigator.geolocation) {
        watchId = navigator.geolocation.watchPosition(
          (pos) => {
            const next: GeoCoords = {
              lat: pos.coords.latitude,
              lng: pos.coords.longitude,
              accuracy: pos.coords.accuracy,
              speedKmh: pos.coords.speed !== null ? pos.coords.speed * 3.6 : null,
              heading: pos.coords.heading,
              source: 'gps',
              updatedAt: Date.now(),
            };
            setCoords(next);
            setSpots((prev) =>
              prev.map((s) => ({
                ...s,
                distanceMeters: haversineMeters(next.lat, next.lng, s.lat, s.lng),
              }))
            );
            void loadPullOverSpots(next.lat, next.lng, false);
          },
          () => {
            // Keep existing coordinates quietly
          },
          { enableHighAccuracy: true, maximumAge: 5000, timeout: 10000 }
        );
      }

      // 4. Auto-connect last paired Arduino (USB OTG Serial)
      updateInitStep('arduino', 'loading', 'Scanning paired USB / BLE Arduino...');
      const hwResult = await hardwareLink.tryAutoReconnect();
      if (cancelled) return;
      updateInitStep(
        'arduino',
        hwResult.connected ? 'ready' : 'fallback',
        hwResult.connected ? hwResult.label : 'Ready — tap Arduino status in top bar to connect'
      );

      finishSplash();
    };

    void runInit();

    return () => {
      cancelled = true;
      if (watchId !== null && navigator.geolocation) {
        navigator.geolocation.clearWatch(watchId);
      }
      visionRef.current?.dispose();
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
      }
      alertEngine.silenceAll();
    };
  }, [loadPullOverSpots, startFrontCamera, updateInitStep]);

  // 24–30 FPS Vision Inference + State Machine Loop
  useEffect(() => {
    let rafId = 0;
    let lastTickMs = performance.now();
    let lastUiCommitMs = 0;

    const loop = (now: number) => {
      rafId = window.requestAnimationFrame(loop);

      const dtMs = now - lastTickMs;
      // Target ~30 FPS (~33ms cadence) to keep battery & CPU smooth
      if (dtMs < 33) return;
      lastTickMs = now;

      const engine = visionRef.current;
      const override = testOverrideRef.current;
      const hasFeed = cameraActiveRef.current || override !== 'none';

      if (!engine || !hasFeed) return;

      const nextMetrics = engine.processFrame(videoRef.current, override);
      const activeSettings = settingsRef.current;
      const activeThresholds = SENSITIVITY_PRESETS[activeSettings.sensitivity];

      const transition = stepStateMachine(
        machineRef.current,
        nextMetrics,
        dtMs / 1000,
        activeThresholds,
        Date.now()
      );

      const prevState = machineRef.current.state;
      machineRef.current = transition.snapshot;

      // Side-effects on state transitions
      if (transition.hardwareCommand) {
        void hardwareLink.sendCommand(transition.hardwareCommand);
      }

      if (transition.eventToLog) {
        appendTripEvent(transition.eventToLog.type, transition.eventToLog.detail);
      }

      if (transition.snapshot.state === 'WARNING' && prevState !== 'WARNING') {
        alertEngine.playWarningBeep(activeSettings.buzzerEnabled);
        alertEngine.vibrate([200, 100, 200], activeSettings.vibrationEnabled);
        if (transition.voicePrompt) {
          alertEngine.speak(transition.voicePrompt, activeSettings.voiceAlertsEnabled, false);
        }
      } else if (transition.snapshot.state === 'ALARM' && prevState !== 'ALARM') {
        alertEngine.startContinuousAlarm(activeSettings.buzzerEnabled);
        alertEngine.vibrate([450, 150, 450, 150, 450], activeSettings.vibrationEnabled);
        if (transition.voicePrompt) {
          alertEngine.speak(transition.voicePrompt, activeSettings.voiceAlertsEnabled, true);
        }
      } else if (transition.snapshot.state === 'CAMERA_OFF' && prevState !== 'CAMERA_OFF') {
        alertEngine.vibrate(180, activeSettings.vibrationEnabled);
        if (transition.voicePrompt) {
          alertEngine.speak(transition.voicePrompt, activeSettings.voiceAlertsEnabled, false);
        }
      }

      // Commit React UI updates smoothly (~18-20 Hz for metrics + immediate on state change)
      if (now - lastUiCommitMs >= 50 || prevState !== transition.snapshot.state) {
        lastUiCommitMs = now;
        setMetrics(nextMetrics);
        setMachine(transition.snapshot);
      }
    };

    rafId = window.requestAnimationFrame(loop);
    return () => window.cancelAnimationFrame(rafId);
  }, [appendTripEvent]);

  // Auto-SOS Countdown Timer while in ALARM
  useEffect(() => {
    if (machine.state !== 'ALARM' || !settings.autoSosEnabled || !machine.alarmStartedAt) {
      setAutoSosCountdownSec(null);
      return;
    }

    const alarmStamp = machine.alarmStartedAt;
    const tick = () => {
      const elapsedSec = Math.floor((Date.now() - alarmStamp) / 1000);
      const remaining = Math.max(0, settings.autoSosDelaySec - elapsedSec);
      setAutoSosCountdownSec(remaining);

      if (remaining === 0 && autoSosFiredForAlarmRef.current !== alarmStamp) {
        autoSosFiredForAlarmRef.current = alarmStamp;
        setSosTriggeredByAuto(true);
        setSosModalOpen(true);
        appendTripEvent(
          'AUTO_SOS',
          `Auto-SOS triggered after ${settings.autoSosDelaySec}s unacknowledged alarm (${primaryContact.phone})`
        );
        alertEngine.speak(
          'Auto SOS activated. Emergency contact alert is ready to dispatch.',
          settings.voiceAlertsEnabled,
          true
        );
      }
    };

    tick();
    const interval = window.setInterval(tick, 500);
    return () => window.clearInterval(interval);
  }, [
    machine.state,
    machine.alarmStartedAt,
    settings.autoSosEnabled,
    settings.autoSosDelaySec,
    settings.voiceAlertsEnabled,
    primaryContact.phone,
    appendTripEvent,
  ]);

  const handleRelocateGps = () => {
    if (!navigator.geolocation) {
      void loadPullOverSpots(coords.lat, coords.lng, true);
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const next: GeoCoords = {
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
          accuracy: pos.coords.accuracy,
          speedKmh: pos.coords.speed !== null ? pos.coords.speed * 3.6 : null,
          heading: pos.coords.heading,
          source: 'gps',
          updatedAt: Date.now(),
        };
        setCoords(next);
        void loadPullOverSpots(next.lat, next.lng, true);
      },
      () => {
        void loadPullOverSpots(coords.lat, coords.lng, true);
      },
      { enableHighAccuracy: true, timeout: 5000 }
    );
  };

  const handleSaveAndRestartTrip = () => {
    const now = Date.now();
    const record: TripRecord = {
      id: `trip-${now}`,
      startedAt: activeTripStartedAt,
      endedAt: now,
      durationSec: Math.max(1, Math.floor((now - activeTripStartedAt) / 1000)),
      totalWarnings: activeTripWarnings,
      alarmsTriggered: activeTripAlarms,
      sosCount: activeTripSos,
      preset: settings.sensitivity,
      events: activeTripEvents,
    };
    const nextTrips = [record, ...trips];
    setTrips(nextTrips);
    saveTripHistory(nextTrips);

    setActiveTripStartedAt(now);
    setActiveTripWarnings(0);
    setActiveTripAlarms(0);
    setActiveTripSos(0);
    setActiveTripEvents([]);
  };

  const handleDeleteTrip = (id: string) => {
    const next = trips.filter((t) => t.id !== id);
    setTrips(next);
    saveTripHistory(next);
  };

  const handleClearHistory = () => {
    setTrips([]);
    saveTripHistory([]);
  };

  const handleLogSosDispatch = (channel: 'WhatsApp' | 'SMS', contact: EmergencyContact) => {
    appendTripEvent(
      'SOS',
      `SOS dispatched via ${channel} to ${contact.name} (${contact.phone}) at ${coords.lat.toFixed(4)}, ${coords.lng.toFixed(4)}`
    );
  };

  const stateUi = STATE_UI[machine.state];

  const hardwareLabel =
    hardware.mode === 'usb'
      ? 'USB Connected'
      : hardware.mode === 'ble'
        ? 'BLE Connected'
        : hardware.mode === 'virtual'
          ? 'Bench Linked'
          : 'Tap to Connect';

  return (
    <div className="min-h-screen bg-black text-zinc-100 flex flex-col">
      {/* Splash / Initialization Screen (#000000 AMOLED Black) */}
      {showSplash && (
        <SplashScreen
          steps={initSteps}
          progress={initProgress}
          isFadingOut={splashFading}
          onSkip={() => setShowSplash(false)}
        />
      )}

      {/* Top Cockpit App Bar */}
      <header className="sticky top-0 z-30 bg-black/92 backdrop-blur-md border-b border-white/10">
        <div className="max-w-7xl mx-auto px-3.5 sm:px-6 h-14 flex items-center justify-between gap-3">
          {/* Left: Live Telemetry Status Dot + WakeMate Wordmark + Live State */}
          <div className="flex items-center gap-2.5 min-w-0">
            <span
              aria-hidden="true"
              className={`h-2.5 w-2.5 rounded-full shrink-0 ${stateUi.dotClass}`}
            />
            <span className="font-display text-base sm:text-lg font-semibold tracking-tight text-white whitespace-nowrap shrink-0">
              WakeMate
            </span>
            <span aria-hidden="true" className="text-zinc-700">/</span>
            <span className={`telemetry-num text-xs font-semibold tracking-wide whitespace-nowrap ${stateUi.textClass}`}>
              {stateUi.label}
            </span>
          </div>

          {/* Center Desktop Navigation Links */}
          <nav aria-label="Primary navigation" className="hidden lg:flex items-center gap-6 text-sm font-medium">
            {(
              [
                { id: 'live', label: 'Live Screening' },
                { id: 'trips', label: 'Trip History' },
                { id: 'settings', label: 'Settings' },
              ] as Array<{ id: ActiveTab; label: string }>
            ).map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => setActiveTab(item.id)}
                className={`min-h-[40px] border-b-2 transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                  activeTab === item.id
                    ? 'border-emerald-400 text-white'
                    : 'border-transparent text-zinc-400 hover:text-zinc-200'
                }`}
              >
                {item.label}
              </button>
            ))}
          </nav>

          {/* Right: Interactive Arduino Hardware Control + High-Contrast One-Click SOS */}
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => setHardwareModalOpen(true)}
              className={`min-h-[40px] px-2.5 sm:px-3 rounded-xl border text-xs font-medium flex items-center gap-1.5 transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                hardware.mode !== 'disconnected'
                  ? 'bg-emerald-500/12 border-emerald-500/40 text-emerald-300 hover:bg-emerald-500/20'
                  : 'bg-[#0E1016] border-white/12 text-zinc-300 hover:text-white hover:border-white/25'
              }`}
            >
              {hardware.mode === 'usb' ? (
                <Usb className="h-3.5 w-3.5 shrink-0" />
              ) : hardware.mode === 'ble' ? (
                <Bluetooth className="h-3.5 w-3.5 shrink-0" />
              ) : (
                <Cpu className="h-3.5 w-3.5 shrink-0" />
              )}
              <span className="hidden sm:inline">{hardwareLabel}</span>
              <span className="sm:hidden">{hardware.mode === 'disconnected' ? 'Arduino' : hardware.mode.toUpperCase()}</span>
            </button>

            <button
              type="button"
              onClick={() => {
                setSosTriggeredByAuto(false);
                setSosModalOpen(true);
              }}
              className="min-h-[40px] px-3 sm:px-3.5 rounded-xl bg-red-600 hover:bg-red-500 text-white text-xs font-semibold flex items-center gap-1.5 shadow-[0_0_20px_rgba(220,38,38,0.35)] transition-colors active:scale-[0.98] whitespace-nowrap shrink-0 cursor-pointer"
            >
              <PhoneCall className="h-3.5 w-3.5 shrink-0" />
              <span>SOS</span>
              <span className="hidden md:inline telemetry-num text-[11px] opacity-90">
                {primaryContact.phone}
              </span>
            </button>
          </div>
        </div>
      </header>

      {/* Main Content Workspace */}
      <main className="flex-1 w-full max-w-7xl mx-auto px-3.5 sm:px-6 pt-3.5 pb-20 lg:pb-6">
        {activeTab === 'live' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 items-stretch">
            {/* Left / Top Half: Camera Preview + Live Telemetry Strip + Acknowledge & Reset */}
            <div className="lg:col-span-7 flex flex-col gap-3.5">
              <CameraScreeningCard
                videoRef={videoRef}
                cameraActive={cameraActive}
                cameraError={cameraError}
                modelReady={modelReady}
                state={machine.state}
                metrics={metrics}
                alertMessage={machine.alertMessage}
                autoSosCountdownSec={autoSosCountdownSec}
                testOverride={testOverride}
                onSetTestOverride={(mode) => setTestOverride(mode)}
                onRetryCamera={() => {
                  setTestOverride('none');
                  void startFrontCamera();
                }}
                onCalibratePose={() => visionRef.current?.calibrateCurrentPose()}
                showTestBar={showTestBar}
                onToggleTestBar={() => setShowTestBar((v) => !v)}
              />

              <TelemetryAndResetPanel
                metrics={metrics}
                machine={machine}
                thresholds={thresholds}
                autoSosCountdownSec={autoSosCountdownSec}
                onAcknowledgeReset={() => handleAcknowledgeReset('app')}
              />
            </div>

            {/* Right / Bottom Half: Live GPS & 3-Tier Pull-Over Map */}
            <div className="lg:col-span-5 flex flex-col">
              <PullOverMapCard
                coords={coords}
                spots={spots}
                selectedSpotId={selectedSpotId}
                onSelectSpot={setSelectedSpotId}
                loadingSpots={loadingSpots}
                spotsSource={spotsSource}
                expanded={mapExpanded}
                onToggleExpand={() => setMapExpanded((v) => !v)}
                onRelocate={handleRelocateGps}
                onRefreshSpots={() => void loadPullOverSpots(coords.lat, coords.lng, true)}
              />
            </div>
          </div>
        )}

        {activeTab === 'trips' && (
          <div className="max-w-4xl mx-auto">
            <TripHistoryView
              activeTripStartedAt={activeTripStartedAt}
              activeTripWarnings={activeTripWarnings}
              activeTripAlarms={activeTripAlarms}
              activeTripSos={activeTripSos}
              activeTripEvents={activeTripEvents}
              trips={trips}
              onSaveAndRestartTrip={handleSaveAndRestartTrip}
              onDeleteTrip={handleDeleteTrip}
              onClearHistory={handleClearHistory}
            />
          </div>
        )}

        {activeTab === 'settings' && (
          <div className="max-w-3xl mx-auto">
            <SettingsView settings={settings} onUpdateSettings={setSettings} />
          </div>
        )}
      </main>

      {/* Mobile Fixed Bottom Tab Bar (Thumb-Zone Navigation, Compact <= 15% sticky budget) */}
      <nav
        aria-label="Mobile navigation"
        className="lg:hidden fixed bottom-0 inset-x-0 z-30 bg-black/92 backdrop-blur-md border-t border-white/10 pb-safe"
      >
        <div className="grid grid-cols-3 h-14 items-center">
          {(
            [
              { id: 'live', label: 'Screening', icon: Activity },
              { id: 'trips', label: 'Trip Log', icon: Clock },
              { id: 'settings', label: 'Settings', icon: Settings },
            ] as const
          ).map(({ id, label, icon: Icon }) => {
            const active = activeTab === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setActiveTab(id)}
                className={`h-full flex flex-col items-center justify-center gap-0.5 transition-colors cursor-pointer ${
                  active ? 'text-emerald-400' : 'text-zinc-500 hover:text-zinc-300'
                }`}
              >
                <Icon className="h-5 w-5" />
                <span className="text-[11px] font-medium tracking-tight">{label}</span>
              </button>
            );
          })}
        </div>
      </nav>

      {/* Dual-Channel SOS Modal (WhatsApp + SMS Fallback) */}
      <SosModal
        open={sosModalOpen}
        onClose={() => setSosModalOpen(false)}
        state={machine.state}
        coords={coords}
        contacts={settings.contacts}
        triggeredByAutoSos={sosTriggeredByAuto}
        onLogSosDispatch={handleLogSosDispatch}
      />

      {/* Arduino USB OTG / BLE Hardware Modal */}
      <HardwareModal
        open={hardwareModalOpen}
        onClose={() => setHardwareModalOpen(false)}
        hardware={hardware}
      />
    </div>
  );
}
