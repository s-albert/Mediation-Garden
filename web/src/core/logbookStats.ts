import { type LogEntry } from './models';

export interface DailyBar {
  dateKey: string;
  label: string;
  durationMs: number;
  ratio: number; // 0..1
}

export interface LogbookStats {
  totalCount: number;
  totalMs: number;
  todayMs: number;
  last7DaysMs: number;
  streakDays: number;
  bars: DailyBar[];
  practicedDatesAsc: string[];
}

const DAY_NAMES = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'] as const;

export function toLocalDateKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function epochToLocalDateKey(epochMs: number): string {
  return toLocalDateKey(new Date(epochMs));
}

function addLocalDays(date: Date, delta: number): Date {
  const copy = new Date(date.getFullYear(), date.getMonth(), date.getDate());
  copy.setDate(copy.getDate() + delta);
  return copy;
}

export function computeLogbookStats(
  logs: readonly LogEntry[],
  now: Date = new Date(),
): LogbookStats {
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const todayKey = toLocalDateKey(today);
  const weekStartKey = toLocalDateKey(addLocalDays(today, -6));

  let totalMs = 0;
  let todayMs = 0;
  let last7DaysMs = 0;
  const daily = new Map<string, number>();

  for (const entry of logs) {
    totalMs += entry.duration;
    const key = epochToLocalDateKey(entry.start);
    daily.set(key, (daily.get(key) ?? 0) + entry.duration);
    if (key === todayKey) {
      todayMs += entry.duration;
    }
    if (key >= weekStartKey && key <= todayKey) {
      last7DaysMs += entry.duration;
    }
  }

  // Matches Android LogbookScreen: streak counts from today if practiced, else yesterday.
  let streakDays = 0;
  let cursor = daily.has(todayKey) ? today : addLocalDays(today, -1);
  while (daily.has(toLocalDateKey(cursor))) {
    streakDays++;
    cursor = addLocalDays(cursor, -1);
  }

  let maxDuration = 60_000;
  const rawBars: Array<{ dateKey: string; label: string; durationMs: number }> = [];
  for (let offset = -6; offset <= 0; offset++) {
    const day = addLocalDays(today, offset);
    const key = toLocalDateKey(day);
    const durationMs = daily.get(key) ?? 0;
    if (durationMs > maxDuration) {
      maxDuration = durationMs;
    }
    rawBars.push({
      dateKey: key,
      label: DAY_NAMES[day.getDay()],
      durationMs,
    });
  }

  const practicedDatesAsc = [...daily.keys()].sort();

  return {
    totalCount: logs.length,
    totalMs,
    todayMs,
    last7DaysMs,
    streakDays,
    bars: rawBars.map((b) => ({
      ...b,
      ratio: b.durationMs / maxDuration,
    })),
    practicedDatesAsc,
  };
}

export function findPreviousDate(
  practicedDatesAsc: readonly string[],
  currentKey: string,
): string | null {
  for (let i = practicedDatesAsc.length - 1; i >= 0; i--) {
    if (practicedDatesAsc[i] < currentKey) {
      return practicedDatesAsc[i];
    }
  }
  return null;
}

export function findNextDate(
  practicedDatesAsc: readonly string[],
  currentKey: string,
): string | null {
  for (let i = 0; i < practicedDatesAsc.length; i++) {
    if (practicedDatesAsc[i] > currentKey) {
      return practicedDatesAsc[i];
    }
  }
  return null;
}
