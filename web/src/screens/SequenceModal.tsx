import { useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon } from '../components/Icon';
import { MAX_SEQUENCE_LENGTH, type Routine, cloneRoutine } from '../core/models';

interface SequenceModalProps {
  routines: readonly Routine[];
  sequence: readonly Routine[];
  onSaveSequence: (next: Routine[]) => Promise<void>;
  onStartSequence: (steps: Routine[]) => void;
  onClose: () => void;
  onToast: (message: string) => void;
}

export function SequenceModal({
  routines,
  sequence,
  onSaveSequence,
  onStartSequence,
  onClose,
  onToast,
}: SequenceModalProps) {
  const durationRoutines = routines.filter((r) => r.mode === 0);
  const [selectedId, setSelectedId] = useState(durationRoutines[0]?.id ?? '');
  const [confirmClear, setConfirmClear] = useState(false);

  const selected =
    durationRoutines.find((r) => r.id === selectedId) ?? durationRoutines[0] ?? null;

  const handleAdd = async () => {
    if (!selected) return;
    if (sequence.length >= MAX_SEQUENCE_LENGTH) {
      onToast(`A sequence can contain up to ${MAX_SEQUENCE_LENGTH} routines.`);
      return;
    }
    const next = [...sequence, cloneRoutine(selected)];
    await onSaveSequence(next);
  };

  const handleRemoveLast = async () => {
    if (sequence.length === 0) return;
    await onSaveSequence(sequence.slice(0, -1));
  };

  const handleStart = () => {
    if (sequence.length === 0) {
      onToast('Add at least one duration routine to start.');
      return;
    }
    onStartSequence([...sequence]);
    onClose();
  };

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="sequence-modal-title"
      onClick={onClose}
    >
      <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
        <h2 id="sequence-modal-title" className="card-title" style={{ margin: 0 }}>
          Sequence Builder
        </h2>
        <p className="note-text">
          Combine up to {MAX_SEQUENCE_LENGTH} duration-mode routines in order.
        </p>

        {durationRoutines.length === 0 ? (
          <p className="card-subtitle">
            Create a Duration routine first to build a sequence.
          </p>
        ) : (
          <div style={{ display: 'flex', gap: 8 }}>
            <select
              aria-label="Choose duration routine to add"
              className="select"
              style={{ flex: 1 }}
              value={selected?.id ?? ''}
              onChange={(e) => setSelectedId(e.target.value)}
            >
              {durationRoutines.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.name} ({r.minutes} min)
                </option>
              ))}
            </select>
            <button
              type="button"
              className="btn btn-icon btn-primary"
              aria-label="Add routine to sequence"
              title="Add"
              disabled={sequence.length >= MAX_SEQUENCE_LENGTH}
              onClick={() => void handleAdd()}
            >
              <Icon name="add" size={20} />
            </button>
          </div>
        )}

        <div>
          <span className="field-label">
            Routine Steps ({sequence.length}/{MAX_SEQUENCE_LENGTH})
          </span>
          {sequence.length === 0 ? (
            <p className="card-subtitle" style={{ marginTop: 6 }}>
              No steps added yet.
            </p>
          ) : (
            <div className="sequence-list">
              {sequence.map((step, index) => (
                <div key={`${step.id}-${index}`} className="sequence-item">
                  <span>
                    {index + 1}. {step.name} · {step.minutes} min
                  </span>
                  {index === sequence.length - 1 && (
                    <button
                      type="button"
                      className="btn btn-icon"
                      aria-label="Remove last step"
                      title="Remove"
                      onClick={() => void handleRemoveLast()}
                    >
                      <Icon name="delete" size={18} />
                    </button>
                  )}
                </div>
              ))}
            </div>
          )}
        </div>

        <button
          type="button"
          className="btn btn-full"
          disabled={sequence.length === 0}
          onClick={() => setConfirmClear(true)}
        >
          Clear the whole sequence
        </button>

        <div className="modal-actions">
          <button type="button" className="btn" onClick={onClose}>
            Back
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={sequence.length === 0}
            onClick={handleStart}
          >
            Start
          </button>
        </div>

        {confirmClear && (
          <ConfirmDialog
            title="Are you sure to clear the whole sequence?"
            confirmLabel="Clear"
            danger
            onCancel={() => setConfirmClear(false)}
            onConfirm={() => {
              setConfirmClear(false);
              void onSaveSequence([]);
            }}
          />
        )}
      </div>
    </div>
  );
}
