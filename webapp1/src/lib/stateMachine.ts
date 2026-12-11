import type {
  FaceMetrics,
  HardwareCommand,
  ScreeningState,
  SensitivityPreset,
  SensitivityThresholds,
  TripEventType,
} from '../types';

export const SENSITIVITY_PRESETS: Record<SensitivityPreset, SensitivityThresholds> = {
  strict: {
    preset: 'strict',
    label: 'Strict',
    description: 'Faster eye-closure and head-nod alerts for night highways.',
    earThreshold: 0.22,
    earDurationSec: 1.1,
    marThreshold: 0.22,
    marDurationSec: 0.6,
    yawThresholdDeg: 16,
    pitchThresholdDeg: 12,
    rollThresholdDeg: 12,
    headDurationSec: 0.8,
    cameraOffDurationSec: 1.0,
    warningCooldownSec: 3.0,
  },
  standard: {
    preset: 'standard',
    label: 'Standard',
    description: 'Balanced factory thresholds: EAR < 0.20 (1.5s), MAR > 0.25 (0.8s), tilt 1.0s.',
    earThreshold: 0.20,
    earDurationSec: 1.5,
    marThreshold: 0.25,
    marDurationSec: 0.8,
    yawThresholdDeg: 20,
    pitchThresholdDeg: 15,
    rollThresholdDeg: 15,
    headDurationSec: 1.0,
    cameraOffDurationSec: 1.2,
    warningCooldownSec: 3.5,
  },
  relaxed: {
    preset: 'relaxed',
    label: 'Relaxed',
    description: 'Higher tolerance for frequent mirror checks and urban traffic.',
    earThreshold: 0.18,
    earDurationSec: 1.9,
    marThreshold: 0.30,
    marDurationSec: 1.1,
    yawThresholdDeg: 25,
    pitchThresholdDeg: 20,
    rollThresholdDeg: 20,
    headDurationSec: 1.3,
    cameraOffDurationSec: 1.5,
    warningCooldownSec: 4.5,
  },
};

export interface StateMachineSnapshot {
  state: ScreeningState;
  warningCount: number;
  alertMessage: string | null;
  alertTrigger: 'ear' | 'mar' | 'head' | 'camera_off' | 'alarm' | null;
  earSustainedSec: number;
  marSustainedSec: number;
  headSustainedSec: number;
  cameraOffSustainedSec: number;
  cooldownRemainingSec: number;
  alarmStartedAt: number | null;
}

export interface StateMachineTransition {
  snapshot: StateMachineSnapshot;
  hardwareCommand?: HardwareCommand;
  eventToLog?: { type: TripEventType; detail: string };
  voicePrompt?: string;
}

export function createInitialMachineState(): StateMachineSnapshot {
  return {
    state: 'NORMAL',
    warningCount: 0,
    alertMessage: null,
    alertTrigger: null,
    earSustainedSec: 0,
    marSustainedSec: 0,
    headSustainedSec: 0,
    cameraOffSustainedSec: 0,
    cooldownRemainingSec: 0,
    alarmStartedAt: null,
  };
}

/**
 * Pure deterministic step function implementing the exact WakeMate state machine:
 * - CAMERA_OFF: No face/eyes for >= 1.2s -> sends CAMERA_OFF\n; auto-returns to NORMAL unless in ALARM.
 * - WARNING (3.5s cooldown): EAR < 0.20 (>=1.5s) OR MAR > 0.25 (>=0.8s) OR |Yaw|>20 / |Pitch|>15 / |Roll|>15 (>=1.0s).
 *   Increments warningCount (1/3, 2/3) -> sends WARNING\n.
 * - ALARM: Triggered at warningCount === 3 -> sends ALARM\n. Cleared only by Acknowledge & Reset or Arduino RESET\n.
 */
