import { useMemo, useState } from 'react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Icon } from '../components/Icon';
import {
  computeLogbookStats,
  epochToLocalDateKey,
  findNextDate,
  findPreviousDate,
  toLocalDateKey,
} from '../core/logbookStats';
import {
  MAX_LOG_DURATION_MS,
  MIN_LOG_DURATION_MS,
  type LogEntry,
  generateId,
} from '../core/models';

interface LogbookScreenProps {
  logs: readonly LogEntry[];
  onSaveLogs: (next: LogEntry[]) => Promise<void>;
  onToast: (message: string) => void;
}

function formatEntryTime(epochMs: number): string {
  return new Date(epochMs).toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
  });
}

function formatDurationMinutes(ms: number): string {
  const mins = Math.round(ms / 60_000);
  if (mins < 1) {
    return `${Math.round(ms / 1000)} sec`;
  }
  return `${mins} min`;
}

export function LogbookScreen({ logs, onSaveLogs, onToast }: LogbookScreenProps) {
  const stats = useMemo(() => computeLogbookStats(logs), [logs]);
  const [selectedDate, setSelectedDate] = useState(() => toLocalDateKey(new Date()));
  const [confirmDeleteAll, setConfirmDeleteAll] = useState(false);
  const [confirmDeleteOne, setConfirmDeleteOne] = useState<LogEntry | null>(null);
  const [editingNotes, setEditingNotes] = useState<LogEntry | null>(null);
  const [notesDraft, setNotesDraft] = useState('');

  const [manualOpen, setManualOpen] = useState(false);
  const [manualName, setManualName] = useState('Meditation');
  const [manualDate, setManualDate] = useState(() => toLocalDateKey(new Date()));
  const [manualTime, setManualTime] = useState('08:00');
  const [manualMinutes, setManualMinutes] = useState(20);

  const prevDate = findPreviousDate(stats.practicedDatesAsc, selectedDate);
  const nextDate = findNextDate(stats.practicedDatesAsc, selectedDate);

  const filteredLogs = useMemo(
    () =>
      logs
        .filter((entry) => epochToLocalDateKey(entry.start) === selectedDate)
        .sort((a, b) => b.start - a.start),
    [logs, selectedDate],
  );

  const handleAddManual = async () => {
    const trimmedName = manualName.trim() || 'Meditation';
    const [y, m, d] = manualDate.split('-').map(Number);
    const [hh, mm] = manualTime.split(':').map(Number);
    const startDate = new Date(y, (m || 1) - 1, d || 1, hh || 0, mm || 0, 0, 0);
    const start = startDate.getTime();
    const duration = Math.round(manualMinutes * 60_000);
    if (!Number.isFinite(start) || start <= 0) {
      onToast('Select a valid date and time.');
      return;
    }
    if (duration < MIN_LOG_DURATION_MS || duration > MAX_LOG_DURATION_MS) {
      onToast('Duration must be between 1 minute and 7 days.');
      return;
    }
    const entry: LogEntry = {
      id: generateId(),
      name: trimmedName,
      start,
      duration,
      completed: true,
      notes: '',
    };
    await onSaveLogs([...logs, entry]);
    // Automatically jump the filter to the newly added entry's date.
    setSelectedDate(toLocalDateKey(startDate));
    setManualOpen(false);
    onToast('Meditation entry added.');
  };

  const handleSaveNotes = async () => {
    if (!editingNotes) return;
    const next = logs.map((entry) =>
      entry.id === editingNotes.id ? { ...entry, notes: notesDraft } : entry,
    );
    await onSaveLogs(next);
    setEditingNotes(null);
    onToast('Notes saved.');
  };

  return (
    <div className="screen-stack">
      <p className="note-text">Your practice, remembered:</p>

      <section className="card">
        <div className="item-header" style={{ flexWrap: 'wrap' }}>
          <strong>Today: {Math.floor(stats.todayMs / 60_000)} min</strong>
          <strong>Last 7 days: {Math.floor(stats.last7DaysMs / 60_000)} min</strong>
        </div>
        <p className="item-meta">
          {stats.totalCount}x | {Math.floor(stats.totalMs / 60_000)} min total |{' '}
          {stats.streakDays} days non-stop
        </p>

        <div className="bar-chart" aria-label="Last 7 days activity">
          {stats.bars.map((bar) => (
            <div key={bar.dateKey} className="bar-row">
              <span>{bar.label}</span>
              <div className="bar-track">
                <div
                  className="bar-fill"
                  style={{ width: `${Math.round(bar.ratio * 100)}%` }}
                />
              </div>
              <span className="bar-value">{Math.floor(bar.durationMs / 60_000)} min</span>
            </div>
          ))}
        </div>
      </section>

      <div className="btn-row">
        <button
          type="button"
          className="btn btn-primary"
          onClick={() => {
            setManualDate(selectedDate);
            setManualOpen(true);
          }}
        >
          <Icon name="add" size={18} />
          <span>Meditation</span>
        </button>
        <button
          type="button"
          className="btn"
          disabled={logs.length === 0}
          onClick={() => setConfirmDeleteAll(true)}
        >
          <Icon name="delete" size={18} />
          <span>Delete all</span>
        </button>
      </div>

      <div className="date-filter" role="group" aria-label="Filter logbook by date">
        <button
          type="button"
          className="btn btn-icon"
          aria-label="Previous practice day"
          disabled={!prevDate}
          onClick={() => prevDate && setSelectedDate(prevDate)}
        >
          &lt;
        </button>
        <label className="field" style={{ margin: 0 }}>
          <span className="sr-only" style={{ position: 'absolute', width: 1, height: 1, overflow: 'hidden', clip: 'rect(0 0 0 0)' }}>
            Selected date
          </span>
          <input
            type="date"
            className="input"
            value={selectedDate}
            onChange={(e) => e.target.value && setSelectedDate(e.target.value)}
            style={{ textAlign: 'center' }}
          />
        </label>
        <button
          type="button"
          className="btn btn-icon"
          aria-label="Next practice day"
          disabled={!nextDate}
          onClick={() => nextDate && setSelectedDate(nextDate)}
        >
          &gt;
        </button>
      </div>

      {filteredLogs.length === 0 ? (
        <section className="card">
          <p className="card-subtitle">No entries recorded on {selectedDate}.</p>
        </section>
      ) : (
        filteredLogs.map((entry) => (
          <section key={entry.id} className="card screen-stack">
            <div className="item-header">
              <div>
                <h2 className="card-title" style={{ margin: 0 }}>
                  {entry.name}
                </h2>
                <p className="item-meta">
                  {formatEntryTime(entry.start)} · {formatDurationMinutes(entry.duration)} ·{' '}
                  {entry.completed ? 'Completed' : 'Stopped early'}
                </p>
              </div>
            </div>
            {entry.notes && <p className="note-text">{entry.notes}</p>}
            <div className="btn-row">
              <button
                type="button"
                className="btn btn-icon"
                aria-label={`Notes for ${entry.name}`}
                title="Notes"
                onClick={() => {
                  setEditingNotes(entry);
                  setNotesDraft(entry.notes);
                }}
              >
                <Icon name="edit" size={20} />
              </button>
              <button
                type="button"
                className="btn btn-icon"
                aria-label={`Delete ${entry.name}`}
                title="Delete"
                onClick={() => setConfirmDeleteOne(entry)}
              >
                <Icon name="delete" size={20} />
              </button>
            </div>
          </section>
        ))
      )}

      {manualOpen && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="manual-log-title"
          onClick={() => setManualOpen(false)}
        >
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <h2 id="manual-log-title" className="card-title" style={{ margin: 0 }}>
              Add Meditation Entry
            </h2>
            <div className="field">
              <label htmlFor="manual-name">Name</label>
              <input
                id="manual-name"
                className="input"
                type="text"
                value={manualName}
                onChange={(e) => setManualName(e.target.value)}
              />
            </div>
            <div className="form-grid">
              <div className="field">
                <label htmlFor="manual-date">Date</label>
                <input
                  id="manual-date"
                  className="input"
                  type="date"
                  value={manualDate}
                  onChange={(e) => setManualDate(e.target.value)}
                />
              </div>
              <div className="field">
                <label htmlFor="manual-time">Start time</label>
                <input
                  id="manual-time"
                  className="input"
                  type="time"
                  value={manualTime}
                  onChange={(e) => setManualTime(e.target.value)}
                />
              </div>
            </div>
            <div className="field">
              <label htmlFor="manual-minutes">Duration (minutes)</label>
              <input
                id="manual-minutes"
                className="input"
                type="number"
                min={1}
                max={10080}
                value={manualMinutes}
                onChange={(e) => setManualMinutes(Number(e.target.value) || 0)}
              />
            </div>
            <div className="modal-actions">
              <button type="button" className="btn" onClick={() => setManualOpen(false)}>
                Cancel
              </button>
              <button type="button" className="btn btn-primary" onClick={() => void handleAddManual()}>
                Add
              </button>
            </div>
          </div>
        </div>
      )}

      {editingNotes && (
        <div
          className="modal-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="notes-dialog-title"
          onClick={() => setEditingNotes(null)}
        >
          <div className="modal-panel" onClick={(e) => e.stopPropagation()}>
            <h2 id="notes-dialog-title" className="card-title" style={{ margin: 0 }}>
              Notes · {editingNotes.name}
            </h2>
            <textarea
              className="textarea"
              rows={5}
              value={notesDraft}
              onChange={(e) => setNotesDraft(e.target.value)}
              placeholder="Write reflections about this session..."
            />
            <div className="modal-actions">
              <button type="button" className="btn" onClick={() => setEditingNotes(null)}>
                Cancel
              </button>
              <button type="button" className="btn btn-primary" onClick={() => void handleSaveNotes()}>
                Save
              </button>
            </div>
          </div>
        </div>
      )}

      {confirmDeleteAll && (
        <ConfirmDialog
          title="Do you really want to delete all meditation entries?"
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteAll(false)}
          onConfirm={() => {
            setConfirmDeleteAll(false);
            void onSaveLogs([]).then(() => onToast('All entries deleted.'));
          }}
        />
      )}

      {confirmDeleteOne && (
        <ConfirmDialog
          title="Delete this entry?"
          message={`${confirmDeleteOne.name} · ${formatDurationMinutes(confirmDeleteOne.duration)}`}
          confirmLabel="Delete"
          danger
          onCancel={() => setConfirmDeleteOne(null)}
          onConfirm={() => {
            const target = confirmDeleteOne;
            setConfirmDeleteOne(null);
            void onSaveLogs(logs.filter((l) => l.id !== target.id)).then(() =>
              onToast('Entry deleted.'),
            );
          }}
        />
      )}
    </div>
  );
}
