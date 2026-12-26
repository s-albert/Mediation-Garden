import { useEffect, useRef, useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon } from '../components/Icon';
import { type Chant, generateId } from '../core/models';
import { downloadTextFile, pickFile } from '../platform/fileIo';

interface ChantsScreenProps {
  chants: readonly Chant[];
  onSaveChants: (next: Chant[]) => Promise<void>;
  onPlayMokugyo: () => void;
  aiConfigured: boolean;
  onModifyText: (currentText: string, prompt: string) => Promise<string>;
  onToast: (message: string) => void;
}

function safeFilename(name: string): string {
  const cleaned = name.trim().replace(/[<>:"/\\|?*\x00-\x1f]/g, '_');
  return cleaned || 'chant';
}

export function ChantsScreen({
  chants,
  onSaveChants,
  onPlayMokugyo,
  aiConfigured,
  onModifyText,
  onToast,
}: ChantsScreenProps) {
  const [editing, setEditing] = useState<Chant | null>(null);
  const [isNew, setIsNew] = useState(false);
  const [reading, setReading] = useState<Chant | null>(null);
  const [fontSize, setFontSize] = useState(18);
  const [bpm, setBpm] = useState(60);
  const [rhythmActive, setRhythmActive] = useState(false);
  const [confirmDeleteAll, setConfirmDeleteAll] = useState(false);
  const [confirmDeleteOne, setConfirmDeleteOne] = useState<Chant | null>(null);
  const [aiPrompt, setAiPrompt] = useState('');
  const [isModifying, setIsModifying] = useState(false);

  const playRef = useRef(onPlayMokugyo);
  playRef.current = onPlayMokugyo;

  // Stop rhythm immediately when leaving reader view or unmounting ChantsScreen.
  useEffect(() => {
    if (!reading || !rhythmActive) return;
    const intervalMs = Math.round(60_000 / Math.max(10, Math.min(180, bpm)));
    playRef.current();
    const id = setInterval(() => {
      playRef.current();
    }, intervalMs);
    return () => clearInterval(id);
  }, [reading, rhythmActive, bpm]);

  const closeReader = () => {
    setRhythmActive(false);
    setReading(null);
  };

  const openNew = () => {
    setIsNew(true);
    setEditing({ id: generateId(), name: '', text: '' });
  };

  const openEdit = (chant: Chant) => {
    setIsNew(false);
    setEditing({ ...chant });
  };

  const handleSave = async () => {
    if (!editing) return;
    const name = editing.name.trim();
    if (!name) {
      onToast('Enter a chant name.');
      return;
    }
    const cleaned: Chant = { id: editing.id, name, text: editing.text };
    const next = isNew
      ? [...chants, cleaned]
      : chants.map((c) => (c.id === cleaned.id ? cleaned : c));
    await onSaveChants(next);
    setEditing(null);
    onToast(isNew ? 'Chant added.' : 'Chant saved.');
  };

  const handleModifyText = async () => {
    if (!editing) return;
    if (!aiConfigured) {
      onToast('Configure an AI provider and API key in Settings first.');
      return;
    }
    if (!aiPrompt.trim()) {
      onToast('Enter an instruction for the AI modification.');
      return;
    }
    setIsModifying(true);
    try {
      const modifiedText = await onModifyText(editing.text, aiPrompt);
      setEditing((current) => current && current.id === editing.id
        ? { ...current, text: modifiedText }
        : current);
      onToast('AI text is ready to review. Save the chant to keep it.');
    } catch (error) {
      onToast(error instanceof Error ? error.message : 'Could not modify chant text.');
    } finally {
      setIsModifying(false);
    }
  };

  const handleImport = async () => {
    const file = await pickFile('text/plain,.txt,text/*');
    if (!file) return;
    try {
      const text = await file.text();
      const baseName = file.name.replace(/\.txt$/i, '').trim() || 'Imported chant';
      await onSaveChants([...chants, { id: generateId(), name: baseName, text }]);
      onToast(`Imported "${baseName}".`);
    } catch {
      onToast('Could not read the selected text file.');
    }
  };

  const handleExport = (chant: Chant) => {
    downloadTextFile(
      `${safeFilename(chant.name)}.txt`,
      chant.text,
      'text/plain;charset=utf-8',
    );
  };

  return (
    <div className="screen-stack">
      <p className="note-text">Write chants or import (UTF-8) text files.</p>

      <div className="btn-row">
        <button type="button" className="btn btn-primary" onClick={openNew}>
          <Icon name="add" size={18} />
          <span>New...</span>
        </button>
        <button type="button" className="btn" onClick={() => void handleImport()}>
          <Icon name="import" size={18} />
          <span>Import...</span>
        </button>
        <button
          type="button"
          className="btn"
          disabled={chants.length === 0}
          onClick={() => setConfirmDeleteAll(true)}
        >
          <Icon name="delete" size={18} />
          <span>Delete all</span>
        </button>
      </div>

      {chants.length === 0 && (
        <section className="card">
          <p className="card-subtitle">No chants yet. Create one or import a UTF-8 .txt file.</p>
        </section>
      )}

      {chants.map((chant) => (
        <section key={chant.id} className="card screen-stack">
          <h2 className="card-title" style={{ margin: 0 }}>
            {chant.name}
          </h2>
          <div className="btn-row">
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Read ${chant.name}`}
              title="Read"
              onClick={() => {
                setRhythmActive(false);
                setReading(chant);
              }}
            >
              <Icon name="read" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Edit ${chant.name}`}
              title="Edit"
              onClick={() => openEdit(chant)}
            >
              <Icon name="edit" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Export ${chant.name} as text`}
              title="Export Text..."
              onClick={() => handleExport(chant)}
            >
              <Icon name="export" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Delete ${chant.name}`}
              title="Delete"
              onClick={() => setConfirmDeleteOne(chant)}
            >
              <Icon name="delete" size={20} />
            </button>
          </div>
        </section>
      ))}

      {editing && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="chant-editor-title"
          onClick={() => {
            if (!isModifying) setEditing(null);
          }}
        >
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <h2 id="chant-editor-title" className="card-title" style={{ margin: 0 }}>
              {isNew ? 'New Chant' : 'Edit Chant'}
            </h2>
            <div className="field">
              <label htmlFor="chant-name">Title</label>
              <input
                id="chant-name"
                className="input"
                type="text"
                value={editing.name}
                onChange={(e) => setEditing({ ...editing, name: e.target.value })}
              />
            </div>
            <div className="field">
              <label htmlFor="chant-text">Text</label>
              <textarea
                id="chant-text"
                className="textarea"
                rows={8}
                value={editing.text}
                onChange={(e) => setEditing({ ...editing, text: e.target.value })}
              />
            </div>
            <div className="field">
              <label htmlFor="chant-ai-prompt">Modify with AI</label>
              <textarea
                id="chant-ai-prompt"
                className="textarea"
                rows={3}
                value={aiPrompt}
                onChange={(e) => setAiPrompt(e.target.value)}
                placeholder="e.g. Make this chant gentler and easier to recite"
              />
              <button
                type="button"
                className="btn"
                disabled={!aiConfigured || !aiPrompt.trim() || isModifying}
                aria-busy={isModifying}
                onClick={() => void handleModifyText()}
              >
                {isModifying ? 'Modifying…' : 'Modify text with AI'}
              </button>
              {!aiConfigured && <p className="note-text">Configure an AI provider and key in Settings to use this optional feature.</p>}
            </div>
            <div className="modal-actions">
              <button type="button" className="btn" disabled={isModifying} onClick={() => setEditing(null)}>
                Cancel
              </button>
              <button type="button" className="btn btn-primary" disabled={isModifying} onClick={() => void handleSave()}>
                Save
              </button>
            </div>
          </div>
        </div>
      )}

      {reading && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="chant-reader-title"
          onClick={closeReader}
        >
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <h2 id="chant-reader-title" className="card-title" style={{ margin: 0 }}>
              {reading.name}
            </h2>

            <div className="field">
              <label htmlFor="chant-font-size">Text size ({fontSize}px)</label>
              <input
                id="chant-font-size"
                className="range-input"
                type="range"
                min={12}
                max={34}
                value={fontSize}
                onChange={(e) => setFontSize(Number(e.target.value))}
              />
            </div>

            <div className="field">
              <label htmlFor="chant-bpm">Mokugyo rhythm ({bpm} BPM)</label>
              <input
                id="chant-bpm"
                className="range-input"
                type="range"
                min={10}
                max={180}
                value={bpm}
                onChange={(e) => setBpm(Number(e.target.value))}
              />
            </div>

            <div className="btn-row">
              <button type="button" className="btn" onClick={onPlayMokugyo}>
                <Icon name="bowl_small" size={18} />
                <span>Single beat</span>
              </button>
              <button
                type="button"
                className={`btn ${rhythmActive ? 'btn-danger' : 'btn-primary'}`}
                onClick={() => setRhythmActive((prev) => !prev)}
              >
                <Icon name={rhythmActive ? 'stop' : 'play'} size={18} />
                <span>{rhythmActive ? 'Stop rhythm' : 'Start rhythm'}</span>
              </button>
            </div>

            <div className="chant-reader-text" style={{ fontSize }}>
              {reading.text || '(Empty chant)'}
            </div>

            <div className="modal-actions">
              <button type="button" className="btn" onClick={closeReader}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}

      {confirmDeleteAll && (
        <ConfirmDialog
          title="Do you really want to delete all chants?"
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteAll(false)}
          onConfirm={() => {
            setConfirmDeleteAll(false);
            void onSaveChants([]).then(() => onToast('All chants deleted.'));
          }}
        />
      )}

      {confirmDeleteOne && (
        <ConfirmDialog
          title="Delete this chant?"
          message={confirmDeleteOne.name}
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteOne(null)}
          onConfirm={() => {
            const target = confirmDeleteOne;
            setConfirmDeleteOne(null);
            void onSaveChants(chants.filter((c) => c.id !== target.id)).then(() =>
              onToast('Chant deleted.'),
            );
          }}
        />
      )}
    </div>
  );
}
