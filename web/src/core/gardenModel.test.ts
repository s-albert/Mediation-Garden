import { describe, expect, it } from 'vitest';
import { createDefaultGardenState, parseGardenState } from './gardenModel';

describe('garden state', () => {
  it('round-trips normalized drawing actions and rake settings', () => {
    const state = {
      ...createDefaultGardenState(),
      teeth: 12,
      spacing: 7,
      direction: Math.PI / 3,
      actions: [
        {
          tool: 'Rake' as const,
          points: [10, 20, 30, 40],
          directions: [0, Math.PI / 4],
          breaks: [true, false],
          teeth: 9,
          spacing: 5,
          angle: 0,
          strength: 5,
        },
      ],
    };

    expect(parseGardenState(state)).toEqual(state);
  });

  it('rejects malformed stroke geometry instead of silently clearing drawings', () => {
    const state = createDefaultGardenState();
    expect(() =>
      parseGardenState({
        ...state,
        actions: [
          {
            tool: 'Stone',
            points: [0, 0, 10],
            directions: [0],
            breaks: [false],
            teeth: 9,
            spacing: 5,
            angle: 0,
            strength: 5,
          },
        ],
      }),
    ).toThrow('Invalid garden stroke geometry.');
  });
});
