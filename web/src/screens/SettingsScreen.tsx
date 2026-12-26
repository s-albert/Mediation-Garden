import { useEffect, useState } from 'react';
import { Icon } from '../components/Icon';
import { type AiKeyStorage, type AiPreferences, type AiProvider } from '../core/aiSettings';
import { detectCapabilities, isStoragePersisted, requestPersistentStorage } from '../platform/capabilities';
import { downloadTextFile, pickFile } from '../platform/fileIo';

interface SettingsScreenProps {
  onExportBackup: () => Promise<string>;
  onImportBackup: (json: string) => Promise<void>;
  aiPreferences: AiPreferences;
  aiSettingsError: string;
  activeApiKey: string | null;
  hasSessionApiKey: boolean;
  hasPersistentApiKey: boolean;
  onSelectAiProvider: (provider: AiProvider) => Promise<void>;
  onSelectAiKeyStorage: (storage: AiKeyStorage) => Promise<void>;
  onSaveAiKey: (provider: AiProvider, storage: AiKeyStorage, key: string) => Promise<void>;
  onRemoveAiKey: (provider: AiProvider) => Promise<void>;
  onSaveAiBaseUrl: (provider: AiProvider, url: string) => Promise<void>;
  onToast: (message: string) => void;
}

function capabilityStatus(available: boolean): string {
  return available ? 'Available' : 'Unsupported';
}