export function stepStateMachine(
  prev: StateMachineSnapshot,
  metrics: FaceMetrics,
  dtSec: number,
  thresholds: SensitivityThresholds,
  nowMs: number
): StateMachineTransition {
  const clampedDt = Math.max(0, Math.min(0.25, dtSec));

  // ALARM state stays latched until explicit Acknowledge & Reset or Arduino Pin 2 RESET\n
  if (prev.state === 'ALARM') {
    return {
      snapshot: {
        ...prev,
        earSustainedSec: 0,
        marSustainedSec: 0,
        headSustainedSec: 0,
        cameraOffSustainedSec: 0,
        cooldownRemainingSec: 0,
      },
    };
  }

  // Handle missing face / occluded eyes -> CAMERA_OFF after >= 1.2s
  if (!metrics.faceDetected) {
    const nextCamOff = prev.cameraOffSustainedSec + clampedDt;
    const nextCooldown = Math.max(0, prev.cooldownRemainingSec - clampedDt);

    if (nextCamOff >= thresholds.cameraOffDurationSec && prev.state !== 'CAMERA_OFF') {
      return {
        snapshot: {
          ...prev,
          state: 'CAMERA_OFF',
          alertMessage: `No face or eyes occluded (${thresholds.cameraOffDurationSec.toFixed(1)}s+)`,
          alertTrigger: 'camera_off',
          earSustainedSec: 0,
          marSustainedSec: 0,
          headSustainedSec: 0,
          cameraOffSustainedSec: nextCamOff,
          cooldownRemainingSec: nextCooldown,
        },
        hardwareCommand: 'CAMERA_OFF',
        eventToLog: {
          type: 'CAMERA_OFF',
          detail: `Camera occluded or driver face lost for ${thresholds.cameraOffDurationSec.toFixed(1)}s`,
        },
        voicePrompt: 'Camera obstructed. Please adjust view so your face is visible.',
      };
    }

    return {
      snapshot: {
        ...prev,
        earSustainedSec: 0,
        marSustainedSec: 0,
        headSustainedSec: 0,
        cameraOffSustainedSec: nextCamOff,
        cooldownRemainingSec: nextCooldown,
      },
    };
  }

  // Face is visible again — auto-recover from CAMERA_OFF to NORMAL
  let state: ScreeningState = prev.state;
  let alertMessage = prev.alertMessage;
  let alertTrigger = prev.alertTrigger;
  let hardwareCommand: HardwareCommand | undefined;

  if (prev.state === 'CAMERA_OFF') {
    state = 'NORMAL';
    alertMessage = null;
    alertTrigger = null;
    hardwareCommand = 'NORMAL';
  }

  const nextCooldown = Math.max(0, prev.cooldownRemainingSec - clampedDt);

  // Clear transient WARNING banner once cooldown completes (preserving warningCount 1/3 or 2/3)
  if (state === 'WARNING' && nextCooldown === 0) {
    state = 'NORMAL';
    alertMessage = null;
    alertTrigger = null;
    hardwareCommand = 'NORMAL';
  }

  // Accumulate sustained metric violation timers
  const earViolation = metrics.ear < thresholds.earThreshold;
  const marViolation = metrics.mar > thresholds.marThreshold;
  const headViolation =
    Math.abs(metrics.yaw) > thresholds.yawThresholdDeg ||
    Math.abs(metrics.pitch) > thresholds.pitchThresholdDeg ||
    Math.abs(metrics.roll) > thresholds.rollThresholdDeg;

  const nextEarSec = earViolation ? prev.earSustainedSec + clampedDt : Math.max(0, prev.earSustainedSec - clampedDt * 2.5);
  const nextMarSec = marViolation ? prev.marSustainedSec + clampedDt : Math.max(0, prev.marSustainedSec - clampedDt * 2.5);
  const nextHeadSec = headViolation ? prev.headSustainedSec + clampedDt : Math.max(0, prev.headSustainedSec - clampedDt * 2.5);

  // Evaluate warning trigger only when outside the 3.5s warning cooldown
  if (nextCooldown === 0) {
    let triggerKind: 'ear' | 'mar' | 'head' | null = null;
    let reason = '';
    let voice = '';

    if (nextEarSec >= thresholds.earDurationSec) {
      triggerKind = 'ear';
      reason = `Prolonged eye closure (EAR ${metrics.ear.toFixed(2)} < ${thresholds.earThreshold.toFixed(2)})`;
      voice = 'Eyes closing detected. Stay alert.';
    } else if (nextMarSec >= thresholds.marDurationSec) {
      triggerKind = 'mar';
      reason = `Yawning detected (MAR ${metrics.mar.toFixed(2)} > ${thresholds.marThreshold.toFixed(2)})`;
      voice = 'Yawning detected. Consider taking a short break.';
    } else if (nextHeadSec >= thresholds.headDurationSec) {
      triggerKind = 'head';
      const dominantAxis =
        Math.abs(metrics.yaw) > thresholds.yawThresholdDeg
          ? `Yaw ${metrics.yaw.toFixed(0)}°`
          : Math.abs(metrics.pitch) > thresholds.pitchThresholdDeg
            ? `Pitch ${metrics.pitch.toFixed(0)}°`
            : `Roll ${metrics.roll.toFixed(0)}°`;
      reason = `Head tilt detected (${dominantAxis})`;
      voice = 'Head tilt detected. Keep eyes on the road.';
    }

    if (triggerKind) {
      const nextCount = Math.min(3, prev.warningCount + 1);

      if (nextCount >= 3) {
        return {
          snapshot: {
            state: 'ALARM',
            warningCount: 3,
            alertMessage: `ALARM (3/3) — ${reason}. Pull over safely & press Acknowledge.`,
            alertTrigger: 'alarm',
            earSustainedSec: 0,
            marSustainedSec: 0,
            headSustainedSec: 0,
            cameraOffSustainedSec: 0,
            cooldownRemainingSec: 0,
            alarmStartedAt: nowMs,
          },
          hardwareCommand: 'ALARM',
          eventToLog: {
            type: 'ALARM',
            detail: `Alarm triggered (3/3) — ${reason}`,
          },
          voicePrompt: 'Drowsiness alarm! Three warnings reached. Please pull over safely and press acknowledge.',
        };
      }

      return {
        snapshot: {
          state: 'WARNING',
          warningCount: nextCount,
          alertMessage: `Warning ${nextCount}/3 — ${reason}`,
          alertTrigger: triggerKind,
          earSustainedSec: 0,
          marSustainedSec: 0,
          headSustainedSec: 0,
          cameraOffSustainedSec: 0,
          cooldownRemainingSec: thresholds.warningCooldownSec,
          alarmStartedAt: null,
        },
        hardwareCommand: 'WARNING',
        eventToLog: {
          type: 'WARNING',
          detail: `Warning ${nextCount}/3 — ${reason}`,
        },
        voicePrompt: `Warning ${nextCount} of 3. ${voice}`,
      };
    }
  }

  return {
    snapshot: {
      ...prev,
      state,
      alertMessage,
      alertTrigger,
      earSustainedSec: nextEarSec,
      marSustainedSec: nextMarSec,
      headSustainedSec: nextHeadSec,
      cameraOffSustainedSec: 0,
      cooldownRemainingSec: nextCooldown,
    },
    hardwareCommand,
  };
}

export function resetStateMachine(source: 'app' | 'arduino'): StateMachineTransition {
  return {
    snapshot: createInitialMachineState(),
    hardwareCommand: source === 'app' ? 'NORMAL' : undefined,
    eventToLog: {
      type: 'RESET',
      detail:
        source === 'arduino'
          ? 'Acknowledged & reset via physical Arduino Pin 2 RESET button'
          : 'Acknowledged & reset via WakeMate dashboard (NORMAL sent)',
    },
  };
}
