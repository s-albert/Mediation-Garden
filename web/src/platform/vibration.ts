export function vibrate(durationMs = 500): boolean {
  if (typeof navigator === 'undefined' || typeof navigator.vibrate !== 'function') {
    return false;
  }
  try {
    return navigator.vibrate(durationMs);
  } catch {
    return false;
  }
}
