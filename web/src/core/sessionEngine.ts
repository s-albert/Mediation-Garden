export type SessionState = 'IDLE' | 'PREPARING' | 'RUNNING' | 'PAUSED' | 'FINISHED';

export interface SessionStep {
  readonly duration: number;
  readonly delay: number;
  readonly interval: number;
}

export interface SessionListener {
  onStart(index: number): void;
  onInterval(index: number): void;
  onEnd(index: number, elapsed: number, completed: boolean): void;
}

export type ClockFn = () => number;

/** Monotonic, pause-aware clock with no DOM or React dependencies. */
export class SessionEngine {
  private readonly steps: SessionStep[];
  private readonly clock: ClockFn;
  private readonly listener: SessionListener;

  private anchor = 0;
  private accumulated = 0;
  private nextInterval = 0;
  private currentIndex = 0;
  private announced = false;
  private currentState: SessionState = 'IDLE';

  constructor(
    steps: readonly SessionStep[],
    clock: ClockFn = () => performance.now(),
    listener: SessionListener,
  ) {
    if (steps.length === 0) {
      throw new Error('Empty sequence');
    }
    for (const step of steps) {
      if (step.duration < 0 || step.delay < 0 || step.interval < 0) {
        throw new Error('Negative time');
      }
    }
    this.steps = steps.map((s) => ({
      duration: s.duration,
      delay: s.delay,
      interval: s.interval,
    }));
    this.clock = clock;
    this.listener = listener;
  }

  start(): void {
    if (this.currentState !== 'IDLE') return;
    this.begin();
    this.tick();
  }

  private begin(): void {
    this.anchor = this.clock();
    this.accumulated = 0;
    this.announced = false;
    this.nextInterval = this.steps[this.currentIndex].interval;
    this.currentState = 'PREPARING';
  }

  private total(): number {
    if (
      this.currentState === 'PAUSED' ||
      this.currentState === 'FINISHED' ||
      this.currentState === 'IDLE'
    ) {
      return this.accumulated;
    }
    return this.accumulated + Math.max(0, this.clock() - this.anchor);
  }

  elapsed(): number {
    const step = this.steps[this.currentIndex];
    const active = Math.max(0, this.total() - step.delay);
    return step.duration === 0 ? active : Math.min(step.duration, active);
  }

  delayRemaining(): number {
    return Math.max(0, this.steps[this.currentIndex].delay - this.total());
  }

  remaining(): number {
    const step = this.steps[this.currentIndex];
    return step.duration === 0 ? 0 : Math.max(0, step.duration - this.elapsed());
  }

  index(): number {
    return this.currentIndex;
  }

  state(): SessionState {
    return this.currentState;
  }

  active(): boolean {
    return (
      this.currentState === 'RUNNING' ||
      this.currentState === 'PREPARING' ||
      this.currentState === 'PAUSED'
    );
  }

  tick(): void {
    if (this.currentState !== 'PREPARING' && this.currentState !== 'RUNNING') return;
    const step = this.steps[this.currentIndex];
    if (this.total() < step.delay) return;
    this.currentState = 'RUNNING';
    if (!this.announced) {
      this.announced = true;
      this.listener.onStart(this.currentIndex);
    }
    const active = this.elapsed();
    if (step.duration > 0 && active >= step.duration) {
      this.accumulated = this.total();
      this.currentState = 'FINISHED';
      this.listener.onEnd(this.currentIndex, step.duration, true);
      if (++this.currentIndex < this.steps.length) {
        this.begin();
        this.tick();
      } else {
        this.currentIndex = this.steps.length - 1;
      }
      return;
    }
    if (step.interval > 0 && active >= this.nextInterval) {
      // One bell on a delayed tick, never a burst of every missed interval.
      this.nextInterval = (Math.floor(active / step.interval) + 1) * step.interval;
      this.listener.onInterval(this.currentIndex);
    }
  }

  pause(): void {
    this.tick();
    if (this.currentState === 'RUNNING' || this.currentState === 'PREPARING') {
      this.accumulated = this.total();
      this.currentState = 'PAUSED';
    }
  }

  resume(): void {
    if (this.currentState !== 'PAUSED') return;
    this.anchor = this.clock();
    this.currentState =
      this.total() < this.steps[this.currentIndex].delay ? 'PREPARING' : 'RUNNING';
    this.tick();
  }

  stop(): void {
    if (!this.active()) return;
    const elapsed = this.elapsed();
    this.accumulated = this.total();
    this.currentState = 'FINISHED';
    if (this.announced && elapsed > 0) {
      this.listener.onEnd(this.currentIndex, elapsed, false);
    }
  }
}
