import { useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon } from '../components/Icon';
import {
  MAX_ROUTINE_NAME_LENGTH,
  ROUTINE_MODES,
  ROUTINE_SOUNDS,
  type Routine,
  type RoutineMode,
  createRoutine,
  parseRoutine,
} from '../core/models';
import { detectCapabilities } from '../platform/capabilities';
import { pickFile } from '../platform/fileIo';

interface RoutinesScreenProps {
  routines: readonly Routine[];
  onSaveRoutines: (next: Routine[]) => Promise<void>;
  onStartRoutine: (routine: Routine) => void;
  onSaveAudioBlob: (routineId: string, blob: Blob) => Promise<void>;
  onDeleteAudioBlob: (routineId: string) => Promise<void>;
  onToast: (message: string) => void;
}

function summarizeRoutine(r: Routine): string {
  const modeText =
    r.mode === 0
      ? `${r.minutes} min`
      : r.mode === 1
        ? 'Open end'
        : `Until ${String(r.untilHour).padStart(2, '0')}:${String(r.untilMinute).padStart(2, '0')}`;
  const extras: string[] = [];
  if (r.delaySeconds > 0) extras.push(`${r.delaySeconds}s prep`);
  if (r.intervalCount > 0) extras.push(`interval ${r.intervalMinutes}m`);
  if (r.audio) extras.push(`audio: ${r.audio}`);
  return [modeText, ...extras].join(' · ');
}

