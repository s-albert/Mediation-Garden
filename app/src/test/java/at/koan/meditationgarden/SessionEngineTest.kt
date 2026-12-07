package at.koan.meditationgarden

import org.junit.Assert.*
import org.junit.Test

class SessionEngineTest {
    private var now = 0L
    private val events = mutableListOf<String>()

    private fun engine(vararg steps: SessionEngine.Step) = SessionEngine(
        steps.toList(), { now }, object : SessionEngine.Listener {
            override fun onStart(index: Int) { events.add("start$index") }
            override fun onInterval(index: Int) { events.add("bell$index") }
            override fun onEnd(index: Int, elapsed: Long, completed: Boolean) {
                events.add("end$index:$elapsed:$completed")
            }
        }
    )

    @Test fun delayPauseAndFinish() {
        val e = engine(SessionEngine.Step(60000, 10000, 20000))
        e.start()
        now = 5000; e.pause(); now = 90000; e.resume()
        assertEquals(5000L, e.delayRemaining())
        now = 95000; e.tick(); assertEquals(listOf("start0"), events)
        now = 115000; e.tick(); assertEquals(20000L, e.elapsed())
        e.pause(); now = 215000; e.resume(); assertEquals(20000L, e.elapsed())
        now = 255000; e.tick()
        assertEquals(SessionEngine.State.FINISHED, e.state())
        assertEquals(listOf("start0", "bell0", "end0:60000:true"), events)
    }

    @Test fun sequenceHasNoIntervalAtEndAndStartsNextStep() {
        val e = engine(SessionEngine.Step(1000, 0, 1000), SessionEngine.Step(2000, 0, 0))
        e.start(); now = 1000; e.tick()
        assertEquals(listOf("start0", "end0:1000:true", "start1"), events)
        now = 3000; e.tick(); e.tick(); e.stop()
        assertEquals(4, events.size)
        assertEquals("end1:2000:true", events[3])
    }

    @Test fun openEndStopsOnceAndExcludesPause() {
        val e = engine(SessionEngine.Step(0, 0, 0))
        e.start(); now = 1000; e.pause(); now = 10000; e.resume()
        now = 12000; e.stop(); e.stop()
        assertEquals(listOf("start0", "end0:3000:false"), events)
    }

    @Test fun stoppingInPreparationDoesNotLogMeditation() {
        val e = engine(SessionEngine.Step(1000, 10000, 0))
        e.start(); now = 5000; e.stop()
        assertTrue(events.isEmpty())
    }

    @Test fun delayedTickDoesNotBurstBells() {
        val e = engine(SessionEngine.Step(60000, 0, 5000))
        e.start(); now = 26000; e.tick(); e.tick()
        assertEquals(listOf("start0", "bell0"), events)
        now = 30000; e.tick(); assertEquals(3, events.size)
    }
}
