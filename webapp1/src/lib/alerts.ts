class AlertAudioEngine {
  private audioCtx: AudioContext | null = null;
  private alarmIntervalId: number | null = null;

  private ensureContext(): AudioContext | null {
    if (typeof window === 'undefined') return null;
    if (!this.audioCtx) {
      const AudioContextCtor = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
      if (AudioContextCtor) {
        this.audioCtx = new AudioContextCtor();
      }
    }
    if (this.audioCtx && this.audioCtx.state === 'suspended') {
      this.audioCtx.resume().catch(() => {});
    }
    return this.audioCtx;
  }

  private playTone(freqHz: number, durationMs: number, volume = 0.22, type: OscillatorType = 'square') {
    const ctx = this.ensureContext();
    if (!ctx) return;

    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freqHz, ctx.currentTime);

    gain.gain.setValueAtTime(0.001, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(volume, ctx.currentTime + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + durationMs / 1000);

    osc.connect(gain);
    gain.connect(ctx.destination);

    osc.start();
    osc.stop(ctx.currentTime + durationMs / 1000 + 0.02);
  }

  playWarningBeep(enabled: boolean) {
    if (!enabled) return;
    this.playTone(880, 160, 0.18, 'triangle');
    window.setTimeout(() => this.playTone(1046, 180, 0.2, 'triangle'), 210);
  }

  startContinuousAlarm(enabled: boolean) {
    this.stopContinuousAlarm();
    if (!enabled) return;

    const pulse = () => {
      this.playTone(960, 240, 0.28, 'sawtooth');
      window.setTimeout(() => this.playTone(720, 240, 0.24, 'sawtooth'), 270);
    };

    pulse();
    this.alarmIntervalId = window.setInterval(pulse, 720);
  }

  stopContinuousAlarm() {
    if (this.alarmIntervalId !== null) {
      window.clearInterval(this.alarmIntervalId);
      this.alarmIntervalId = null;
    }
  }

  speak(message: string, enabled: boolean, urgent = false) {
    if (!enabled || typeof window === 'undefined' || !('speechSynthesis' in window)) return;
    try {
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(message);
      utterance.rate = urgent ? 1.08 : 1.02;
      utterance.pitch = urgent ? 1.05 : 1.0;
      utterance.volume = 1.0;
      window.speechSynthesis.speak(utterance);
    } catch {
      // Speech synthesis may be unavailable in restricted sandboxes
    }
  }

  stopSpeech() {
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
  }

  vibrate(pattern: number | number[], enabled: boolean) {
    if (!enabled || typeof navigator === 'undefined' || typeof navigator.vibrate !== 'function') return;
    try {
      navigator.vibrate(pattern);
    } catch {
      // Ignore on unsupported devices
    }
  }

  stopVibration() {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      try {
        navigator.vibrate(0);
      } catch {
        // Ignore
      }
    }
  }

  silenceAll() {
    this.stopContinuousAlarm();
    this.stopSpeech();
    this.stopVibration();
  }
}

export const alertEngine = new AlertAudioEngine();
