import { AudioEngine } from './audioEngine';
import { type Routine } from './models';
import { SessionEngine, type SessionState, type SessionStep } from './sessionEngine';
import { type Store, defaultStore } from './store';
import { updateMediaSession } from '../platform/mediaSession';
import { ShakeDetector } from '../platform/motion';
import { vibrate } from '../platform/vibration';
import { WakeLockController } from '../platform/wakeLock';

export const TICK_INTERVAL_MS = 500;
export const CHECKPOINT_INTERVAL_MS = 15_000;

export interface SessionSnapshot {
  state: SessionState;
  active: boolean;
  finishing: boolean;
  stepIndex: number;
  stepCount: number;
  routine: Routine | null;
  status: string;
  displayedTimeMs: number;
  elapsedMs: number;
  delayRemainingMs: number;
  remainingMs: number;
  progress: number; // 0..1000
  error: string;
}

export type SessionSnapshotListener = (snapshot: SessionSnapshot) => void;

/**
 * Resolve Routine list to SessionEngine steps.
 * Enforces Duration mode for sequences (> 1 routine) and rolls "Until..."
 * forward one calendar day if preparation would finish at or after target.
 */
export function buildSessionSteps(
  routines: readonly Routine[],
  now: Date = new Date(),
): SessionStep[] {
  if (routines.length === 0) {
    throw new Error('No routines selected');
  }
  return routines.map((p) => {
    if (routines.length > 1 && p.mode !== 0) {
      throw new Error('Sequences require duration routines');
    }
    const delayMs = p.delaySeconds * 1000;
    let durationMs = p.mode === 1 ? 0 : p.minutes * 60_000;
    if (p.mode === 2) {
      const target = new Date(now.getTime());
      target.setHours(p.untilHour, p.untilMinute, 0, 0);
      if (target.getTime() <= now.getTime() + delayMs) {
        target.setDate(target.getDate() + 1);
      }
      durationMs = Math.max(0, target.getTime() - now.getTime() - delayMs);
    }
    const intervalMs = p.intervalCount > 0 ? p.intervalMinutes * 60_000 : 0;
    return {
      duration: durationMs,
      delay: delayMs,
      interval: intervalMs,
    };
  });
}

/** Matches Android's MeditationService.format (HH:MM). */
export function formatDurationHhMm(millis: number): string {
  const totalSeconds = Math.floor(Math.max(0, millis) / 1000);
  const totalMinutes = Math.floor(totalSeconds / 60);
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  return `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}`;
}