export function SettingsScreen({
  onExportBackup,
  onImportBackup,
  aiPreferences,
  aiSettingsError,
  activeApiKey,
  hasSessionApiKey,
  hasPersistentApiKey,
  onSelectAiProvider,
  onSelectAiKeyStorage,
  onSaveAiKey,
  onRemoveAiKey,
  onSaveAiBaseUrl,
  onToast,
}: SettingsScreenProps) {
  const [persisted, setPersisted] = useState<boolean | null>(null);
  const [requestingPersistence, setRequestingPersistence] = useState(false);
  const [apiKeyDraft, setApiKeyDraft] = useState('');
  const [baseUrlDraft, setBaseUrlDraft] = useState(aiPreferences.baseUrls[aiPreferences.provider]);
  const capabilities = detectCapabilities();
  const providerName = aiPreferences.provider === 'openai' ? 'OpenAI' : 'Gemini';
  const keyModeLabel = aiPreferences.keyStorage === 'session' ? 'session memory' : 'unencrypted browser storage';

  useEffect(() => {
    let cancelled = false;
    void isStoragePersisted().then((value) => {
      if (!cancelled) setPersisted(value);
    });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    setBaseUrlDraft(aiPreferences.baseUrls[aiPreferences.provider]);
  }, [aiPreferences.provider, aiPreferences.baseUrls]);

  const exportBackup = async () => {
    try {
      const json = await onExportBackup();
      downloadTextFile('meditation-garden-backup.json', json);
      onToast('Backup exported.');
    } catch (error) {
      onToast(error instanceof Error ? `Backup export failed: ${error.message}` : 'Backup export failed.');
    }
  };

  const importBackup = async () => {
    const file = await pickFile('application/json,.json');
    if (!file) return;
    try {
      await onImportBackup(await file.text());
      onToast('Backup restored. Existing entries were kept; duplicate IDs were skipped.');
    } catch (error) {
      onToast(error instanceof Error ? `Backup restore failed: ${error.message}` : 'Backup restore failed.');
    }
  };

  const handlePersistenceRequest = async () => {
    setRequestingPersistence(true);
    try {
      const granted = await requestPersistentStorage();
      setPersisted(granted);
      onToast(granted ? 'Persistent storage enabled.' : 'The browser did not grant persistent storage.');
    } finally {
      setRequestingPersistence(false);
    }
  };

  const saveKey = async () => {
    try {
      await onSaveAiKey(aiPreferences.provider, aiPreferences.keyStorage, apiKeyDraft);
      setApiKeyDraft('');
      onToast(`${providerName} API key saved.`);
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not save API key.');
    }
  };

  const removeKey = async () => {
    try {
      await onRemoveAiKey(aiPreferences.provider);
      onToast(`${providerName} API key removed.`);
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not remove API key.');
    }
  };

  const saveBaseUrl = async () => {
    try {
      await onSaveAiBaseUrl(aiPreferences.provider, baseUrlDraft);
      onToast(`${providerName} API endpoint saved.`);
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not save API endpoint.');
    }
  };

  const runPreferenceChange = async (change: () => Promise<void>) => {
    try {
      await change();
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not save AI settings.');
    }
  };

  return (
    <div className="screen-stack">
      <section className="card screen-stack">
        <div>
          <h2 className="card-title">AI Provider &amp; API Keys</h2>
          <p className="card-subtitle">
            AI is optional and makes no automatic requests. Prompts and Garden images are sent to the
            selected provider; requests use the internet and may incur provider charges. API keys are
            not included in backups.
          </p>
        </div>
        {aiSettingsError && (
          <p className="error-banner" role="alert">
            Saved AI settings could not be loaded: {aiSettingsError} Save a setting below to replace them.
          </p>
        )}

        <div className="field">
          <label htmlFor="ai-provider">Provider</label>
          <select
            id="ai-provider"
            className="select"
            value={aiPreferences.provider}
            onChange={(event) => void runPreferenceChange(() => onSelectAiProvider(event.target.value as AiProvider))}
          >
            <option value="gemini">Gemini</option>
            <option value="openai">OpenAI</option>
          </select>
        </div>

        <div className="field">
          <label htmlFor="ai-key-storage">API key storage</label>
          <select
            id="ai-key-storage"
            className="select"
            value={aiPreferences.keyStorage}
            onChange={(event) => void runPreferenceChange(() => onSelectAiKeyStorage(event.target.value as AiKeyStorage))}
          >
            <option value="session">Session only (memory; cleared on reload)</option>
            <option value="persistent">Persistent in this browser</option>
          </select>
        </div>
        <p className="note-text">
          Changing storage mode affects where a new or replacement key is saved. Existing keys remain
          in their current storage until removed or replaced.
        </p>

        <p className="notice-banner">
          {aiPreferences.keyStorage === 'session'
            ? 'Session-only keys stay in app memory until the page reloads.'
            : 'Persistent keys are stored unencrypted in this site’s IndexedDB and can be read by scripts running on this origin. There is no browser hardware keystore; use a key you can safely expose to this site.'}
        </p>
        <p className="note-text">
          Current key: {activeApiKey ? `configured in ${keyModeLabel}` : 'not configured for this storage mode'}.
          {aiPreferences.keyStorage === 'session' && hasPersistentApiKey && ' A persistent copy also exists; remove it below if you want to delete it.'}
          {aiPreferences.keyStorage === 'persistent' && hasSessionApiKey && ' A session-only copy also exists in memory.'}
        </p>

        <div className="field">
          <label htmlFor="ai-api-key">{providerName} API key</label>
          <input
            id="ai-api-key"
            className="input"
            type="password"
            autoComplete="new-password"
            value={apiKeyDraft}
            onChange={(event) => setApiKeyDraft(event.target.value)}
            placeholder={activeApiKey ? 'Enter a replacement key' : 'Paste API key'}
          />
        </div>
        <div className="btn-row">
          <button type="button" className="btn btn-primary" disabled={!apiKeyDraft.trim()} onClick={() => void saveKey()}>
            Save {providerName} key
          </button>
          <button type="button" className="btn" disabled={!hasSessionApiKey && !hasPersistentApiKey} onClick={() => void removeKey()}>
            Remove key
          </button>
        </div>

        <div className="field">
          <label htmlFor="ai-base-url">{providerName} API base URL</label>
          <input
            id="ai-base-url"
            className="input"
            type="url"
            value={baseUrlDraft}
            onChange={(event) => setBaseUrlDraft(event.target.value)}
          />
        </div>
        <button type="button" className="btn" onClick={() => void saveBaseUrl()}>Save endpoint</button>
        <p className="note-text">
          Direct provider CORS preflights succeeded for the tested local development origin
          (localhost:5173). GitHub Pages uses the origin https://s-albert.github.io (the app is served
          under /Meditation-Garden/); custom domains have a different origin. If your origin is blocked,
          use a trusted HTTPS
          CORS-enabled proxy and set its base URL here; that proxy will receive your API key and request
          content too.
        </p>
      </section>

      <section className="card screen-stack">
        <div>
          <h2 className="card-title">Backup &amp; Restore</h2>
          <p className="card-subtitle">
            Export a compatible JSON v1 backup or merge one into this browser. Existing records are
            retained when imported IDs already exist. Sequence, API keys, and device-local audio are not in the backup.
          </p>
        </div>
        <div className="btn-row">
          <button type="button" className="btn btn-primary" onClick={() => void exportBackup()}>
            <Icon name="export" size={18} />
            <span>Export JSON...</span>
          </button>
          <button type="button" className="btn" onClick={() => void importBackup()}>
            <Icon name="import" size={18} />
            <span>Import JSON...</span>
          </button>
        </div>
      </section>

      <section className="card screen-stack">
        <div>
          <h2 className="card-title">Local Storage</h2>
          <p className="card-subtitle">
            Your routines, chants, and logs stay in this browser. Browser storage can still be cleared
            by the user or evicted by the operating system, so export backups periodically.
          </p>
        </div>
        <div className="capability-item">
          <span>Persistent storage</span>
          <strong>{persisted === null ? 'Status unavailable' : persisted ? 'Granted' : 'Not granted'}</strong>
        </div>
        <button
          type="button"
          className="btn"
          disabled={!capabilities.persistentStorage || requestingPersistence || persisted === true}
          onClick={() => void handlePersistenceRequest()}
        >
          {requestingPersistence ? 'Requesting…' : persisted ? 'Storage protected' : 'Request persistent storage'}
        </button>
      </section>

      <section className="card">
        <h2 className="card-title">App &amp; Platform</h2>
        <div className="capability-list">
          <div className="capability-item"><span>App version</span><strong>{__APP_VERSION__}</strong></div>
          <div className="capability-item"><span>Platform</span><strong>{capabilities.isIos ? 'iOS / iPadOS' : 'Other browser'}</strong></div>
          <div className="capability-item"><span>Installed standalone</span><strong>{capabilities.isStandalonePwa ? 'Yes' : 'No'}</strong></div>
          <div className="capability-item"><span>Screen Wake Lock</span><strong>{capabilityStatus(capabilities.wakeLock)}</strong></div>
          <div className="capability-item"><span>Vibration</span><strong>{capabilityStatus(capabilities.vibration)}</strong></div>
          <div className="capability-item"><span>Device motion</span><strong>{capabilityStatus(capabilities.deviceMotion)}</strong></div>
          <div className="capability-item"><span>Motion permission prompt</span><strong>{capabilityStatus(capabilities.needsMotionPermission)}</strong></div>
          <div className="capability-item"><span>Media Session controls</span><strong>{capabilityStatus(capabilities.mediaSession)}</strong></div>
          <div className="capability-item"><span>Persistent storage API</span><strong>{capabilityStatus(capabilities.persistentStorage)}</strong></div>
        </div>
      </section>
    </div>
  );
}
