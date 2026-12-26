import { BUNDLED_AUDIO } from './audioAssets';

export type RoutineMode = 0 | 1 | 2;

export const ROUTINE_MODES: readonly string[] = ['Duration', 'Open end', 'Until...'];
export const ROUTINE_SOUNDS: readonly string[] = BUNDLED_AUDIO.map((a) => a.label);
export const ROUTINE_FILES: readonly string[] = BUNDLED_AUDIO.map((a) => a.file);

export const MAX_ROUTINE_NAME_LENGTH = 200;
export const MAX_SEQUENCE_LENGTH = 20;
export const MIN_LOG_DURATION_MS = 1_000;
export const MAX_LOG_DURATION_MS = 604_800_000; // 7 days

export interface Routine {
  id: string;
  name: string;
  audio: string;
  mode: RoutineMode;
  minutes: number;
  untilHour: number;
  untilMinute: number;
  delaySeconds: number;
  intervalMinutes: number;
  startSound: number;
  endSound: number;
  intervalSound: number;
  startCount: number;
  endCount: number;
  intervalCount: number;
  volume: number;
  vibration: boolean;
  sound: boolean;
  loop: boolean;
  shake: boolean;
}

export interface LogEntry {
  id: string;
  name: string;
  start: number;
  duration: number;
  completed: boolean;
  notes: string;
}

export interface Chant {
  id: string;
  name: string;
  text: string;
}

export interface SessionCheckpoint {
  name: string;
  start: number;
  duration: number;
}

export class ValidationError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'ValidationError';
  }
}

export function generateId(): string {
  return crypto.randomUUID();
}

export function createRoutine(overrides: Partial<Routine> = {}): Routine {
  return {
    id: overrides.id ?? generateId(),
    name: overrides.name ?? 'Meditation',
    audio: overrides.audio ?? '',
    mode: overrides.mode ?? 0,
    minutes: overrides.minutes ?? 30,
    untilHour: overrides.untilHour ?? 12,
    untilMinute: overrides.untilMinute ?? 0,
    delaySeconds: overrides.delaySeconds ?? 0,
    intervalMinutes: overrides.intervalMinutes ?? 5,
    startSound: overrides.startSound ?? 0,
    endSound: overrides.endSound ?? 1,
    intervalSound: overrides.intervalSound ?? 2,
    startCount: overrides.startCount ?? 3,
    endCount: overrides.endCount ?? 1,
    intervalCount: overrides.intervalCount ?? 0,
    volume: overrides.volume ?? 80,
    vibration: overrides.vibration ?? false,
    sound: overrides.sound ?? true,
    loop: overrides.loop ?? false,
    shake: overrides.shake ?? false,
  };
}

export function defaultRoutines(): Routine[] {
  return [
    createRoutine({ name: 'Short meditation', mode: 0 }),
    createRoutine({ name: 'Free meditation', mode: 1 }),
  ];
}

export function cloneRoutine(routine: Routine): Routine {
  return parseRoutine({ ...routine });
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function boundedInt(
  obj: Record<string, unknown>,
  key: string,
  min: number,
  max: number,
  fallback: number,
): number {
  const raw = obj[key];
  if (raw === undefined || raw === null) {
    return fallback;
  }
  if (typeof raw !== 'number' || !Number.isFinite(raw)) {
    throw new ValidationError(`Invalid ${key}`);
  }
  const n = Math.trunc(raw);
  if (n !== raw || n < min || n > max) {
    throw new ValidationError(`Invalid ${key}`);
  }
  return n;
}

function optionalBoolean(
  obj: Record<string, unknown>,
  key: string,
  fallback: boolean,
): boolean {
  const raw = obj[key];
  if (raw === undefined || raw === null) {
    return fallback;
  }
  if (typeof raw !== 'boolean') {
    throw new ValidationError(`Invalid ${key}`);
  }
  return raw;
}

function optionalString(
  obj: Record<string, unknown>,
  key: string,
  fallback: string,
): string {
  const raw = obj[key];
  if (raw === undefined || raw === null) {
    return fallback;
  }
  if (typeof raw !== 'string') {
    throw new ValidationError(`Invalid ${key}`);
  }
  return raw;
}

export function parseRoutine(raw: unknown): Routine {
  if (!isRecord(raw)) {
    throw new ValidationError('Invalid routine entry');
  }
  const id = raw.id;
  const name = raw.name;
  if (typeof id !== 'string' || id.length === 0) {
    throw new ValidationError('Invalid routine name or ID');
  }
  if (
    typeof name !== 'string' ||
    name.trim().length === 0 ||
    name.length > MAX_ROUTINE_NAME_LENGTH
  ) {
    throw new ValidationError('Invalid routine name or ID');
  }

  return {
    id,
    name,
    mode: boundedInt(raw, 'mode', 0, 2, 0) as RoutineMode,
    minutes: boundedInt(raw, 'minutes', 1, 1200, 30),
    untilHour: boundedInt(raw, 'untilHour', 0, 23, 12),
    untilMinute: boundedInt(raw, 'untilMinute', 0, 59, 0),
    delaySeconds: boundedInt(raw, 'delaySeconds', 0, 600, 0),
    intervalMinutes: boundedInt(raw, 'intervalMinutes', 1, 300, 5),
    startSound: boundedInt(raw, 'startSound', 0, 4, 0),
    endSound: boundedInt(raw, 'endSound', 0, 4, 1),
    intervalSound: boundedInt(raw, 'intervalSound', 0, 4, 2),
    startCount: boundedInt(raw, 'startCount', 0, 10, 3),
    endCount: boundedInt(raw, 'endCount', 0, 10, 1),
    intervalCount: boundedInt(raw, 'intervalCount', 0, 10, 0),
    volume: boundedInt(raw, 'volume', 0, 100, 80),
    vibration: optionalBoolean(raw, 'vibration', false),
    sound: optionalBoolean(raw, 'sound', true),
    loop: optionalBoolean(raw, 'loop', false),
    shake: optionalBoolean(raw, 'shake', false),
    audio: optionalString(raw, 'audio', ''),
  };
}

export function parseLogEntry(raw: unknown): LogEntry {
  if (!isRecord(raw)) {
    throw new ValidationError('Invalid log entry');
  }
  const { id, name, start, duration } = raw;
  if (typeof id !== 'string' || id.length === 0) {
    throw new ValidationError('Invalid log entry');
  }
  if (typeof name !== 'string' || name.length === 0) {
    throw new ValidationError('Invalid log entry');
  }
  if (typeof start !== 'number' || !Number.isFinite(start) || start <= 0) {
    throw new ValidationError('Invalid log entry');
  }
  if (
    typeof duration !== 'number' ||
    !Number.isFinite(duration) ||
    duration <= 0 ||
    duration > MAX_LOG_DURATION_MS
  ) {
    throw new ValidationError('Invalid log entry');
  }

  return {
    id,
    name,
    start,
    duration,
    completed: optionalBoolean(raw, 'completed', false),
    notes: optionalString(raw, 'notes', ''),
  };
}

export function parseChant(raw: unknown): Chant {
  if (!isRecord(raw)) {
    throw new ValidationError('Invalid chant entry');
  }
  const { id, name, text } = raw;
  if (typeof id !== 'string' || id.length === 0) {
    throw new ValidationError('Invalid chant entry');
  }
  if (typeof name !== 'string') {
    throw new ValidationError('Invalid chant entry');
  }
  if (typeof text !== 'string') {
    throw new ValidationError('Invalid chant entry');
  }
  return { id, name, text };
}