/** Formats MM:SS (or HH:MM:SS when >= 1 hour) for live timer display. */
export function formatCountdown(millis: number): string {
  const totalSeconds = Math.ceil(Math.max(0, millis) / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) {
    return `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
  }
  return `${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
}

export class SessionRuntime {
  private readonly store: Store;
  readonly audio: AudioEngine;
  private readonly wakeLock = new WakeLockController();
  private readonly shakeDetector = new ShakeDetector();
  private readonly listeners = new Set<SessionSnapshotListener>();

  private engine: SessionEngine | null = null;
  private routines: Routine[] = [];
  private steps: SessionStep[] = [];
  private tickTimer: ReturnType<typeof setInterval> | null = null;
  private stepStartEpochMs = 0;
  private checkpointAtMs = 0;
  private finishing = false;
  private error = '';
  private recoveryPromise: Promise<boolean> | null = null;

  constructor(store: Store = defaultStore, audio: AudioEngine = new AudioEngine()) {
    this.store = store;
    this.audio = audio;
    this.audio.setCallbacks({
      onExternalPause: () => {
        if (this.engine?.active() && this.engine.state() !== 'PAUSED') {
          this.pause();
        }
      },
      onError: (msg) => {
        this.error = msg;
        this.emit();
      },
    });
  }

  recoverPendingSession(): Promise<boolean> {
    if (!this.recoveryPromise) {
      this.recoveryPromise = this.store.recover();
    }
    return this.recoveryPromise;
  }

  subscribe(listener: SessionSnapshotListener): () => void {
    this.listeners.add(listener);
    listener(this.snapshot());
    return () => {
      this.listeners.delete(listener);
    };
  }

  start(selectedRoutines: readonly Routine[]): void {
    // Synchronously unlock Web Audio inside the user gesture handler.
    this.audio.unlock();

    if (this.engine?.active()) return;
    this.error = '';
    this.finishing = false;

    const steps = buildSessionSteps(selectedRoutines);
    this.routines = selectedRoutines.map((r) => ({ ...r }));
    this.steps = steps;
    this.checkpointAtMs = 0;

    this.engine = new SessionEngine(steps, () => performance.now(), {
      onStart: (index) => {
        this.stepStartEpochMs = Date.now();
        this.checkpointAtMs = 0;
        const routine = this.routines[index];
        this.signal(routine, routine.startSound, routine.startCount);
        void this.startBackgroundForRoutine(routine);
        this.emit();
      },
      onInterval: (index) => {
        const routine = this.routines[index];
        this.signal(routine, routine.intervalSound, routine.intervalCount);
      },
      onEnd: (index, elapsed, completed) => {
        const routine = this.routines[index];
        void this.store.finishSession(
          routine.name,
          this.stepStartEpochMs,
          elapsed,
          completed,
        );
        this.signal(routine, routine.endSound, routine.endCount);
        this.audio.releaseBackground();
      },
    });

    void this.wakeLock.acquire();
    this.shakeDetector.start(() => {
      const current = this.currentRoutine();
      if (this.engine?.state() === 'RUNNING' && current?.shake) {
        this.signal(current, 3, 1);
      }
    });

    this.engine.start();
    this.startLoop();
    this.syncMediaSession();
    this.emit();
  }

  togglePause(): void {
    if (!this.engine?.active()) return;
    if (this.engine.state() === 'PAUSED') {
      this.resume();
    } else {
      this.pause();
    }
  }

  pause(): void {
    if (!this.engine?.active() || this.engine.state() === 'PAUSED') return;
    this.engine.pause();
    this.audio.pauseBackground();
    void this.wakeLock.release();
    this.syncMediaSession();
    this.emit();
  }

  resume(): void {
    if (!this.engine || this.engine.state() !== 'PAUSED') return;
    this.audio.unlock();
    this.engine.resume();
    this.audio.resumeBackground();
    void this.wakeLock.acquire();
    this.syncMediaSession();
    this.emit();
  }

  stop(): void {
    if (!this.engine) return;
    if (this.engine.active()) {
      this.engine.stop();
    }
    this.finishSession();
  }

  triggerSound(soundIndex: number, volume = 80): void {
    this.audio.unlock();
    const activeRoutine = this.currentRoutine();
    if (this.engine?.active() && activeRoutine) {
      this.signal(activeRoutine, soundIndex, 1);
    } else {
      void this.audio.playImmediate(soundIndex, volume);
    }
  }

  snapshot(): SessionSnapshot {
    if (!this.engine) {
      return {
        state: 'IDLE',
        active: false,
        finishing: this.finishing,
        stepIndex: 0,
        stepCount: 0,
        routine: null,
        status: this.error || 'Inactive',
        displayedTimeMs: 0,
        elapsedMs: 0,
        delayRemainingMs: 0,
        remainingMs: 0,
        progress: 0,
        error: this.error,
      };
    }

    const routine = this.currentRoutine();
    const step = this.steps[this.engine.index()];
    const state = this.engine.state();
    const active = this.engine.active();
    const delayRemainingMs = this.engine.delayRemaining();
    const elapsedMs = this.engine.elapsed();
    const remainingMs = this.engine.remaining();

    let displayedTimeMs = 0;
    if (delayRemainingMs > 0) {
      displayedTimeMs = delayRemainingMs;
    } else if (routine?.mode === 1) {
      displayedTimeMs = elapsedMs;
    } else {
      displayedTimeMs = remainingMs;
    }

    let status = 'Inactive';
    if (this.error) {
      status = this.error;
    } else if (this.finishing) {
      status = 'Finishing...';
    } else if (state === 'PAUSED') {
      status = 'Paused';
    } else if (delayRemainingMs > 0) {
      status = 'Settling in';
    } else if (routine) {
      status = `Step ${this.engine.index() + 1} of ${this.routines.length} · ${routine.name}`;
    }

    let progress = 0;
    if (delayRemainingMs > 0 && step && step.delay > 0) {
      progress = Math.round(((step.delay - delayRemainingMs) / step.delay) * 1000);
    } else if (step && step.duration > 0) {
      progress = Math.round((elapsedMs / step.duration) * 1000);
    }

    return {
      state,
      active,
      finishing: this.finishing,
      stepIndex: this.engine.index(),
      stepCount: this.routines.length,
      routine,
      status,
      displayedTimeMs,
      elapsedMs,
      delayRemainingMs,
      remainingMs,
      progress: Math.max(0, Math.min(1000, progress)),
      error: this.error,
    };
  }

  private currentRoutine(): Routine | null {
    if (this.routines.length === 0) return null;
    const idx = this.engine ? this.engine.index() : 0;
    return this.routines[idx] ?? null;
  }

  private signal(routine: Routine, sound: number, count: number): void {
    if (count <= 0) return;
    if (routine.vibration) {
      vibrate(500);
    }
    if (routine.sound) {
      this.audio.enqueueBell(sound, { volume: routine.volume, count });
    }
  }

  private async startBackgroundForRoutine(routine: Routine): Promise<void> {
    this.audio.releaseBackground();
    if (!routine.audio) return;
    const blob = await this.store.getAudioBlob(routine.id);
    if (!blob) return;
    if (this.engine?.state() === 'RUNNING') {
      this.audio.startBackgroundBlob(blob, routine.volume, routine.loop);
    }
  }

  private startLoop(): void {
    this.stopLoop();
    this.tickTimer = setInterval(() => {
      if (!this.engine || this.finishing) return;
      this.engine.tick();
      if (this.engine.active()) {
        const now = performance.now();
        if (
          this.engine.state() !== 'PAUSED' &&
          now - this.checkpointAtMs >= CHECKPOINT_INTERVAL_MS &&
          this.engine.elapsed() > 0
        ) {
          const routine = this.currentRoutine();
          if (routine) {
            void this.store.checkpoint(
              routine.name,
              this.stepStartEpochMs,
              this.engine.elapsed(),
            );
          }
          this.checkpointAtMs = now;
        }
        this.emit();
      } else {
        this.finishSession();
      }
    }, TICK_INTERVAL_MS);
  }

  private stopLoop(): void {
    if (this.tickTimer !== null) {
      clearInterval(this.tickTimer);
      this.tickTimer = null;
    }
  }

  private finishSession(): void {
    if (this.finishing) return;
    this.finishing = true;
    this.stopLoop();
    this.audio.releaseBackground();
    this.shakeDetector.stop();
    void this.wakeLock.release();
    void this.store.clearCheckpoint();
    updateMediaSession('', '', 'none');
    this.engine = null;
    this.routines = [];
    this.steps = [];
    this.finishing = false;
    this.emit();
  }

  private syncMediaSession(): void {
    if (!this.engine || !this.engine.active()) {
      updateMediaSession('', '', 'none');
      return;
    }
    const routine = this.currentRoutine();
    updateMediaSession(
      routine?.name ?? 'Meditation',
      'Meditation Garden',
      this.engine.state() === 'PAUSED' ? 'paused' : 'playing',
      {
        onPlay: () => this.resume(),
        onPause: () => this.pause(),
        onStop: () => this.stop(),
      },
    );
  }

  private emit(): void {
    const snap = this.snapshot();
    for (const listener of this.listeners) {
      listener(snap);
    }
  }

  dispose(): void {
    this.stopLoop();
    this.shakeDetector.stop();
    void this.wakeLock.release();
    updateMediaSession('', '', 'none');
    this.audio.dispose();
  }
}

export const defaultRuntime = new SessionRuntime();
