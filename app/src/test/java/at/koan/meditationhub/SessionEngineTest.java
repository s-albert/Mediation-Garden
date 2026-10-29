package at.koan.meditationhub;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class SessionEngineTest {
    long now; List<String> events = new ArrayList<>();
    SessionEngine engine(SessionEngine.Step... steps) {
        return new SessionEngine(Arrays.asList(steps), () -> now, new SessionEngine.Listener() {
            public void onStart(int i) { events.add("start" + i); }
            public void onInterval(int i) { events.add("bell" + i); }
            public void onEnd(int i, long elapsed, boolean done) { events.add("end" + i + ":" + elapsed + ":" + done); }
        });
    }
    @Test public void delayPauseAndFinish() {
        SessionEngine e = engine(new SessionEngine.Step(60000, 10000, 20000)); e.start();
        now = 5000; e.pause(); now = 90000; e.resume();
        assertEquals(5000, e.delayRemaining());
        now = 95000; e.tick(); assertEquals(Collections.singletonList("start0"), events);
        now = 115000; e.tick(); assertEquals(20000, e.elapsed());
        e.pause(); now = 215000; e.resume(); assertEquals(20000, e.elapsed());
        now = 255000; e.tick();
        assertEquals(SessionEngine.State.FINISHED, e.state());
        assertEquals(Arrays.asList("start0", "bell0", "end0:60000:true"), events);
    }
    @Test public void sequenceHasNoIntervalAtEndAndStartsNextStep() {
        SessionEngine e = engine(new SessionEngine.Step(1000,0,1000), new SessionEngine.Step(2000,0,0));
        e.start(); now = 1000; e.tick();
        assertEquals(Arrays.asList("start0","end0:1000:true","start1"), events);
        now = 3000; e.tick(); e.tick(); e.stop();
        assertEquals(4, events.size()); assertEquals("end1:2000:true",events.get(3));
    }
    @Test public void openEndStopsOnceAndExcludesPause() {
        SessionEngine e = engine(new SessionEngine.Step(0,0,0)); e.start();
        now = 1000; e.pause(); now = 10000; e.resume(); now = 12000; e.stop(); e.stop();
        assertEquals(Arrays.asList("start0","end0:3000:false"),events);
    }
    @Test public void stoppingInPreparationDoesNotLogMeditation() {
        SessionEngine e = engine(new SessionEngine.Step(1000,10000,0)); e.start();
        now = 5000; e.stop(); assertTrue(events.isEmpty());
    }
    @Test public void delayedTickDoesNotBurstBells() {
        SessionEngine e = engine(new SessionEngine.Step(60000,0,5000)); e.start();
        now = 26000; e.tick(); e.tick();
        assertEquals(Arrays.asList("start0","bell0"),events);
        now = 30000; e.tick(); assertEquals(3,events.size());
    }
}
