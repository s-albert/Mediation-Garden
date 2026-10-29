package at.koan.meditationhub;

import java.util.List;
import java.util.ArrayList;
import java.util.function.LongSupplier;

/** Monotonic, pause-aware clock. Has no Android dependencies. All calls use one thread. */
public final class SessionEngine {
    public enum State { IDLE, PREPARING, RUNNING, PAUSED, FINISHED }
    public static final class Step {
        public final long duration, delay, interval;
        public Step(long duration, long delay, long interval) {
            if (duration < 0 || delay < 0 || interval < 0) throw new IllegalArgumentException("Negative time");
            this.duration = duration; this.delay = delay; this.interval = interval;
        }
    }
    public interface Listener {
        void onStart(int index);
        void onInterval(int index);
        void onEnd(int index, long elapsed, boolean completed);
    }
    private final LongSupplier clock;
    private final Listener listener;
    private final List<Step> steps;
    private long anchor, accumulated, nextInterval;
    private int index;
    private boolean announced;
    private State state = State.IDLE;

    public SessionEngine(List<Step> steps, LongSupplier clock, Listener listener) {
        if (steps.isEmpty()) throw new IllegalArgumentException("Empty sequence");
        this.steps = new ArrayList<>(steps); this.clock = clock; this.listener = listener;
    }
    public void start() {
        if (state != State.IDLE) return;
        begin();
        tick();
    }
    private void begin() {
        anchor = clock.getAsLong(); accumulated = 0; announced = false;
        nextInterval = steps.get(index).interval;
        state = State.PREPARING;
    }
    private long total() {
        return accumulated + ((state == State.PAUSED || state == State.FINISHED || state == State.IDLE)
                ? 0 : Math.max(0, clock.getAsLong() - anchor));
    }
    public long elapsed() {
        long active = Math.max(0, total() - steps.get(index).delay);
        long limit = steps.get(index).duration;
        return limit == 0 ? active : Math.min(limit, active);
    }
    public long delayRemaining() { return Math.max(0, steps.get(index).delay - total()); }
    public long remaining() { return steps.get(index).duration == 0 ? 0 : Math.max(0, steps.get(index).duration - elapsed()); }
    public int index() { return index; }
    public State state() { return state; }
    public boolean active() { return state == State.RUNNING || state == State.PREPARING || state == State.PAUSED; }
    public void tick() {
        if (state != State.PREPARING && state != State.RUNNING) return;
        Step step = steps.get(index);
        if (total() < step.delay) return;
        state = State.RUNNING;
        if (!announced) { announced = true; listener.onStart(index); }
        long active = elapsed();
        if (step.duration > 0 && active >= step.duration) {
            accumulated = total(); state = State.FINISHED;
            listener.onEnd(index, step.duration, true);
            if (++index < steps.size()) { begin(); tick(); } else { index = steps.size() - 1; }
            return;
        }
        if (step.interval > 0 && active >= nextInterval) {
            // One bell on a delayed tick, never a burst of every missed interval.
            nextInterval = (active / step.interval + 1) * step.interval;
            listener.onInterval(index);
        }
    }
    public void pause() {
        tick();
        if (state == State.RUNNING || state == State.PREPARING) {
            accumulated = total(); state = State.PAUSED;
        }
    }
    public void resume() {
        if (state != State.PAUSED) return;
        anchor = clock.getAsLong();
        state = total() < steps.get(index).delay ? State.PREPARING : State.RUNNING;
        tick();
    }
    public void stop() {
        if (!active()) return;
        long elapsed = elapsed();
        accumulated = total(); state = State.FINISHED;
        if (announced && elapsed > 0) listener.onEnd(index, elapsed, false);
    }
}
