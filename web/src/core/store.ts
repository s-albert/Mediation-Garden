import { type DBSchema, type IDBPDatabase, openDB } from 'idb';
import {
  mergeById,
  parseBackup,
  serializeBackup,
  sortLogsDescending,
} from './backup';
import {
  type Chant,
  type LogEntry,
  MAX_SEQUENCE_LENGTH,
  MIN_LOG_DURATION_MS,
  type Routine,
  type SessionCheckpoint,
  defaultRoutines,
  generateId,
  parseChant,
  parseLogEntry,
  parseRoutine,
} from './models';
import {
  type GardenState,
  createDefaultGardenState,
  parseGardenState,
} from './gardenModel';
import {
  type AiPreferences,
  createDefaultAiPreferences,
  parseAiPreferences,
} from './aiSettings';

export const DB_NAME = 'meditation-garden';
export const DB_VERSION = 1;

export type KvKey =
  | 'profiles'
  | 'sequence'
  | 'logs'
  | 'chants'
  | 'checkpoint'
  | 'settings'
  | 'garden';

interface MeditationGardenDB extends DBSchema {
  kv: {
    key: KvKey;
    value: unknown;
  };
  audioBlobs: {
    key: string;
    value: Blob;
  };
}

export interface StorageAdapter {
  get<T = unknown>(key: KvKey): Promise<T | undefined>;
  has(key: KvKey): Promise<boolean>;
  set(key: KvKey, value: unknown): Promise<void>;
  delete(key: KvKey): Promise<void>;
  /** Write multiple keys and optionally delete keys in one atomic transaction. */
  commit(
    writes: Partial<Record<KvKey, unknown>>,
    deletes?: readonly KvKey[],
  ): Promise<void>;
  getAudioBlob(key: string): Promise<Blob | undefined>;
  putAudioBlob(key: string, blob: Blob): Promise<void>;
  deleteAudioBlob(key: string): Promise<void>;
}

export function createIndexedDbAdapter(): StorageAdapter {
  let dbPromise: Promise<IDBPDatabase<MeditationGardenDB>> | null = null;

  const getDb = (): Promise<IDBPDatabase<MeditationGardenDB>> => {
    if (!dbPromise) {
      dbPromise = openDB<MeditationGardenDB>(DB_NAME, DB_VERSION, {
        upgrade(db) {
          if (!db.objectStoreNames.contains('kv')) {
            db.createObjectStore('kv');
          }
          if (!db.objectStoreNames.contains('audioBlobs')) {
            db.createObjectStore('audioBlobs');
          }
        },
      });
    }
    return dbPromise;
  };

  return {
    async get<T>(key: KvKey): Promise<T | undefined> {
      const db = await getDb();
      return (await db.get('kv', key)) as T | undefined;
    },
    async has(key: KvKey): Promise<boolean> {
      const db = await getDb();
      const found = await db.getKey('kv', key);
      return found !== undefined;
    },
    async set(key: KvKey, value: unknown): Promise<void> {
      const db = await getDb();
      await db.put('kv', value, key);
    },
    async delete(key: KvKey): Promise<void> {
      const db = await getDb();
      await db.delete('kv', key);
    },
    async commit(writes, deletes = []): Promise<void> {
      const db = await getDb();
      const tx = db.transaction('kv', 'readwrite');
      for (const [k, v] of Object.entries(writes) as Array<[KvKey, unknown]>) {
        tx.store.put(v, k);
      }
      for (const k of deletes) {
        tx.store.delete(k);
      }
      await tx.done;
    },
    async getAudioBlob(key: string): Promise<Blob | undefined> {
      const db = await getDb();
      return db.get('audioBlobs', key);
    },
    async putAudioBlob(key: string, blob: Blob): Promise<void> {
      const db = await getDb();
      await db.put('audioBlobs', blob, key);
    },
    async deleteAudioBlob(key: string): Promise<void> {
      const db = await getDb();
      await db.delete('audioBlobs', key);
    },
  };
}

export function createMemoryAdapter(): StorageAdapter {
  const kv = new Map<KvKey, unknown>();
  const blobs = new Map<string, Blob>();

  return {
    async get<T>(key: KvKey): Promise<T | undefined> {
      const value = kv.get(key);
      return value === undefined ? undefined : (structuredClone(value) as T);
    },
    async has(key: KvKey): Promise<boolean> {
      return kv.has(key);
    },
    async set(key: KvKey, value: unknown): Promise<void> {
      kv.set(key, structuredClone(value));
    },
    async delete(key: KvKey): Promise<void> {
      kv.delete(key);
    },
    async commit(writes, deletes = []): Promise<void> {
      for (const [k, v] of Object.entries(writes) as Array<[KvKey, unknown]>) {
        kv.set(k, structuredClone(v));
      }
      for (const k of deletes) {
        kv.delete(k);
      }
    },
    async getAudioBlob(key: string): Promise<Blob | undefined> {
      return blobs.get(key);
    },
    async putAudioBlob(key: string, blob: Blob): Promise<void> {
      blobs.set(key, blob);
    },
    async deleteAudioBlob(key: string): Promise<void> {
      blobs.delete(key);
    },
  };
}

export class Store {
  private readonly adapter: StorageAdapter;

  constructor(adapter: StorageAdapter = createIndexedDbAdapter()) {
    this.adapter = adapter;
  }

