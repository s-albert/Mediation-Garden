import { BUNDLED_AUDIO } from './audioAssets';

export const MAX_BELL_QUEUE = 20;
export const BELL_STRIKE_GAP_MS = 500;

export interface AudioPlayOptions {
  volume?: number; // 0..100
  count?: number;
}

/**
 * Web Audio API engine for the 5 bundled meditation sounds plus optional
 * background audio playback from IndexedDB Blobs or object URLs.
 */
export class AudioEngine {
  private ctx: AudioContext | null = null;
  private gainNode: GainNode | null = null;
  private readonly buffers = new Map<number, AudioBuffer>();
  private readonly loading = new Map<number, Promise<AudioBuffer | null>>();

  private readonly queue: Array<{ sound: number; volume: number }> = [];
  private activeSource: AudioBufferSourceNode | null = null;
  private gapTimer: ReturnType<typeof setTimeout> | null = null;
  private playingBell = false;

  private bgAudio: HTMLAudioElement | null = null;
  private bgObjectUrl: string | null = null;
  private bgExpectedPlaying = false;
  private bgVolume = 0.8;

  private onExternalPause: (() => void) | null = null;
  private onError: ((message: string) => void) | null = null;

  setCallbacks(callbacks: {
    onExternalPause?: () => void;
    onError?: (message: string) => void;
  }): void {
    this.onExternalPause = callbacks.onExternalPause ?? null;
    this.onError = callbacks.onError ?? null;
  }

