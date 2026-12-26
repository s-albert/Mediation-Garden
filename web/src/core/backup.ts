import {
  type Chant,
  type LogEntry,
  type Routine,
  ValidationError,
  isRecord,
  parseChant,
  parseLogEntry,
  parseRoutine,
} from './models';

export const BACKUP_FORMAT = 'Meditation Garden Android';
export const BACKUP_VERSION = 1;

export interface BackupArchive {
  format: typeof BACKUP_FORMAT;
  version: typeof BACKUP_VERSION;
  profiles: Routine[];
  logs: LogEntry[];
  chants: Chant[];
}

export function sortLogsDescending(logs: readonly LogEntry[]): LogEntry[] {
  return [...logs].sort((a, b) => b.start - a.start);
}

export function mergeById<T extends { id: string }>(
  existing: readonly T[],
  incoming: readonly T[],
): T[] {
  const seen = new Set<string>();
  const result: T[] = [];
  for (const item of existing) {
    seen.add(item.id);
    result.push(item);
  }
  for (const item of incoming) {
    if (!seen.has(item.id)) {
      seen.add(item.id);
      result.push(item);
    }
  }
  return result;
}

export function serializeBackup(data: {
  profiles: readonly Routine[];
  logs: readonly LogEntry[];
  chants: readonly Chant[];
}): string {
  const archive: BackupArchive = {
    format: BACKUP_FORMAT,
    version: BACKUP_VERSION,
    profiles: [...data.profiles],
    logs: [...data.logs],
    chants: [...data.chants],
  };
  return JSON.stringify(archive, null, 2);
}

/**
 * Parse and validate the entire archive before returning.
 * Throws ValidationError on malformed JSON, unsupported format/version, or any invalid record.
 */
export function parseBackup(json: string): BackupArchive {
  let root: unknown;
  try {
    root = JSON.parse(json);
  } catch (cause) {
    throw new ValidationError(
      cause instanceof Error ? `Invalid JSON backup: ${cause.message}` : 'Invalid JSON backup',
    );
  }

  if (
    !isRecord(root) ||
    root.format !== BACKUP_FORMAT ||
    root.version !== BACKUP_VERSION
  ) {
    throw new ValidationError(
      'Unsupported backup. Select a Meditation Garden Android JSON backup.',
    );
  }

  if (!Array.isArray(root.profiles) || !Array.isArray(root.logs) || !Array.isArray(root.chants)) {
    throw new ValidationError(
      'Unsupported backup. Missing profiles, logs, or chants array.',
    );
  }

  const profiles = root.profiles.map((entry) => parseRoutine(entry));
  const logs = root.logs.map((entry) => parseLogEntry(entry));
  const chants = root.chants.map((entry) => parseChant(entry));

  return {
    format: BACKUP_FORMAT,
    version: BACKUP_VERSION,
    profiles,
    logs,
    chants,
  };
}
