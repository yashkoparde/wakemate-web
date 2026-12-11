import { useEffect, useRef } from 'react';
import { Camera, CameraOff, Crosshair, RefreshCw, SlidersHorizontal } from 'lucide-react';
import type { FaceMetrics, Point2D, ScreeningState, TestOverrideMode } from '../types';

interface CameraScreeningCardProps {
  videoRef: React.RefObject<HTMLVideoElement | null>;
  cameraActive: boolean;
  cameraError: string | null;
  modelReady: boolean;
  state: ScreeningState;
  metrics: FaceMetrics;
  alertMessage: string | null;
  autoSosCountdownSec: number | null;
  testOverride: TestOverrideMode;
  onSetTestOverride: (mode: TestOverrideMode) => void;
  onRetryCamera: () => void;
  onCalibratePose: () => void;
  showTestBar: boolean;
  onToggleTestBar: () => void;
}

const STATE_STROKE_COLOR: Record<ScreeningState, string> = {
  NORMAL: '#34d399',
  WARNING: '#fbbf24',
  ALARM: '#ef4444',
  CAMERA_OFF: '#ef4444',
};

function drawClosedContour(
  ctx: CanvasRenderingContext2D,
  points: Point2D[],
  width: number,
  height: number,
  strokeStyle: string,
  lineWidth: number,
  fillStyle?: string
) {
  if (points.length < 3) return;
  ctx.beginPath();
  points.forEach((pt, idx) => {
    // Mirror X coordinate to match mirrored front-camera preview
    const x = (1 - pt.x) * width;
    const y = pt.y * height;
    if (idx === 0) ctx.moveTo(x, y);
    else ctx.lineTo(x, y);
  });
  ctx.closePath();
  if (fillStyle) {
    ctx.fillStyle = fillStyle;
    ctx.fill();
  }
  ctx.strokeStyle = strokeStyle;
  ctx.lineWidth = lineWidth;
  ctx.stroke();
}

