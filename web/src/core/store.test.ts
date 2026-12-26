import { describe, expect, it } from 'vitest';
import { BACKUP_FORMAT, BACKUP_VERSION } from './backup';
import { MAX_SEQUENCE_LENGTH, ValidationError, createRoutine } from './models';
import { createDefaultGardenState } from './gardenModel';
import { Store, createMemoryAdapter } from './store';
import { createDefaultAiPreferences } from './aiSettings';

describe('Store', () => {
  it('initializes first-run default routines', async () => {
    const store = new Store(createMemoryAdapter());
    const routines = await store.routines();
    expect(routines.map((r) => [r.name, r.mode])).toEqual([
      ['Short meditation', 0],
      ['Free meditation', 1],
    ]);
  });

  it('omits logs shorter than 1 second and sorts logs descending by start', async () => {
    const store = new Store(createMemoryAdapter());
    await store.addLog('Too short', 1000, 999, true);
    await store.addLog('Earlier', 1000, 5000, true);
    await store.addLog('Later', 5000, 10000, false);

    const logs = await store.logs();
    expect(logs.map((l) => l.name)).toEqual(['Later', 'Earlier']);
  });

  it('recovers interrupted session from checkpoint and clears it', async () => {
    const store = new Store(createMemoryAdapter());
    await store.checkpoint('Evening sit', 1700000000000, 45000);
    expect(await store.recover()).toBe(true);
    expect(await store.getCheckpoint()).toBeUndefined();
    expect(await store.recover()).toBe(false);

    const logs = await store.logs();
    expect(logs).toHaveLength(1);
    expect(logs[0]).toMatchObject({
      name: 'Evening sit',
      start: 1700000000000,
      duration: 45000,
      completed: false,
      notes: '',
    });
  });

  it('restores atomically without mutating storage when archive contains an invalid entry', async () => {
    const store = new Store(createMemoryAdapter());
    const existing = createRoutine({ id: 'keep-1', name: 'Existing' });
    await store.saveRoutines([existing]);
    await store.saveChants([{ id: 'ch-1', name: 'Chant', text: 'Om' }]);

    const badArchive = JSON.stringify({
      format: BACKUP_FORMAT,
      version: BACKUP_VERSION,
      profiles: [createRoutine({ id: 'new-1', name: 'Valid New' })],
      logs: [{ id: 'l-bad', name: 'Bad', start: 0, duration: 5000, completed: true, notes: '' }],
      chants: [{ id: 'ch-2', name: 'New Chant', text: 'Text' }],
    });

    await expect(store.restore(badArchive)).rejects.toThrow(ValidationError);

    expect((await store.routines()).map((r) => r.id)).toEqual(['keep-1']);
    expect((await store.chants()).map((c) => c.id)).toEqual(['ch-1']);
    expect(await store.logs()).toEqual([]);
  });

  it('merges valid backup and excludes sequence/garden from export', async () => {
    const store = new Store(createMemoryAdapter());
    await store.saveRoutines([createRoutine({ id: 'r-1', name: 'Original' })]);
    await store.saveSequence([createRoutine({ id: 'seq-1', name: 'Seq step' })]);
    const garden = { ...createDefaultGardenState(), direction: Math.PI / 4 };
    await store.saveGarden(garden);
    expect(await store.garden()).toEqual(garden);

    const incoming = JSON.stringify({
      format: BACKUP_FORMAT,
      version: BACKUP_VERSION,
      profiles: [
        createRoutine({ id: 'r-1', name: 'Duplicate Should Skip' }),
        createRoutine({ id: 'r-2', name: 'Imported' }),
      ],
      logs: [
        { id: 'l-1', name: 'Old', start: 1000, duration: 5000, completed: true, notes: '' },
        { id: 'l-2', name: 'New', start: 9000, duration: 5000, completed: true, notes: '' },
      ],
      chants: [{ id: 'c-1', name: 'Refuge', text: 'Buddham...' }],
    });

    await store.restore(incoming);
    expect((await store.routines()).map((r) => [r.id, r.name])).toEqual([
      ['r-1', 'Original'],
      ['r-2', 'Imported'],
    ]);
    expect((await store.logs()).map((l) => l.id)).toEqual(['l-2', 'l-1']);
    expect((await store.chants()).map((c) => c.id)).toEqual(['c-1']);

    const exported = JSON.parse(await store.backup()) as Record<string, unknown>;
    expect(exported).not.toHaveProperty('sequence');
    expect(exported).not.toHaveProperty('garden');
    expect(exported).not.toHaveProperty('checkpoint');
  });

  it('persists optional generated garden images without including them or API keys in backups', async () => {
    const store = new Store(createMemoryAdapter());
    const image = new Blob(['generated garden'], { type: 'image/png' });
    await store.saveGarden({ ...createDefaultGardenState(), aiImage: image });

    const restoredGarden = await store.garden();
    expect(restoredGarden.aiImage?.type).toBe('image/png');
    expect(await restoredGarden.aiImage?.text()).toBe('generated garden');

    const preferences = createDefaultAiPreferences();
    preferences.keyStorage = 'persistent';
    preferences.persistentKeys.openai = 'test-secret-key';
    await store.saveAiPreferences(preferences);
    expect(await store.aiPreferences()).toEqual(preferences);

    const backup = await store.backup();
    expect(backup).not.toContain('generated garden');
    expect(backup).not.toContain('test-secret-key');
  });

  it('caps saved sequence length at 20 routines', async () => {
    const store = new Store(createMemoryAdapter());
    const many = Array.from({ length: 25 }, (_, i) =>
      createRoutine({ id: `s-${i}`, name: `Step ${i}` }),
    );
    await store.saveSequence(many);
    expect(await store.sequence()).toHaveLength(MAX_SEQUENCE_LENGTH);
  });
});
