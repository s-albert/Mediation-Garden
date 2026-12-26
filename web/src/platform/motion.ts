export const SHAKE_THRESHOLD = 24;
export const SHAKE_COOLDOWN_MS = 1500;

export type MotionPermissionResult = 'granted' | 'denied' | 'unsupported';

export async function requestMotionPermission(): Promise<MotionPermissionResult> {
  if (typeof window === 'undefined') return 'unsupported';
  const dme = (
    window as unknown as {
      DeviceMotionEvent?: { requestPermission?: () => Promise<'granted' | 'denied'> };
    }
  ).DeviceMotionEvent;
  if (!dme) return 'unsupported';
  if (typeof dme.requestPermission === 'function') {
    try {
      return await dme.requestPermission();
    } catch {
      return 'denied';
    }
  }
  return 'granted';
}

export class ShakeDetector {
  private lastTriggerAt = 0;
  private listening = false;
  private callback: (() => void) | null = null;

  private readonly onDeviceMotion = (event: DeviceMotionEvent) => {
    const acc = event.accelerationIncludingGravity ?? event.acceleration;
    if (!acc) return;
    const x = acc.x ?? 0;
    const y = acc.y ?? 0;
    const z = acc.z ?? 0;
    const magnitude = Math.sqrt(x * x + y * y + z * z);
    const now = performance.now();
    if (magnitude > SHAKE_THRESHOLD && now - this.lastTriggerAt > SHAKE_COOLDOWN_MS) {
      this.lastTriggerAt = now;
      this.callback?.();
    }
  };

  start(onShake: () => void): void {
    this.callback = onShake;
    if (!this.listening && typeof window !== 'undefined') {
      window.addEventListener('devicemotion', this.onDeviceMotion);
      this.listening = true;
    }
  }

  stop(): void {
    this.callback = null;
    if (this.listening && typeof window !== 'undefined') {
      window.removeEventListener('devicemotion', this.onDeviceMotion);
      this.listening = false;
    }
  }
}