  /**
   * Unlock/resume AudioContext synchronously inside a user gesture handler
   * (required by iOS Safari and modern Chromium autoplay policies).
   */
  unlock(): void {
    if (typeof window === 'undefined') return;
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext?: typeof AudioContext })
        .webkitAudioContext;
    if (!AudioCtx) return;

    if (!this.ctx) {
      this.ctx = new AudioCtx();
      this.gainNode = this.ctx.createGain();
      this.gainNode.connect(this.ctx.destination);
    }
    if (this.ctx.state === 'suspended') {
      void this.ctx.resume().catch(() => {
        // Ignore; next gesture will retry.
      });
    }
  }

  async preloadAll(): Promise<void> {
    this.unlock();
    await Promise.all(BUNDLED_AUDIO.map((a) => this.loadBuffer(a.index)));
  }

  private async loadBuffer(rawIndex: number): Promise<AudioBuffer | null> {
    const index = Math.max(0, Math.min(BUNDLED_AUDIO.length - 1, Math.trunc(rawIndex)));
    const cached = this.buffers.get(index);
    if (cached) return cached;

    const existing = this.loading.get(index);
    if (existing) return existing;

    const asset = BUNDLED_AUDIO[index];
    const promise = (async () => {
      try {
        this.unlock();
        if (!this.ctx) return null;
        const response = await fetch(asset.url);
        if (!response.ok) {
          throw new Error(`HTTP ${response.status} loading ${asset.file}`);
        }
        const arrayBuffer = await response.arrayBuffer();
        const decoded = await this.ctx.decodeAudioData(arrayBuffer);
        this.buffers.set(index, decoded);
        return decoded;
      } catch (err) {
        this.onError?.(
          `Sound unavailable: ${err instanceof Error ? err.message : String(err)}`,
        );
        return null;
      } finally {
        this.loading.delete(index);
      }
    })();

    this.loading.set(index, promise);
    return promise;
  }

  /**
   * Queue `count` strikes of sound index `0..4`, bounded to MAX_BELL_QUEUE
   * to prevent shake gestures from accumulating minutes of bells.
   */
  enqueueBell(sound: number, options: AudioPlayOptions = {}): void {
    const count = Math.trunc(options.count ?? 1);
    if (count <= 0) return;
    const clampedSound = Math.max(
      0,
      Math.min(BUNDLED_AUDIO.length - 1, Math.trunc(sound)),
    );
    const volume = Math.max(0, Math.min(100, options.volume ?? 80)) / 100;

    this.unlock();
    for (let i = 0; i < count && this.queue.length < MAX_BELL_QUEUE; i++) {
      this.queue.push({ sound: clampedSound, volume });
    }
    if (!this.playingBell) {
      void this.playNextBell();
    }
  }

  /** Play a single sound immediately (e.g., chant mokugyo rhythm or preview). */
  async playImmediate(sound: number, volume = 80): Promise<void> {
    this.unlock();
    const buffer = await this.loadBuffer(sound);
    if (!buffer || !this.ctx || !this.gainNode) return;
    if (this.ctx.state === 'suspended') {
      await this.ctx.resume().catch(() => {});
    }
    const source = this.ctx.createBufferSource();
    const nodeGain = this.ctx.createGain();
    nodeGain.gain.value = Math.max(0, Math.min(100, volume)) / 100;
    source.buffer = buffer;
    source.connect(nodeGain);
    nodeGain.connect(this.ctx.destination);
    source.start();
  }

  private async playNextBell(): Promise<void> {
    if (this.activeSource) {
      try {
        this.activeSource.stop();
        this.activeSource.disconnect();
      } catch {
        // Already stopped.
      }
      this.activeSource = null;
    }

    const next = this.queue.shift();
    if (!next) {
      this.playingBell = false;
      return;
    }

    this.playingBell = true;
    const buffer = await this.loadBuffer(next.sound);
    if (!buffer || !this.ctx || !this.gainNode) {
      this.scheduleNextBell(0);
      return;
    }

    if (this.ctx.state === 'suspended') {
      await this.ctx.resume().catch(() => {});
    }

    const source = this.ctx.createBufferSource();
    const nodeGain = this.ctx.createGain();
    nodeGain.gain.value = next.volume;
    source.buffer = buffer;
    source.connect(nodeGain);
    nodeGain.connect(this.ctx.destination);
    source.onended = () => {
      if (this.activeSource === source) {
        this.activeSource = null;
        this.scheduleNextBell(BELL_STRIKE_GAP_MS);
      }
    };
    this.activeSource = source;
    try {
      source.start();
    } catch {
      this.activeSource = null;
      this.scheduleNextBell(BELL_STRIKE_GAP_MS);
    }
  }

  private scheduleNextBell(delayMs: number): void {
    if (this.gapTimer !== null) {
      clearTimeout(this.gapTimer);
    }
    this.gapTimer = setTimeout(() => {
      this.gapTimer = null;
      void this.playNextBell();
    }, delayMs);
  }

  stopBells(): void {
    this.queue.length = 0;
    if (this.gapTimer !== null) {
      clearTimeout(this.gapTimer);
      this.gapTimer = null;
    }
    if (this.activeSource) {
      try {
        this.activeSource.onended = null;
        this.activeSource.stop();
        this.activeSource.disconnect();
      } catch {
        // Already stopped.
      }
      this.activeSource = null;
    }
    this.playingBell = false;
  }

  isPlayingBell(): boolean {
    return this.playingBell || this.queue.length > 0;
  }

  startBackgroundBlob(blob: Blob, volume: number, loop: boolean): void {
    this.releaseBackground();
    if (typeof Audio === 'undefined') return;

    try {
      const url = URL.createObjectURL(blob);
      this.bgObjectUrl = url;
      const audio = new Audio(url);
      audio.loop = loop;
      this.bgVolume = Math.max(0, Math.min(100, volume)) / 100;
      audio.volume = this.bgVolume;
      audio.addEventListener('pause', () => {
        if (this.bgExpectedPlaying && !audio.ended) {
          this.bgExpectedPlaying = false;
          this.onExternalPause?.();
        }
      });
      audio.addEventListener('error', () => {
        this.onError?.(
          'Background audio unavailable. Select the file again in the routine.',
        );
        this.releaseBackground();
      });
      this.bgAudio = audio;
      this.bgExpectedPlaying = true;
      void audio.play().catch(() => {
        this.bgExpectedPlaying = false;
      });
    } catch {
      this.onError?.(
        'Background audio unavailable. Select the file again in the routine.',
      );
      this.releaseBackground();
    }
  }

  pauseBackground(): void {
    this.bgExpectedPlaying = false;
    if (this.bgAudio && !this.bgAudio.paused) {
      this.bgAudio.pause();
    }
  }

  resumeBackground(): void {
    if (!this.bgAudio) return;
    this.bgExpectedPlaying = true;
    this.bgAudio.volume = this.bgVolume;
    void this.bgAudio.play().catch(() => {
      this.bgExpectedPlaying = false;
    });
  }

  releaseBackground(): void {
    this.bgExpectedPlaying = false;
    if (this.bgAudio) {
      this.bgAudio.pause();
      this.bgAudio.src = '';
      this.bgAudio = null;
    }
    if (this.bgObjectUrl) {
      URL.revokeObjectURL(this.bgObjectUrl);
      this.bgObjectUrl = null;
    }
  }

  dispose(): void {
    this.stopBells();
    this.releaseBackground();
  }
}
