import { useEffect, useState } from 'react';
import { Icon, type IconName } from './components/Icon';
import { ChantsScreen } from './screens/ChantsScreen';
import { GardenScreen } from './screens/GardenScreen';
import { LogbookScreen } from './screens/LogbookScreen';
import { RoutinesScreen } from './screens/RoutinesScreen';
import { SequenceModal } from './screens/SequenceModal';
import { TimerScreen } from './screens/TimerScreen';
import { SettingsScreen } from './screens/SettingsScreen';
import { createDefaultGardenState } from './core/gardenModel';
import { cleanAndValidateAiKey, generateGardenImage, modifyChantText, normalizeAiBaseUrl, type AiClientConfiguration } from './core/aiClients';
import { type AiKeyStorage, type AiPreferences, type AiProvider, createDefaultAiPreferences } from './core/aiSettings';
import { type Chant, type LogEntry, type Routine } from './core/models';
import { defaultRuntime, type SessionSnapshot } from './core/sessionRuntime';
import { defaultStore } from './core/store';

type Tab = 'Timer' | 'Routines' | 'Chants' | 'Logbook' | 'Garden' | 'Settings';

interface NavItem {
  id: Exclude<Tab, 'Settings'>;
  label: string;
  icon: IconName;
}

const NAV_ITEMS: readonly NavItem[] = [
  { id: 'Timer', label: 'Timer', icon: 'meditation' },
  { id: 'Routines', label: 'Routines', icon: 'tune' },
  { id: 'Chants', label: 'Chants', icon: 'read' },
  { id: 'Logbook', label: 'Logbook', icon: 'sequence' },
  { id: 'Garden', label: 'Garden', icon: 'edit' },
];

