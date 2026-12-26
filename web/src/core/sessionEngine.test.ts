import { beforeEach, describe, expect, it } from 'vitest';
import { SessionEngine, type SessionStep } from './sessionEngine';

describe('SessionEngine', () => {
  let now = 0;
  let events: string[] = [];

  beforeEach(() => {
    now = 0;
    events = [];
  });

  function engine(...steps: SessionStep[]): SessionEngine {
    return new SessionEngine(steps, () => now, {
      onStart(index) {
        events.push(`start${index}`);
      },
      onInterval(index) {
        events.push(`bell${index}`);
      },
      onEnd(index, elapsed, completed) {
        events.push(`end${index}:${elapsed}:${completed}`);
      },
    });
  }

  it('delayPauseAndFinish', () => {
    const e = engine({ duration: 60000, delay: 10000, interval: 20000 });
    e.start();
    now = 5000;
    e.pause();
    now = 90000;
    e.resume();
    expect(e.delayRemaining()).toBe(5000);
    now = 95000;
    e.tick();
    expect(events).toEqual(['start0']);
    now = 115000;
    e.tick();
    expect(e.elapsed()).toBe(20000);
    e.pause();
    now = 215000;
    e.resume();
    expect(e.elapsed()).toBe(20000);
    expect(e.remaining()).toBe(40000);
    now = 255000;
    e.tick();
    expect(e.state()).toBe('FINISHED');
    expect(e.active()).toBe(false);
    expect(events).toEqual(['start0', 'bell0', 'end0:60000:true']);
  });

  it('sequenceHasNoIntervalAtEndAndStartsNextStep', () => {
    const e = engine(
      { duration: 1000, delay: 0, interval: 1000 },
      { duration: 2000, delay: 0, interval: 0 },
    );
    e.start();
    now = 1000;
    e.tick();
    expect(events).toEqual(['start0', 'end0:1000:true', 'start1']);
    expect(e.index()).toBe(1);
    now = 3000;
    e.tick();
    e.tick();
    e.stop();
    expect(events).toHaveLength(4);
    expect(events[3]).toBe('end1:2000:true');
  });

  it('openEndStopsOnceAndExcludesPause', () => {
    const e = engine({ duration: 0, delay: 0, interval: 0 });
    e.start();
    now = 1000;
    e.pause();
    now = 10000;
    e.resume();
    now = 12000;
    e.stop();
    e.stop();
    expect(events).toEqual(['start0', 'end0:3000:false']);
  });

  it('stoppingInPreparationDoesNotLogMeditation', () => {
    const e = engine({ duration: 1000, delay: 10000, interval: 0 });
    e.start();
    now = 5000;
    e.stop();
    expect(events).toEqual([]);
  });

  it('delayedTickDoesNotBurstBells', () => {
    const e = engine({ duration: 60000, delay: 0, interval: 5000 });
    e.start();
    now = 26000;
    e.tick();
    e.tick();
    expect(events).toEqual(['start0', 'bell0']);
    now = 30000;
    e.tick();
    expect(events).toHaveLength(3);
  });

  it('rejects empty sequence and negative times', () => {
    expect(() => engine()).toThrow('Empty sequence');
    expect(() => engine({ duration: -1, delay: 0, interval: 0 })).toThrow('Negative time');
    expect(() => engine({ duration: 0, delay: -1, interval: 0 })).toThrow('Negative time');
    expect(() => engine({ duration: 0, delay: 0, interval: -1 })).toThrow('Negative time');
  });
});
