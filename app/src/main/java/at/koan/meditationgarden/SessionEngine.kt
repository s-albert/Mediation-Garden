package at.koan.meditationgarden

import java.util.ArrayList
import java.util.function.LongSupplier
import kotlin.math.max
import kotlin.math.min

/** Monotonic, pause-aware clock. Has no Android dependencies. All calls use one thread.  */
class SessionEngine(steps: List<Step>, clock: LongSupplier, listener: Listener) {
    enum class State {
        IDLE, PREPARING, RUNNING, PAUSED, FINISHED
    }

    class Step(duration: Long, delay: Long, interval: Long) {
        val duration: Long
        val delay: Long
        val interval: Long

        init {
            require(!(duration < 0 || delay < 0 || interval < 0)) { "Negative time" }
            this.duration = duration
            this.delay = delay
            this.interval = interval
        }
    }

    interface Listener {
        fun onStart(index: Int)
        fun onInterval(index: Int)
        fun onEnd(index: Int, elapsed: Long, completed: Boolean)
    }

    private val clock: LongSupplier
    private val listener: Listener
    private val steps: MutableList<Step>
    private var anchor: Long = 0
    private var accumulated: Long = 0
    private var nextInterval: Long = 0
    private var index = 0
    private var announced = false
    private var state = State.IDLE

    init {
        require(!steps.isEmpty()) { "Empty sequence" }
        this.steps = ArrayList<Step>(steps)
        this.clock = clock
        this.listener = listener
    }

    fun start() {
        if (state != State.IDLE) return
        begin()
        tick()
    }

    private fun begin() {
        anchor = clock.getAsLong()
        accumulated = 0
        announced = false
        nextInterval = steps.get(index).interval
        state = State.PREPARING
    }

    private fun total(): Long {
        return accumulated + (if (state == State.PAUSED || state == State.FINISHED || state == State.IDLE) 0 else max(
            0,
            clock.getAsLong() - anchor
        ))
    }

    fun elapsed(): Long {
        val active = max(0, total() - steps.get(index).delay)
        val limit = steps.get(index).duration
        return if (limit == 0L) active else min(limit, active)
    }

    fun delayRemaining(): Long {
        return max(0, steps.get(index).delay - total())
    }

    fun remaining(): Long {
        return if (steps.get(index).duration == 0L) 0 else max(
            0,
            steps.get(index).duration - elapsed()
        )
    }

    fun index(): Int {
        return index
    }

    fun state(): State {
        return state
    }

    fun active(): Boolean {
        return state == State.RUNNING || state == State.PREPARING || state == State.PAUSED
    }

    fun tick() {
        if (state != State.PREPARING && state != State.RUNNING) return
        val step = steps.get(index)
        if (total() < step.delay) return
        state = State.RUNNING
        if (!announced) {
            announced = true
            listener.onStart(index)
        }
        val active = elapsed()
        if (step.duration > 0 && active >= step.duration) {
            accumulated = total()
            state = State.FINISHED
            listener.onEnd(index, step.duration, true)
            if (++index < steps.size) {
                begin()
                tick()
            } else {
                index = steps.size - 1
            }
            return
        }
        if (step.interval > 0 && active >= nextInterval) {
            // One bell on a delayed tick, never a burst of every missed interval.
            nextInterval = (active / step.interval + 1) * step.interval
            listener.onInterval(index)
        }
    }

    fun pause() {
        tick()
        if (state == State.RUNNING || state == State.PREPARING) {
            accumulated = total()
            state = State.PAUSED
        }
    }

    fun resume() {
        if (state != State.PAUSED) return
        anchor = clock.getAsLong()
        state = if (total() < steps.get(index).delay) State.PREPARING else State.RUNNING
        tick()
    }

    fun stop() {
        if (!active()) return
        val elapsed = elapsed()
        accumulated = total()
        state = State.FINISHED
        if (announced && elapsed > 0) listener.onEnd(index, elapsed, false)
    }
}
