import { Check, AlertCircle, Loader2, ShieldAlert } from 'lucide-react';
import type { InitChecklistItem } from '../types';

interface SplashScreenProps {
  steps: InitChecklistItem[];
  progress: number;
  isFadingOut: boolean;
  onSkip: () => void;
}

export function SplashScreen({ steps, progress, isFadingOut, onSkip }: SplashScreenProps) {
  return (
    <div
      className={`fixed inset-0 z-50 flex flex-col items-center justify-center bg-black px-6 transition-opacity duration-500 ${
        isFadingOut ? 'opacity-0 pointer-events-none' : 'opacity-100'
      }`}
    >
      <div className="w-full max-w-md flex flex-col items-center">
        {/* Minimalist WakeMate Wordmark + Live Initialization Dot */}
        <div className="flex items-center gap-3 mb-2">
          <span
            aria-hidden="true"
            className="h-2.5 w-2.5 rounded-full bg-emerald-400 animate-pulse shadow-[0_0_12px_rgba(52,211,153,0.85)]"
          />
          <h1 className="font-display text-3xl sm:text-4xl font-semibold tracking-tight text-white">
            WakeMate
          </h1>
        </div>
        <p className="text-sm text-zinc-400 mb-8 text-center">
          On-device driver screening &amp; emergency response
        </p>

        {/* Linear Progress Bar */}
        <div className="w-full mb-8">
          <div className="flex items-center justify-between text-xs text-zinc-400 mb-2">
            <span>Initializing cockpit sensors</span>
            <span className="telemetry-num text-zinc-200">{Math.round(progress)}%</span>
          </div>
          <div className="h-1.5 w-full overflow-hidden rounded-full bg-zinc-900">
            <div
              className="h-full rounded-full bg-emerald-400 transition-all duration-300 ease-out"
              style={{ width: `${Math.min(100, Math.max(4, progress))}%` }}
            />
          </div>
        </div>

        {/* Sequential Initialization Steps */}
        <div className="w-full divide-y divide-zinc-900 border-y border-zinc-900">
          {steps.map((step) => (
            <div key={step.id} className="flex items-center justify-between py-3.5 gap-4">
              <div className="min-w-0">
                <p className="text-sm font-medium text-zinc-100">{step.label}</p>
                <p className="text-xs text-zinc-500 truncate mt-0.5">{step.detail}</p>
              </div>
              <div className="shrink-0">
                {step.status === 'loading' && (
                  <Loader2 className="h-4 w-4 animate-spin text-emerald-400" aria-label="Loading" />
                )}
                {step.status === 'ready' && (
                  <Check className="h-4 w-4 text-emerald-400" aria-label="Ready" />
                )}
                {step.status === 'fallback' && (
                  <AlertCircle className="h-4 w-4 text-amber-400" aria-label="Attention needed" />
                )}
                {step.status === 'pending' && (
                  <span className="block h-1.5 w-1.5 rounded-full bg-zinc-700" aria-label="Pending" />
                )}
              </div>
            </div>
          ))}
        </div>

        <div className="mt-8 flex items-center justify-between w-full">
          <div className="flex items-center gap-2 text-xs text-zinc-500">
            <ShieldAlert className="h-3.5 w-3.5 text-zinc-500 shrink-0" />
            <span>Local vision · Zero cloud video upload</span>
          </div>
          <button
            type="button"
            onClick={onSkip}
            className="min-h-[44px] px-4 text-xs font-medium text-zinc-300 hover:text-white transition-colors whitespace-nowrap shrink-0 cursor-pointer"
          >
            Enter now
          </button>
        </div>
      </div>
    </div>
  );
}