  private async readArray(key: KvKey): Promise<unknown[]> {
    const raw = await this.adapter.get(key);
    if (raw === undefined || raw === null) {
      return [];
    }
    if (!Array.isArray(raw)) {
      throw new Error(`Cannot read ${key}. Export your data before resetting.`);
    }
    return raw;
  }

  async routines(): Promise<Routine[]> {
    if (!(await this.adapter.has('profiles'))) {
      const defaults = defaultRoutines();
      await this.saveRoutines(defaults);
      return defaults;
    }
    const items = await this.readArray('profiles');
    return items.map((item) => parseRoutine(item));
  }

  async saveRoutines(list: readonly Routine[]): Promise<void> {
    await this.adapter.set('profiles', list.map((r) => parseRoutine(r)));
  }

  async sequence(): Promise<Routine[]> {
    const items = await this.readArray('sequence');
    const result: Routine[] = [];
    for (const item of items) {
      try {
        result.push(parseRoutine(item));
      } catch {
        // Matches Store.kt: ignore invalid entries in local sequence cache.
      }
    }
    return result.slice(0, MAX_SEQUENCE_LENGTH);
  }

  async saveSequence(list: readonly Routine[]): Promise<void> {
    const validated = list.slice(0, MAX_SEQUENCE_LENGTH).map((r) => parseRoutine(r));
    await this.adapter.set('sequence', validated);
  }

  async logs(): Promise<LogEntry[]> {
    const items = await this.readArray('logs');
    return items.map((item) => parseLogEntry(item));
  }

  async saveLogs(list: readonly LogEntry[]): Promise<void> {
    const sorted = sortLogsDescending(list.map((entry) => parseLogEntry(entry)));
    await this.adapter.set('logs', sorted);
  }

  async chants(): Promise<Chant[]> {
    const items = await this.readArray('chants');
    return items.map((item) => parseChant(item));
  }

  async saveChants(list: readonly Chant[]): Promise<void> {
    await this.adapter.set('chants', list.map((c) => parseChant(c)));
  }

  async addLog(
    name: string,
    start: number,
    duration: number,
    completed: boolean,
  ): Promise<void> {
    if (duration < MIN_LOG_DURATION_MS) return;
    const existing = await this.logs();
    const entry: LogEntry = {
      id: generateId(),
      name,
      start,
      duration,
      completed,
      notes: '',
    };
    await this.saveLogs([...existing, entry]);
  }

  async finishSession(
    name: string,
    start: number,
    duration: number,
    completed: boolean,
  ): Promise<void> {
    const existing = await this.logs();
    const next =
      duration >= MIN_LOG_DURATION_MS
        ? [
            ...existing,
            {
              id: generateId(),
              name,
              start,
              duration,
              completed,
              notes: '',
            },
          ]
        : existing;
    await this.adapter.commit(
      { logs: sortLogsDescending(next) },
      ['checkpoint'],
    );
  }

  async backup(): Promise<string> {
    const profiles = await this.routines();
    const logs = await this.logs();
    const chants = await this.chants();
    return serializeBackup({ profiles, logs, chants });
  }

  /** Validate the entire archive before one atomic write; merge by stable IDs. */
  async restore(json: string): Promise<void> {
    const archive = parseBackup(json);
    const existingProfiles = await this.routines();
    const existingLogs = await this.logs();
    const existingChants = await this.chants();

    await this.adapter.commit({
      profiles: mergeById(existingProfiles, archive.profiles),
      logs: sortLogsDescending(mergeById(existingLogs, archive.logs)),
      chants: mergeById(existingChants, archive.chants),
    });
  }

  async checkpoint(name: string, start: number, duration: number): Promise<void> {
    const payload: SessionCheckpoint = { name, start, duration };
    await this.adapter.set('checkpoint', payload);
  }

  async getCheckpoint(): Promise<SessionCheckpoint | undefined> {
    return this.adapter.get<SessionCheckpoint>('checkpoint');
  }

  async clearCheckpoint(): Promise<void> {
    await this.adapter.delete('checkpoint');
  }

  async recover(): Promise<boolean> {
    const pending = await this.getCheckpoint();
    if (!pending) return false;
    await this.finishSession(
      pending.name || 'Interrupted session',
      pending.start,
      pending.duration,
      false,
    );
    return true;
  }

  async garden(): Promise<GardenState> {
    const raw = await this.adapter.get('garden');
    return raw === undefined ? createDefaultGardenState() : parseGardenState(raw);
  }

  async saveGarden(state: GardenState): Promise<void> {
    await this.adapter.set('garden', parseGardenState(state));
  }

  async aiPreferences(): Promise<AiPreferences> {
    const raw = await this.adapter.get('settings');
    return raw === undefined ? createDefaultAiPreferences() : parseAiPreferences(raw);
  }

  async saveAiPreferences(preferences: AiPreferences): Promise<void> {
    await this.adapter.set('settings', parseAiPreferences(preferences));
  }

  async getAudioBlob(key: string): Promise<Blob | undefined> {
    return this.adapter.getAudioBlob(key);
  }

  async putAudioBlob(key: string, blob: Blob): Promise<void> {
    await this.adapter.putAudioBlob(key, blob);
  }

  async deleteAudioBlob(key: string): Promise<void> {
    await this.adapter.deleteAudioBlob(key);
  }
}

export const defaultStore = new Store();
