import { describe, expect, it } from 'vitest';
import { createRoutine } from './models';
import { Store, createMemoryAdapter } from './store';
import {
  buildSessionSteps,
  formatCountdown,
  formatDurationHhMm,
  SessionRuntime,
} from './sessionRuntime';

describe('buildSessionSteps', () => {
  it('builds Duration, Open end, and interval steps', () => {
    const durationStep = buildSessionSteps([
      createRoutine({ mode: 0, minutes: 20, delaySeconds: 15, intervalCount: 1, intervalMinutes: 5 }),
    ])[0];
    expect(durationStep).toEqual({
      duration: 20 * 60_000,
      delay: 15_000,
      interval: 5 * 60_000,
    });

    const openEndStep = buildSessionSteps([
      createRoutine({ mode: 1, minutes: 30, delaySeconds: 0, intervalCount: 0, intervalMinutes: 5 }),
    ])[0];
    expect(openEndStep).toEqual({
      duration: 0,
      delay: 0,
      interval: 0,
    });
  });

  it('computes Until-time duration for same day and rolls to next day when delay crosses target', () => {
    const now = new Date(2026, 11, 26, 10, 0, 0, 0);

    const sameDay = buildSessionSteps(
      [createRoutine({ mode: 2, untilHour: 11, untilMinute: 30, delaySeconds: 60 })],
      now,
    )[0];
    // 90 minutes - 1 minute delay = 89 minutes
    expect(sameDay.duration).toBe(89 * 60_000);
    expect(sameDay.delay).toBe(60_000);

    // Target 10:01 with 60s delay => finishes at/after target => rolls to next day (24h - 0m = 24h)
    const nextDay = buildSessionSteps(
      [createRoutine({ mode: 2, untilHour: 10, untilMinute: 1, delaySeconds: 60 })],
      now,
    )[0];
    expect(nextDay.duration).toBe(24 * 60 * 60_000);
  });

  it('rejects empty selection and non-duration routines inside sequences', () => {
    expect(() => buildSessionSteps([])).toThrow('No routines selected');
    expect(() =>
      buildSessionSteps([
        createRoutine({ mode: 0, minutes: 5 }),
        createRoutine({ mode: 1 }),
      ]),
    ).toThrow('Sequences require duration routines');
  });
});

describe('time formatters', () => {
  it('formats HH:MM matching MeditationService.format', () => {
    expect(formatDurationHhMm(0)).toBe('00:00');
    expect(formatDurationHhMm(59_000)).toBe('00:00');
    expect(formatDurationHhMm(65 * 60_000)).toBe('01:05');
  });

  it('formats live countdown with seconds', () => {
    expect(formatCountdown(0)).toBe('00:00');
    expect(formatCountdown(9_100)).toBe('00:10');
    expect(formatCountdown(3_661_000)).toBe('01:01:01');
  });
});

describe('session recovery startup', () => {
  it('coalesces concurrent recovery calls to avoid duplicate or missed logs', async () => {
    const store = new Store(createMemoryAdapter());
    await store.checkpoint('Evening sit', 1_700_000_000_000, 45_000);
    const runtime = new SessionRuntime(store);

    const results = await Promise.all([
      runtime.recoverPendingSession(),
      runtime.recoverPendingSession(),
    ]);

    expect(results).toEqual([true, true]);
    expect(await store.logs()).toHaveLength(1);
  });
});