export function App() {
  const [activeTab, setActiveTab] = useState<Tab>('Timer');
  const [isOnline, setIsOnline] = useState(() =>
    typeof navigator === 'undefined' ? true : navigator.onLine,
  );
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState('');
  const [aiSettingsError, setAiSettingsError] = useState('');
  const [gardenLoadError, setGardenLoadError] = useState('');
  const [routines, setRoutines] = useState<Routine[]>([]);
  const [sequence, setSequence] = useState<Routine[]>([]);
  const [chants, setChants] = useState<Chant[]>([]);
  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [garden, setGarden] = useState(createDefaultGardenState);
  const [aiPreferences, setAiPreferences] = useState(createDefaultAiPreferences);
  const [sessionAiKeys, setSessionAiKeys] = useState<Partial<Record<AiProvider, string>>>({});
  const [selectedRoutineId, setSelectedRoutineId] = useState('');
  const [snapshot, setSnapshot] = useState<SessionSnapshot>(() => defaultRuntime.snapshot());
  const [sequenceOpen, setSequenceOpen] = useState(false);
  const [toast, setToast] = useState('');

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        await defaultRuntime.recoverPendingSession();
        const [loadedRoutines, loadedSequence, loadedChants, loadedLogs] = await Promise.all([
          defaultStore.routines(),
          defaultStore.sequence(),
          defaultStore.chants(),
          defaultStore.logs(),
        ]);
        let loadedGarden = createDefaultGardenState();
        let gardenError = '';
        try {
          loadedGarden = await defaultStore.garden();
        } catch (error) {
          gardenError = error instanceof Error ? error.message : 'Saved garden data is invalid.';
        }
        let loadedAiPreferences = createDefaultAiPreferences();
        let aiSettingsError = '';
        try {
          loadedAiPreferences = await defaultStore.aiPreferences();
        } catch (error) {
          aiSettingsError = error instanceof Error ? error.message : 'Saved AI settings are invalid.';
        }
        if (cancelled) return;
        setRoutines(loadedRoutines);
        setSequence(loadedSequence);
        setChants(loadedChants);
        setLogs(loadedLogs);
        setGarden(loadedGarden);
        setGardenLoadError(gardenError);
        setAiPreferences(loadedAiPreferences);
        setAiSettingsError(aiSettingsError);
        setSelectedRoutineId(loadedRoutines[0]?.id ?? '');
      } catch (error) {
        if (!cancelled) {
          setLoadError(error instanceof Error ? error.message : 'Could not load saved data.');
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => defaultRuntime.subscribe(setSnapshot), []);

  useEffect(() => {
    const onOnline = () => setIsOnline(true);
    const onOffline = () => setIsOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, []);

  useEffect(() => {
    if (!toast) return;
    const timeout = window.setTimeout(() => setToast(''), 3000);
    return () => window.clearTimeout(timeout);
  }, [toast]);

  const saveRoutines = async (next: Routine[]) => {
    await defaultStore.saveRoutines(next);
    setRoutines(next);
    setSelectedRoutineId((current) =>
      next.some((routine) => routine.id === current) ? current : (next[0]?.id ?? ''),
    );
  };

  const saveSequence = async (next: Routine[]) => {
    await defaultStore.saveSequence(next);
    setSequence(next.slice(0, 20));
  };

  const saveChants = async (next: Chant[]) => {
    await defaultStore.saveChants(next);
    setChants(next);
  };

  const saveLogs = async (next: LogEntry[]) => {
    await defaultStore.saveLogs(next);
    setLogs([...next].sort((a, b) => b.start - a.start));
  };

  const saveGarden = async (next: typeof garden) => {
    await defaultStore.saveGarden(next);
    setGarden(next);
  };

  const resetGarden = async () => {
    const freshGarden = createDefaultGardenState();
    try {
      await defaultStore.saveGarden(freshGarden);
      setGarden(freshGarden);
      setGardenLoadError('');
      setToast('Garden reset.');
    } catch (error) {
      setToast(error instanceof Error ? `Could not reset garden: ${error.message}` : 'Could not reset garden.');
    }
  };

  const saveAiPreferences = async (next: AiPreferences) => {
    await defaultStore.saveAiPreferences(next);
    setAiPreferences(next);
    setAiSettingsError('');
  };

  const selectAiProvider = async (provider: AiProvider) => {
    await saveAiPreferences({ ...aiPreferences, provider });
  };

  const selectAiKeyStorage = async (keyStorage: AiKeyStorage) => {
    await saveAiPreferences({ ...aiPreferences, keyStorage });
  };

  const saveAiKey = async (provider: AiProvider, keyStorage: AiKeyStorage, rawKey: string) => {
    const key = cleanAndValidateAiKey(rawKey);
    const persistentKeys = { ...aiPreferences.persistentKeys };
    const nextSessionKeys = { ...sessionAiKeys };
    if (keyStorage === 'persistent') {
      persistentKeys[provider] = key;
      delete nextSessionKeys[provider];
    } else {
      delete persistentKeys[provider];
      nextSessionKeys[provider] = key;
    }
    await saveAiPreferences({ ...aiPreferences, provider, keyStorage, persistentKeys });
    setSessionAiKeys(nextSessionKeys);
  };

  const removeAiKey = async (provider: AiProvider) => {
    const persistentKeys = { ...aiPreferences.persistentKeys };
    const nextSessionKeys = { ...sessionAiKeys };
    delete persistentKeys[provider];
    delete nextSessionKeys[provider];
    await saveAiPreferences({ ...aiPreferences, persistentKeys });
    setSessionAiKeys(nextSessionKeys);
  };

  const saveAiBaseUrl = async (provider: AiProvider, url: string) => {
    const baseUrls = { ...aiPreferences.baseUrls, [provider]: normalizeAiBaseUrl(provider, url) };
    await saveAiPreferences({ ...aiPreferences, baseUrls });
  };

  const activeApiKey = aiPreferences.keyStorage === 'session'
    ? sessionAiKeys[aiPreferences.provider] ?? null
    : aiPreferences.persistentKeys[aiPreferences.provider] ?? null;
  const aiConfiguration: AiClientConfiguration | null = activeApiKey
    ? {
        provider: aiPreferences.provider,
        apiKey: activeApiKey,
        baseUrl: aiPreferences.baseUrls[aiPreferences.provider],
      }
    : null;

  const importBackup = async (json: string) => {
    await defaultStore.restore(json);
    const [nextRoutines, nextChants, nextLogs] = await Promise.all([
      defaultStore.routines(),
      defaultStore.chants(),
      defaultStore.logs(),
    ]);
    setRoutines(nextRoutines);
    setChants(nextChants);
    setLogs(nextLogs);
    setSelectedRoutineId((current) =>
      nextRoutines.some((routine) => routine.id === current)
        ? current
        : (nextRoutines[0]?.id ?? ''),
    );
  };

  const startSession = (steps: readonly Routine[]) => {
    try {
      defaultRuntime.start(steps);
      setActiveTab('Timer');
    } catch (error) {
      setToast(error instanceof Error ? error.message : 'Could not start the session.');
    }
  };

  const renderActiveScreen = () => {
    if (loading) {
      return <section className="card" role="status">Loading your meditation data…</section>;
    }
    if (loadError) {
      return <div className="error-banner" role="alert">{loadError}</div>;
    }

    switch (activeTab) {
      case 'Timer':
        return (
          <TimerScreen
            routines={routines}
            selectedRoutineId={selectedRoutineId}
            onSelectRoutineId={setSelectedRoutineId}
            snapshot={snapshot}
            onStartRoutine={(routine) => startSession([routine])}
            onTogglePause={() => defaultRuntime.togglePause()}
            onStop={() => defaultRuntime.stop()}
            onTriggerSound={(sound, volume) => defaultRuntime.triggerSound(sound, volume)}
            onOpenSequence={() => setSequenceOpen(true)}
            onToast={setToast}
          />
        );
      case 'Routines':
        return (
          <RoutinesScreen
            routines={routines}
            onSaveRoutines={saveRoutines}
            onStartRoutine={(routine) => startSession([routine])}
            onSaveAudioBlob={(id, blob) => defaultStore.putAudioBlob(id, blob)}
            onDeleteAudioBlob={(id) => defaultStore.deleteAudioBlob(id)}
            onToast={setToast}
          />
        );
      case 'Chants':
        return (
          <ChantsScreen
            chants={chants}
            onSaveChants={saveChants}
            onPlayMokugyo={() => defaultRuntime.triggerSound(3)}
            aiConfigured={Boolean(aiConfiguration)}
            onModifyText={(currentText, prompt) => {
              if (!aiConfiguration) throw new Error('Configure an AI provider and API key in Settings first.');
              return modifyChantText(aiConfiguration, currentText, prompt);
            }}
            onToast={setToast}
          />
        );
      case 'Logbook':
        return <LogbookScreen logs={logs} onSaveLogs={saveLogs} onToast={setToast} />;
      case 'Settings':
        return (
          <SettingsScreen
            onExportBackup={() => defaultStore.backup()}
            onImportBackup={importBackup}
            aiPreferences={aiPreferences}
            aiSettingsError={aiSettingsError}
            activeApiKey={activeApiKey}
            hasSessionApiKey={Boolean(sessionAiKeys[aiPreferences.provider])}
            hasPersistentApiKey={Boolean(aiPreferences.persistentKeys[aiPreferences.provider])}
            onSelectAiProvider={selectAiProvider}
            onSelectAiKeyStorage={selectAiKeyStorage}
            onSaveAiKey={saveAiKey}
            onRemoveAiKey={removeAiKey}
            onSaveAiBaseUrl={saveAiBaseUrl}
            onToast={setToast}
          />
        );
      case 'Garden':
        return gardenLoadError ? (
          <section className="card screen-stack">
            <div className="error-banner" role="alert">
              Saved Zen Garden data could not be read: {gardenLoadError}
            </div>
            <button type="button" className="btn btn-danger" onClick={() => void resetGarden()}>
              Reset garden data
            </button>
          </section>
        ) : (
          <GardenScreen
            garden={garden}
            aiConfigured={Boolean(aiConfiguration)}
            onGenerateGardenImage={(sourceImage, prompt, onProgress) => {
              if (!aiConfiguration) throw new Error('Configure an AI provider and API key in Settings first.');
              return generateGardenImage(aiConfiguration, sourceImage, prompt, onProgress);
            }}
            onSaveGarden={saveGarden}
            onToast={setToast}
          />
        );
    }
  };

  return (
    <div className="app-shell">
      <header className="app-header">
        <h1 className="app-brand">Meditation Garden</h1>
        <button
          type="button"
          className="settings-btn"
          aria-pressed={activeTab === 'Settings'}
          onClick={() => setActiveTab('Settings')}
        >
          <Icon name="settings" size={18} />
          <span>Settings</span>
        </button>
      </header>

      <main className="app-content" aria-label={`${activeTab} screen`}>
        <div className="status-row" aria-live="polite">
          <span className="badge">{isOnline ? 'Online' : 'Offline ready'}</span>
        </div>
        {renderActiveScreen()}
      </main>

      <nav className="bottom-nav" aria-label="Primary navigation">
        {NAV_ITEMS.map((item) => {
          const isCurrent = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              className="nav-btn"
              aria-current={isCurrent ? 'page' : undefined}
              onClick={() => setActiveTab(item.id)}
            >
              <Icon name={item.icon} size={20} />
              <span>{item.label}</span>
            </button>
          );
        })}
      </nav>
      {toast && <div className="toast" role="status">{toast}</div>}
      {sequenceOpen && !loading && (
        <SequenceModal
          routines={routines}
          sequence={sequence}
          onSaveSequence={saveSequence}
          onStartSequence={startSession}
          onClose={() => setSequenceOpen(false)}
          onToast={setToast}
        />
      )}
      <span className="sr-only">{isOnline ? 'Online' : 'Offline'}</span>
    </div>
  );
}
