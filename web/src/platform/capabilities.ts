export interface PlatformCapabilities {
  isIos: boolean;
  isStandalonePwa: boolean;
  wakeLock: boolean;
  vibration: boolean;
  deviceMotion: boolean;
  needsMotionPermission: boolean;
  mediaSession: boolean;
  persistentStorage: boolean;
}

export function detectCapabilities(): PlatformCapabilities {
  if (typeof window === 'undefined' || typeof navigator === 'undefined') {
    return {
      isIos: false,
      isStandalonePwa: false,
      wakeLock: false,
      vibration: false,
      deviceMotion: false,
      needsMotionPermission: false,
      mediaSession: false,
      persistentStorage: false,
    };
  }

  const ua = navigator.userAgent || '';
  const isIos =
    /iPad|iPhone|iPod/.test(ua) ||
    (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const isStandalonePwa =
    window.matchMedia?.('(display-mode: standalone)').matches === true ||
    (navigator as unknown as { standalone?: boolean }).standalone === true;
  const dme = (
    window as unknown as {
      DeviceMotionEvent?: { requestPermission?: () => Promise<string> };
    }
  ).DeviceMotionEvent;

  return {
    isIos,
    isStandalonePwa,
    wakeLock: 'wakeLock' in navigator,
    vibration: typeof navigator.vibrate === 'function',
    deviceMotion: typeof dme !== 'undefined',
    needsMotionPermission: typeof dme?.requestPermission === 'function',
    mediaSession: 'mediaSession' in navigator,
    persistentStorage: typeof navigator.storage?.persist === 'function',
  };
}

export async function isStoragePersisted(): Promise<boolean | null> {
  if (typeof navigator === 'undefined' || !navigator.storage?.persisted) {
    return null;
  }
  try {
    return await navigator.storage.persisted();
  } catch {
    return null;
  }
}

export async function requestPersistentStorage(): Promise<boolean> {
  if (typeof navigator === 'undefined' || !navigator.storage?.persist) {
    return false;
  }
  try {
    return await navigator.storage.persist();
  } catch {
    return false;
  }
}