export function RoutinesScreen({
  routines,
  onSaveRoutines,
  onStartRoutine,
  onSaveAudioBlob,
  onDeleteAudioBlob,
  onToast,
}: RoutinesScreenProps) {
  const [editing, setEditing] = useState<Routine | null>(null);
  const [isNew, setIsNew] = useState(false);
  const [pendingBlob, setPendingBlob] = useState<Blob | null>(null);
  const [clearBlob, setClearBlob] = useState(false);
  const [formError, setFormError] = useState('');
  const [confirmDeleteAll, setConfirmDeleteAll] = useState(false);
  const [confirmDeleteOne, setConfirmDeleteOne] = useState<Routine | null>(null);

  const capabilities = detectCapabilities();

  const openNew = () => {
    setIsNew(true);
    setEditing(createRoutine({ name: 'New meditation' }));
    setPendingBlob(null);
    setClearBlob(false);
    setFormError('');
  };

  const openEdit = (routine: Routine) => {
    setIsNew(false);
    setEditing({ ...routine });
    setPendingBlob(null);
    setClearBlob(false);
    setFormError('');
  };

  const handleSave = async () => {
    if (!editing) return;
    try {
      const validated = parseRoutine({
        ...editing,
        name: editing.name.trim(),
      });
      if (pendingBlob) {
        await onSaveAudioBlob(validated.id, pendingBlob);
      } else if (clearBlob) {
        await onDeleteAudioBlob(validated.id);
      }
      const next = isNew
        ? [...routines, validated]
        : routines.map((r) => (r.id === validated.id ? validated : r));
      await onSaveRoutines(next);
      setEditing(null);
      onToast(isNew ? 'Routine created.' : 'Routine saved.');
    } catch (err) {
      setFormError(err instanceof Error ? err.message : 'Invalid routine settings.');
    }
  };

  const handlePickAudio = async () => {
    const file = await pickFile('audio/*');
    if (!file || !editing) return;
    setPendingBlob(file);
    setClearBlob(false);
    setEditing({ ...editing, audio: file.name });
  };

  const handleDuplicate = async (routine: Routine) => {
    const duplicate = createRoutine({
      ...routine,
      id: undefined,
      name: `${routine.name} copy`.slice(0, MAX_ROUTINE_NAME_LENGTH),
    });
    try {
      await onSaveRoutines([...routines, duplicate]);
      onToast('Routine duplicated.');
    } catch (error) {
      onToast(error instanceof Error ? `Could not duplicate routine: ${error.message}` : 'Could not duplicate routine.');
    }
  };

  return (
    <div className="screen-stack">
      <p className="note-text">Create and reuse meditation profiles.</p>

      <div className="btn-row">
        <button type="button" className="btn btn-primary" onClick={openNew}>
          <Icon name="add" size={18} />
          <span>New Routine...</span>
        </button>
        <button
          type="button"
          className="btn"
          disabled={routines.length === 0}
          onClick={() => setConfirmDeleteAll(true)}
        >
          <Icon name="delete" size={18} />
          <span>Delete all</span>
        </button>
      </div>

      {routines.length === 0 && (
        <section className="card">
          <p className="card-subtitle">No routines yet. Tap “New Routine...” to create one.</p>
        </section>
      )}

      {routines.map((routine) => (
        <section key={routine.id} className="card screen-stack">
          <div>
            <h2 className="card-title" style={{ margin: 0 }}>
              {routine.name}
            </h2>
            <p className="item-meta">{summarizeRoutine(routine)}</p>
          </div>
          <div className="btn-row">
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Start ${routine.name}`}
              title="Start"
              onClick={() => onStartRoutine(routine)}
            >
              <Icon name="play" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Edit ${routine.name}`}
              title="Edit"
              onClick={() => openEdit(routine)}
            >
              <Icon name="edit" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Duplicate ${routine.name}`}
              title="Duplicate"
              onClick={() => void handleDuplicate(routine)}
            >
              <Icon name="redo" size={20} />
            </button>
            <button
              type="button"
              className="btn btn-icon"
              aria-label={`Delete ${routine.name}`}
              title="Delete"
              onClick={() => setConfirmDeleteOne(routine)}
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
          aria-labelledby="routine-editor-title"
          onClick={() => setEditing(null)}
        >
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <h2 id="routine-editor-title" className="card-title" style={{ margin: 0 }}>
              {isNew ? 'New Routine' : 'Edit Routine'}
            </h2>

            {formError && (
              <div className="error-banner" role="alert">
                {formError}
              </div>
            )}

            <div className="field">
              <label htmlFor="routine-name">Name</label>
              <input
                id="routine-name"
                className="input"
                type="text"
                maxLength={MAX_ROUTINE_NAME_LENGTH}
                value={editing.name}
                onChange={(e) => setEditing({ ...editing, name: e.target.value })}
              />
            </div>

            <div className="field">
              <label htmlFor="routine-mode">Mode</label>
              <select
                id="routine-mode"
                className="select"
                value={editing.mode}
                onChange={(e) =>
                  setEditing({ ...editing, mode: Number(e.target.value) as RoutineMode })
                }
              >
                {ROUTINE_MODES.map((label, idx) => (
                  <option key={label} value={idx}>
                    {label}
                  </option>
                ))}
              </select>
            </div>

            {editing.mode === 0 && (
              <div className="field">
                <label htmlFor="routine-minutes">Duration (minutes, 1–1200)</label>
                <input
                  id="routine-minutes"
                  className="input"
                  type="number"
                  min={1}
                  max={1200}
                  value={editing.minutes}
                  onChange={(e) =>
                    setEditing({ ...editing, minutes: Number(e.target.value) || 0 })
                  }
                />
              </div>
            )}

            {editing.mode === 2 && (
              <div className="form-grid">
                <div className="field">
                  <label htmlFor="routine-until-hour">Until hour (0–23)</label>
                  <input
                    id="routine-until-hour"
                    className="input"
                    type="number"
                    min={0}
                    max={23}
                    value={editing.untilHour}
                    onChange={(e) =>
                      setEditing({ ...editing, untilHour: Number(e.target.value) || 0 })
                    }
                  />
                </div>
                <div className="field">
                  <label htmlFor="routine-until-minute">Until minute (0–59)</label>
                  <input
                    id="routine-until-minute"
                    className="input"
                    type="number"
                    min={0}
                    max={59}
                    value={editing.untilMinute}
                    onChange={(e) =>
                      setEditing({ ...editing, untilMinute: Number(e.target.value) || 0 })
                    }
                  />
                </div>
              </div>
            )}

            <div className="form-grid">
              <div className="field">
                <label htmlFor="routine-delay">Preparation delay (sec, 0–600)</label>
                <input
                  id="routine-delay"
                  className="input"
                  type="number"
                  min={0}
                  max={600}
                  value={editing.delaySeconds}
                  onChange={(e) =>
                    setEditing({ ...editing, delaySeconds: Number(e.target.value) || 0 })
                  }
                />
              </div>
              <div className="field">
                <label htmlFor="routine-interval-min">Interval (min, 1–300)</label>
                <input
                  id="routine-interval-min"
                  className="input"
                  type="number"
                  min={1}
                  max={300}
                  value={editing.intervalMinutes}
                  onChange={(e) =>
                    setEditing({ ...editing, intervalMinutes: Number(e.target.value) || 0 })
                  }
                />
              </div>
            </div>

            <div className="form-grid">
              <div className="field">
                <label htmlFor="routine-start-sound">Start sound</label>
                <select
                  id="routine-start-sound"
                  className="select"
                  value={editing.startSound}
                  onChange={(e) =>
                    setEditing({ ...editing, startSound: Number(e.target.value) })
                  }
                >
                  {ROUTINE_SOUNDS.map((label, idx) => (
                    <option key={label} value={idx}>
                      {label}
                    </option>
                  ))}
                </select>
              </div>
              <div className="field">
                <label htmlFor="routine-start-count">Start count (0–10)</label>
                <input
                  id="routine-start-count"
                  className="input"
                  type="number"
                  min={0}
                  max={10}
                  value={editing.startCount}
                  onChange={(e) =>
                    setEditing({ ...editing, startCount: Number(e.target.value) || 0 })
                  }
                />
              </div>
            </div>

            <div className="form-grid">
              <div className="field">
                <label htmlFor="routine-interval-sound">Interval sound</label>
                <select
                  id="routine-interval-sound"
                  className="select"
                  value={editing.intervalSound}
                  onChange={(e) =>
                    setEditing({ ...editing, intervalSound: Number(e.target.value) })
                  }
                >
                  {ROUTINE_SOUNDS.map((label, idx) => (
                    <option key={label} value={idx}>
                      {label}
                    </option>
                  ))}
                </select>
              </div>
              <div className="field">
                <label htmlFor="routine-interval-count">Interval count (0–10)</label>
                <input
                  id="routine-interval-count"
                  className="input"
                  type="number"
                  min={0}
                  max={10}
                  value={editing.intervalCount}
                  onChange={(e) =>
                    setEditing({ ...editing, intervalCount: Number(e.target.value) || 0 })
                  }
                />
              </div>
            </div>

            <div className="form-grid">
              <div className="field">
                <label htmlFor="routine-end-sound">End sound</label>
                <select
                  id="routine-end-sound"
                  className="select"
                  value={editing.endSound}
                  onChange={(e) =>
                    setEditing({ ...editing, endSound: Number(e.target.value) })
                  }
                >
                  {ROUTINE_SOUNDS.map((label, idx) => (
                    <option key={label} value={idx}>
                      {label}
                    </option>
                  ))}
                </select>
              </div>
              <div className="field">
                <label htmlFor="routine-end-count">End count (0–10)</label>
                <input
                  id="routine-end-count"
                  className="input"
                  type="number"
                  min={0}
                  max={10}
                  value={editing.endCount}
                  onChange={(e) =>
                    setEditing({ ...editing, endCount: Number(e.target.value) || 0 })
                  }
                />
              </div>
            </div>

            <div className="field">
              <label htmlFor="routine-volume">Volume ({editing.volume}%)</label>
              <input
                id="routine-volume"
                className="range-input"
                type="range"
                min={0}
                max={100}
                value={editing.volume}
                onChange={(e) =>
                  setEditing({ ...editing, volume: Number(e.target.value) })
                }
              />
            </div>

            <div className="field">
              <span className="field-label">
                Background audio {editing.audio ? `(${editing.audio})` : '(none)'}
              </span>
              <div className="btn-row">
                <button type="button" className="btn" onClick={() => void handlePickAudio()}>
                  <Icon name="import" size={18} />
                  <span>Choose Audio...</span>
                </button>
                {editing.audio && (
                  <button
                    type="button"
                    className="btn"
                    onClick={() => {
                      setPendingBlob(null);
                      setClearBlob(true);
                      setEditing({ ...editing, audio: '' });
                    }}
                  >
                    <Icon name="delete" size={18} />
                    <span>Clear</span>
                  </button>
                )}
              </div>
              <span className="note-text">
                Stored locally in browser storage; not included in JSON backups.
              </span>
            </div>

            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={editing.sound}
                onChange={(e) => setEditing({ ...editing, sound: e.target.checked })}
              />
              <span>Play bell &amp; signal sounds</span>
            </label>
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={editing.loop}
                onChange={(e) => setEditing({ ...editing, loop: e.target.checked })}
              />
              <span>Loop background audio</span>
            </label>
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={editing.vibration}
                onChange={(e) => setEditing({ ...editing, vibration: e.target.checked })}
              />
              <span>
                Vibrate on signals{capabilities.vibration ? '' : ' (unsupported on this browser)'}
              </span>
            </label>
            <label className="checkbox-row">
              <input
                type="checkbox"
                checked={editing.shake}
                onChange={(e) => setEditing({ ...editing, shake: e.target.checked })}
              />
              <span>Shake device to strike mokugyo (foreground only)</span>
            </label>

            <div className="modal-actions">
              <button type="button" className="btn" onClick={() => setEditing(null)}>
                Cancel
              </button>
              <button type="button" className="btn btn-primary" onClick={() => void handleSave()}>
                Save
              </button>
            </div>
          </div>
        </div>
      )}

      {confirmDeleteAll && (
        <ConfirmDialog
          title="Do you really want to delete all routines?"
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteAll(false)}
          onConfirm={() => {
            setConfirmDeleteAll(false);
            void (async () => {
              for (const r of routines) {
                await onDeleteAudioBlob(r.id);
              }
              await onSaveRoutines([]);
              onToast('All routines deleted.');
            })();
          }}
        />
      )}

      {confirmDeleteOne && (
        <ConfirmDialog
          title={`Delete "${confirmDeleteOne.name}"?`}
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteOne(null)}
          onConfirm={() => {
            const target = confirmDeleteOne;
            setConfirmDeleteOne(null);
            void (async () => {
              await onDeleteAudioBlob(target.id);
              await onSaveRoutines(routines.filter((r) => r.id !== target.id));
              onToast('Routine deleted.');
            })();
          }}
        />
      )}
    </div>
  );
}
