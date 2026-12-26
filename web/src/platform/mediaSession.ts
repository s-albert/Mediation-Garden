export interface MediaSessionCallbacks {
  onPlay?: () => void;
  onPause?: () => void;
  onStop?: () => void;
}

export function updateMediaSession(
  title: string,
  artist: string,
  playbackState: 'none' | 'paused' | 'playing',
  callbacks?: MediaSessionCallbacks,
): void {
  if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
  const session = navigator.mediaSession;
  try {
    if (playbackState === 'none') {
      session.metadata = null;
      session.playbackState = 'none';
      session.setActionHandler('play', null);
      session.setActionHandler('pause', null);
      session.setActionHandler('stop', null);
      return;
    }
    if (typeof MediaMetadata !== 'undefined') {
      session.metadata = new MediaMetadata({
        title,
        artist,
        album: 'Meditation Garden',
      });
    }
    session.playbackState = playbackState;
    if (callbacks) {
      session.setActionHandler('play', callbacks.onPlay ?? null);
      session.setActionHandler('pause', callbacks.onPause ?? null);
      session.setActionHandler('stop', callbacks.onStop ?? null);
    }
  } catch {
    // Ignore unsupported action handlers on older browsers.
  }
}
