/** Manages Screen Wake Lock and re-acquires it when returning to the tab. */
export class WakeLockController {
  private sentinel: WakeLockSentinel | null = null;
  private wanted = false;
  private listenerAttached = false;

  private readonly onVisibilityChange = () => {
    if (this.wanted && document.visibilityState === 'visible') {
      void this.acquireNow();
    }
  };

  async acquire(): Promise<void> {
    this.wanted = true;
    this.ensureListener();
    await this.acquireNow();
  }

  private async acquireNow(): Promise<void> {
    if (
      typeof navigator === 'undefined' ||
      !('wakeLock' in navigator) ||
      document.visibilityState !== 'visible'
    ) {
      return;
    }
    if (this.sentinel && !this.sentinel.released) return;
    try {
      const sentinel = await navigator.wakeLock.request('screen');
      sentinel.addEventListener('release', () => {
        if (this.sentinel === sentinel) {
          this.sentinel = null;
        }
      });
      this.sentinel = sentinel;
    } catch {
      // Wake Lock can be denied under low battery or unsupported environments.
    }
  }

  async release(): Promise<void> {
    this.wanted = false;
    this.removeListener();
    const current = this.sentinel;
    this.sentinel = null;
    if (current && !current.released) {
      try {
        await current.release();
      } catch {
        // Already released.
      }
    }
  }

  isHeld(): boolean {
    return this.sentinel !== null && !this.sentinel.released;
  }

  private ensureListener(): void {
    if (!this.listenerAttached && typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this.onVisibilityChange);
      this.listenerAttached = true;
    }
  }

  private removeListener(): void {
    if (this.listenerAttached && typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', this.onVisibilityChange);
      this.listenerAttached = false;
    }
  }
}
