import { describe, expect, it } from 'vitest';
import {
  BACKUP_FORMAT,
  BACKUP_VERSION,
  mergeById,
  parseBackup,
  serializeBackup,
} from './backup';
import {
  MAX_LOG_DURATION_MS,
  ValidationError,
  createRoutine,
  parseRoutine,
} from './models';

describe('JSON v1 backup compatibility', () => {
  it('round-trips a full Meditation Garden Android archive', () => {
    const routine = createRoutine({
      id: 'r-1',
      name: 'Morning Sit',
      mode: 0,
      minutes: 25,
      untilHour: 7,
      untilMinute: 30,
      delaySeconds: 15,
      intervalMinutes: 10,
      startSound: 0,
      endSound: 1,
      intervalSound: 4,
      startCount: 3,
      endCount: 1,
      intervalCount: 1,
      volume: 65,
      vibration: true,
      sound: true,
      loop: false,
      shake: true,
      audio: 'content://example/audio.mp3',
    });
    const json = serializeBackup({
      profiles: [routine],
      logs: [
        {
          id: 'l-1',
          name: 'Morning Sit',
          start: 1700000000000,
          duration: 1500000,
          completed: true,
          notes: 'Calm breath',
        },
      ],
      chants: [{ id: 'c-1', name: 'Heart Sutra', text: 'Gate gate...' }],
    });

    const parsed = parseBackup(json);
    expect(parsed.format).toBe(BACKUP_FORMAT);
    expect(parsed.version).toBe(BACKUP_VERSION);
    expect(parsed.profiles).toEqual([routine]);
    expect(parsed.logs).toHaveLength(1);
    expect(parsed.logs[0].notes).toBe('Calm breath');
    expect(parsed.chants).toEqual([
      { id: 'c-1', name: 'Heart Sutra', text: 'Gate gate...' },
    ]);
  });

  it('applies model defaults for missing optional legacy routine fields', () => {
    const r = parseRoutine({ id: 'legacy-1', name: 'Legacy' });
    expect(r.mode).toBe(0);
    expect(r.minutes).toBe(30);
    expect(r.untilHour).toBe(12);
    expect(r.untilMinute).toBe(0);
    expect(r.delaySeconds).toBe(0);
    expect(r.intervalMinutes).toBe(5);
    expect(r.startSound).toBe(0);
    expect(r.endSound).toBe(1);
    expect(r.intervalSound).toBe(2);
    expect(r.startCount).toBe(3);
    expect(r.endCount).toBe(1);
    expect(r.intervalCount).toBe(0);
    expect(r.volume).toBe(80);
    expect(r.vibration).toBe(false);
    expect(r.sound).toBe(true);
    expect(r.loop).toBe(false);
    expect(r.shake).toBe(false);
    expect(r.audio).toBe('');
  });

  it('rejects unsupported format, version, malformed JSON, and invalid entries', () => {
    expect(() => parseBackup('{not json')).toThrow(ValidationError);
    expect(() =>
      parseBackup(JSON.stringify({ format: 'Other', version: 1, profiles: [], logs: [], chants: [] })),
    ).toThrow(ValidationError);
    expect(() =>
      parseBackup(JSON.stringify({ format: BACKUP_FORMAT, version: 2, profiles: [], logs: [], chants: [] })),
    ).toThrow(ValidationError);
    expect(() =>
      parseBackup(
        JSON.stringify({
          format: BACKUP_FORMAT,
          version: 1,
          profiles: [{ id: 'bad', name: '   ' }],
          logs: [],
          chants: [],
        }),
      ),
    ).toThrow(ValidationError);
    expect(() =>
      parseBackup(
        JSON.stringify({
          format: BACKUP_FORMAT,
          version: 1,
          profiles: [{ id: 'bad', name: 'Too long', minutes: 1201 }],
          logs: [],
          chants: [],
        }),
      ),
    ).toThrow(ValidationError);
    expect(() =>
      parseBackup(
        JSON.stringify({
          format: BACKUP_FORMAT,
          version: 1,
          profiles: [],
          logs: [
            {
              id: 'l-bad',
              name: 'Too long',
              start: 1000,
              duration: MAX_LOG_DURATION_MS + 1,
              completed: true,
              notes: '',
            },
          ],
          chants: [],
        }),
      ),
    ).toThrow(ValidationError);
    expect(() =>
      parseBackup(
        JSON.stringify({
          format: BACKUP_FORMAT,
          version: 1,
          profiles: [],
          logs: [],
          chants: [{ id: '', name: 'Empty ID', text: 'abc' }],
        }),
      ),
    ).toThrow(ValidationError);
  });

  it('merges by stable ID, keeping existing entries and skipping duplicates', () => {
    const merged = mergeById(
      [
        { id: '1', label: 'existing-1' },
        { id: '2', label: 'existing-2' },
      ],
      [
        { id: '2', label: 'incoming-duplicate' },
        { id: '3', label: 'incoming-3' },
      ],
    );
    expect(merged).toEqual([
      { id: '1', label: 'existing-1' },
      { id: '2', label: 'existing-2' },
      { id: '3', label: 'incoming-3' },
    ]);
  });
});
