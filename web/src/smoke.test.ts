import { describe, expect, it } from 'vitest';
import { BUNDLED_AUDIO } from './core/audioAssets';
import { ICONS } from './components/iconData';

describe('Phase 1 PWA baseline assets', () => {
  it('registers all 5 bundled audio recordings in Routine index order', () => {
    expect(BUNDLED_AUDIO.map((a) => [a.index, a.file])).toEqual([
      [0, 'BellHigh.wav'],
      [1, 'Bell.wav'],
      [2, 'mokugyocres.wav'],
      [3, 'Mokugyo.wav'],
      [4, 'Wood.wav'],
    ]);
  });

  it('includes all 21 converted Android vector icons', () => {
    expect(Object.keys(ICONS)).toHaveLength(21);
  });
});
