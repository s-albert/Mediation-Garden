import { useMemo, useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon, type IconName } from '../components/Icon';
import { ROUTINE_SOUNDS, type Routine } from '../core/models';
import { formatCountdown, type SessionSnapshot } from '../core/sessionRuntime';
import { detectCapabilities } from '../platform/capabilities';
import { requestMotionPermission } from '../platform/motion';

interface TimerScreenProps {
  routines: readonly Routine[];
  selectedRoutineId: string;
  onSelectRoutineId: (id: string) => void;
  snapshot: SessionSnapshot;
  onStartRoutine: (routine: Routine) => void;
  onTogglePause: () => void;
  onStop: () => void;
  onTriggerSound: (soundIndex: number, volume: number) => void;
  onOpenSequence: () => void;
  onToast: (message: string) => void;
}

function signalIcon(index: number): IconName {
  if (index === 0) return 'bowl_small';
  if (index === 1) return 'bowl_large';
  if (index === 4) return 'woodblock';
  return 'play';
}

export function TimerScreen({
  routines,
  selectedRoutineId,
  onSelectRoutineId,
  snapshot,
  onStartRoutine,
  onTogglePause,
  onStop,
  onTriggerSound,
  onOpenSequence,
  onToast,
}: TimerScreenProps) {
  const [confirmStop, setConfirmStop] = useState(false);
  const capabilities = useMemo(() => detectCapabilities(), []);

  const selectedRoutine =
    routines.find((r) => r.id === selectedRoutineId) ?? routines[0] ?? null;

  const isPaused = snapshot.state === 'PAUSED';
  const primaryLabel = !snapshot.active ? 'Start' : isPaused ? 'Resume' : 'Pause';
  const primaryIcon: IconName = !snapshot.active || isPaused ? 'play' : 'pause';

  const handlePrimaryClick = async () => {
    if (!snapshot.active) {
      if (!selectedRoutine) {
        onToast('Create a routine in Routines first.');
        return;
      }
      if (selectedRoutine.shake && capabilities.needsMotionPermission) {
        const result = await requestMotionPermission();
        if (result === 'denied') {
          onToast('Motion permission denied; shake-to-mokugyo is disabled.');
        }
      }
      onStartRoutine(selectedRoutine);
    } else {
      onTogglePause();
    }
  };

  return (
    <div className="screen-stack">
      {capabilities.isIos && (
        <div className="notice-banner" role="status">
          On iOS, keep the screen unlocked during sessions for reliable bell timing.
        </div>
      )}

      {snapshot.error && (
        <div className="error-banner" role="alert">
          {snapshot.error}
        </div>
      )}

      <section className="card">
        <p className="card-subtitle">{snapshot.status}</p>
        <div className="progress-track" aria-label="Session progress">
          <div
            className="progress-fill"
            style={{ width: `${(snapshot.progress / 10).toFixed(1)}%` }}
          />
        </div>
        <div className="timer-display" aria-live="polite">
          {snapshot.active ? formatCountdown(snapshot.displayedTimeMs) : '00:00'}
        </div>

        <div className="btn-row">
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => void handlePrimaryClick()}
          >
            <Icon name={primaryIcon} size={18} />
            <span>{primaryLabel}</span>
          </button>
          <button
            type="button"
            className="btn"
            disabled={!snapshot.active}
            onClick={() => setConfirmStop(true)}
          >
            <Icon name="stop" size={18} />
            <span>Stop &amp; Save</span>
          </button>
        </div>
      </section>

      {!snapshot.active && (
        <section className="card screen-stack">
          <h2 className="card-title" style={{ margin: 0 }}>
            Select Meditation Routine
          </h2>
          {routines.length === 0 ? (
            <p className="card-subtitle">Create your first routine in Routines.</p>
          ) : (
            <div className="field">
              <label htmlFor="timer-routine-select" className="field-label">
                Routine
              </label>
              <select
                id="timer-routine-select"
                className="select"
                value={selectedRoutine?.id ?? ''}
                onChange={(e) => onSelectRoutineId(e.target.value)}
              >
                {routines.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.name}
                  </option>
                ))}
              </select>
            </div>
          )}
          <button
            type="button"
            className="btn btn-full"
            onClick={onOpenSequence}
          >
            <Icon name="sequence" size={18} />
            <span>Build / Start a Sequence</span>
          </button>
        </section>
      )}

      <section className="card">
        <h2 className="card-title" style={{ margin: 0 }}>
          Sound Signals
        </h2>
        <div className="signals-grid">
          {ROUTINE_SOUNDS.map((label, index) => (
            <button
              key={label}
              type="button"
              className="btn"
              onClick={() =>
                onTriggerSound(
                  index,
                  snapshot.routine?.volume ?? selectedRoutine?.volume ?? 80,
                )
              }
            >
              <Icon name={signalIcon(index)} size={18} />
              <span>{label}</span>
            </button>
          ))}
        </div>
      </section>

      {confirmStop && (
        <ConfirmDialog
          title="End this practice?"
          message="Time already meditated will be saved to your logbook."
          cancelLabel="Continue"
          confirmLabel="End"
          danger
          onCancel={() => setConfirmStop(false)}
          onConfirm={() => {
            setConfirmStop(false);
            onStop();
          }}
        />
      )}
    </div>
  );
}