export function CameraScreeningCard({
  videoRef,
  cameraActive,
  cameraError,
  modelReady,
  state,
  metrics,
  alertMessage,
  autoSosCountdownSec,
  testOverride,
  onSetTestOverride,
  onRetryCamera,
  onCalibratePose,
  showTestBar,
  onToggleTestBar,
}: CameraScreeningCardProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  // Draw minimal eyes + mouth + subtle face framing landmark overlay
  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    const targetW = Math.max(1, Math.round(rect.width * dpr));
    const targetH = Math.max(1, Math.round(rect.height * dpr));
    if (canvas.width !== targetW || canvas.height !== targetH) {
      canvas.width = targetW;
      canvas.height = targetH;
    }

    ctx.clearRect(0, 0, canvas.width, canvas.height);
    if (!metrics.faceDetected) return;

    const stroke = STATE_STROKE_COLOR[state];
    const fillSoft =
      state === 'NORMAL'
        ? 'rgba(52, 211, 153, 0.14)'
        : state === 'WARNING'
          ? 'rgba(251, 191, 36, 0.18)'
          : 'rgba(239, 68, 68, 0.22)';

    // Subtle face oval silhouette guide
    if (metrics.faceOvalPoints.length > 0) {
      drawClosedContour(ctx, metrics.faceOvalPoints, canvas.width, canvas.height, `${stroke}38`, 1.2 * dpr);
    }

    // Minimal high-precision eyes & mouth landmark overlay
    drawClosedContour(ctx, metrics.leftEyePoints, canvas.width, canvas.height, stroke, 2 * dpr, fillSoft);
    drawClosedContour(ctx, metrics.rightEyePoints, canvas.width, canvas.height, stroke, 2 * dpr, fillSoft);
    drawClosedContour(ctx, metrics.mouthPoints, canvas.width, canvas.height, stroke, 1.8 * dpr, fillSoft);

    // Draw crisp landmark vertices on eyes for immediate tracking confirmation
    ctx.fillStyle = stroke;
    for (const pt of [...metrics.leftEyePoints, ...metrics.rightEyePoints]) {
      const x = (1 - pt.x) * canvas.width;
      const y = pt.y * canvas.height;
      ctx.beginPath();
      ctx.arc(x, y, 1.8 * dpr, 0, Math.PI * 2);
      ctx.fill();
    }
  }, [metrics, state]);

  const borderTone =
    state === 'ALARM' || state === 'CAMERA_OFF'
      ? 'border-red-500/60'
      : state === 'WARNING'
        ? 'border-amber-400/50'
        : 'border-white/10';

  const bannerTone =
    state === 'ALARM' || state === 'CAMERA_OFF'
      ? 'bg-red-950/90 border-red-500/50 text-red-50'
      : 'bg-amber-950/90 border-amber-400/50 text-amber-50';

  return (
    <section
      aria-label="Front camera driver screening"
      className={`relative overflow-hidden rounded-2xl bg-[#07080B] border ${borderTone} transition-colors duration-200`}
    >
      {/* 16:10 / responsive cockpit viewport */}
      <div className="relative aspect-[16/10] sm:aspect-[16/9] w-full bg-black overflow-hidden">
        <video
          ref={videoRef}
          autoPlay
          playsInline
          muted
          className={`h-full w-full object-cover scale-x-[-1] transition-opacity duration-300 ${
            cameraActive && testOverride === 'none' ? 'opacity-100' : 'opacity-20'
          }`}
        />

        {/* Landmark Canvas Overlay */}
        <canvas
          ref={canvasRef}
          className="pointer-events-none absolute inset-0 h-full w-full"
        />

        {/* Top Scrim & Compact Camera Metadata + Quick Actions */}
        <div className="pointer-events-none absolute inset-x-0 top-0 h-20 bg-gradient-to-b from-black/80 via-black/35 to-transparent" />
        <div className="absolute inset-x-0 top-0 flex items-center justify-between px-3.5 py-2.5 gap-2">
          <div className="flex items-center gap-2 text-xs text-zinc-200 min-w-0">
            <span className="font-medium truncate">
              {testOverride !== 'none'
                ? 'Sensor Drill Active'
                : cameraActive
                  ? 'Front Camera'
                  : 'Camera Standby'}
            </span>
            <span aria-hidden="true" className="text-zinc-500">·</span>
            <span className="telemetry-num text-zinc-300 whitespace-nowrap">
              {metrics.fps > 0 ? `${metrics.fps} FPS` : '-- FPS'}
            </span>
            <span aria-hidden="true" className="text-zinc-500 hidden sm:inline">·</span>
            <span className="text-zinc-400 hidden sm:inline whitespace-nowrap">
              {modelReady ? '468 Landmarks' : 'Vision Standby'}
            </span>
          </div>

          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={onCalibratePose}
              title="Zero head-pose angles to current seating position"
              className="min-h-[36px] px-2.5 rounded-lg bg-black/70 hover:bg-zinc-900 border border-white/15 text-xs font-medium text-zinc-200 flex items-center gap-1.5 backdrop-blur-md transition-colors whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Crosshair className="h-3.5 w-3.5 text-zinc-300" />
              <span className="hidden sm:inline">Zero Pose</span>
            </button>
            <button
              type="button"
              onClick={onToggleTestBar}
              title="Toggle sensor calibration drills"
              className={`min-h-[36px] px-2.5 rounded-lg border text-xs font-medium flex items-center gap-1.5 backdrop-blur-md transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                showTestBar || testOverride !== 'none'
                  ? 'bg-emerald-500/20 border-emerald-400/50 text-emerald-200'
                  : 'bg-black/70 hover:bg-zinc-900 border-white/15 text-zinc-200'
              }`}
            >
              <SlidersHorizontal className="h-3.5 w-3.5" />
              <span>Test</span>
            </button>
          </div>
        </div>

        {/* Camera Fallback / Permission Prompt Overlay when no real webcam stream & no test drill */}
        {!cameraActive && testOverride === 'none' && (
          <div className="absolute inset-0 flex flex-col items-center justify-center px-6 text-center bg-black/75">
            <div className="h-12 w-12 rounded-2xl bg-zinc-900 border border-white/10 flex items-center justify-center mb-3">
              <CameraOff className="h-6 w-6 text-zinc-400" />
            </div>
            <p className="text-sm font-medium text-zinc-100">
              {cameraError || 'Front camera permission required for live vision'}
            </p>
            <p className="text-xs text-zinc-400 mt-1 max-w-xs">
              Grant camera access for 24–30 FPS MediaPipe eye &amp; head screening, or run a sensor drill below to verify alerts.
            </p>
            <div className="mt-4 flex flex-wrap items-center justify-center gap-2">
              <button
                type="button"
                onClick={onRetryCamera}
                className="min-h-[44px] px-4 rounded-xl bg-white text-black text-xs font-semibold flex items-center gap-2 hover:bg-zinc-200 transition-colors cursor-pointer whitespace-nowrap"
              >
                <Camera className="h-4 w-4" />
                Enable Camera
              </button>
              <button
                type="button"
                onClick={() => onSetTestOverride('drowsy_eyes')}
                className="min-h-[44px] px-4 rounded-xl bg-zinc-900 border border-white/15 text-zinc-100 text-xs font-medium hover:bg-zinc-800 transition-colors cursor-pointer whitespace-nowrap"
              >
                Run Drowsiness Drill
              </button>
            </div>
          </div>
        )}

        {/* Bottom Scrim & Floating Alert Banner when WARNING, ALARM, or CAMERA_OFF */}
        {(state === 'WARNING' || state === 'ALARM' || state === 'CAMERA_OFF') && alertMessage && (
          <div className="absolute inset-x-3 bottom-3 z-10">
            <div
              role="alert"
              className={`rounded-xl border px-3.5 py-2.5 backdrop-blur-md shadow-xl flex items-center justify-between gap-3 ${bannerTone}`}
            >
              <div className="min-w-0">
                <div className="flex items-center gap-2 text-xs font-semibold tracking-wide">
                  <span>{state === 'CAMERA_OFF' ? 'CAMERA OFF' : state}</span>
                  {autoSosCountdownSec !== null && state === 'ALARM' && (
                    <>
                      <span aria-hidden="true">·</span>
                      <span className="telemetry-num text-red-200">
                        Auto-SOS in {autoSosCountdownSec}s
                      </span>
                    </>
                  )}
                </div>
                <p className="text-xs sm:text-sm opacity-95 mt-0.5 leading-snug">{alertMessage}</p>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Collapsible Sensor Calibration / Bench Test Bar */}
      {showTestBar && (
        <div className="border-t border-white/10 bg-[#0B0D12] px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-1.5 flex-wrap">
            {(
              [
                { id: 'none', label: 'Live Feed' },
                { id: 'drowsy_eyes', label: 'Close Eyes (EAR)' },
                { id: 'yawn', label: 'Yawn (MAR)' },
                { id: 'head_tilt', label: 'Head Tilt' },
                { id: 'camera_off', label: 'Occlude Camera' },
              ] as Array<{ id: TestOverrideMode; label: string }>
            ).map((item) => {
              const active = testOverride === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => onSetTestOverride(item.id)}
                  className={`min-h-[36px] px-3 rounded-lg text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer ${
                    active
                      ? 'bg-zinc-100 text-black'
                      : 'bg-zinc-900 text-zinc-300 hover:text-white border border-white/10'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </div>
          {!cameraActive && (
            <button
              type="button"
              onClick={onRetryCamera}
              className="min-h-[36px] px-2.5 text-xs text-zinc-400 hover:text-white flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              <RefreshCw className="h-3.5 w-3.5" />
              Retry Camera
            </button>
          )}
        </div>
      )}
    </section>
  );
}
