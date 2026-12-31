package com.koracan.tea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.koracan.tea.events.TestFixtures.MutableClock;

public class EventLogTest {

    @Test
    public void assignsMonotonicSeqStartingAtOneAndUsesClock() {
        MutableClock clock = new TestFixtures.MutableClock(100L);
        EventLog log = new EventLog(clock, 16);
        assertEquals(0L, log.currentSeq());
        assertEquals(100L, log.currentTick());

        Map<String, Object> d1 = new LinkedHashMap<String, Object>();
        d1.put("n", Integer.valueOf(1));
        log.publish("a", d1, "h1");
        clock.tick = 105L;
        log.publish("b", emptyData(), "h2", "h3");

        assertEquals(2L, log.currentSeq());
        assertEquals(105L, log.currentTick());
        List<Event> events = log.poll(0L, null, null, 10);
        assertEquals(2, events.size());
        assertEquals(1L, events.get(0).seq);
        assertEquals("a", events.get(0).type);
        assertEquals(100L, events.get(0).tick);
        assertEquals(Collections.singletonList("h1"), events.get(0).handles);
        assertEquals(d1, events.get(0).data);
        assertEquals(2L, events.get(1).seq);
        assertEquals(105L, events.get(1).tick);
        assertEquals(Arrays.asList("h2", "h3"), events.get(1).handles);
    }

    @Test
    public void ringBufferEvictsOldestEventsButSeqKeepsGrowing() {
        MutableClock clock = new TestFixtures.MutableClock(0L);
        EventLog log = new EventLog(clock, 3);
        for (int i = 1; i <= 5; i++) {
            log.publish("t" + i, emptyData());
            clock.tick++;
        }
        assertEquals(5L, log.currentSeq());
        List<Event> buffered = log.poll(0L, null, null, 100);
        assertEquals(3, buffered.size());
        assertEquals(3L, buffered.get(0).seq);
        assertEquals(4L, buffered.get(1).seq);
        assertEquals(5L, buffered.get(2).seq);
        List<Event> afterThree = log.poll(3L, null, null, 100);
        assertEquals(2, afterThree.size());
        assertEquals(4L, afterThree.get(0).seq);
        assertEquals(5L, afterThree.get(1).seq);
    }

    @Test
    public void rejectsNonPositiveCapacity() {
        MutableClock clock = new TestFixtures.MutableClock(0L);
        try {
            new EventLog(clock, 0);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {}
    }

    @Test
    public void pollFiltersByTypeHandlesAfterAndLimit() {
        EventLog log = new EventLog(new TestFixtures.MutableClock(10L), 32);
        log.publish("machine.state", emptyData(), "m1");
        log.publish("job.state", emptyData());
        log.publish("machine.state", emptyData(), "m2");
        log.publish("custom", emptyData(), "m1", "m2");
        log.publish("machine.state", emptyData(), "m1");

        assertEquals(Arrays.asList(1L, 2L, 3L, 4L, 5L), seqs(log.poll(0L, null, null, 100)));
        assertEquals(
            Arrays.asList(1L, 2L, 3L, 4L, 5L),
            seqs(log.poll(0L, Collections.<String>emptyList(), Collections.<String>emptyList(), 100)));
        assertEquals(
            Arrays.asList(1L, 3L, 5L),
            seqs(log.poll(0L, Collections.singletonList("machine.state"), null, 100)));
        assertEquals(Arrays.asList(2L), seqs(log.poll(0L, Collections.singletonList("job.state"), null, 100)));
        assertEquals(Arrays.asList(1L, 4L, 5L), seqs(log.poll(0L, null, Collections.singletonList("m1"), 100)));
        assertEquals(Arrays.asList(3L, 4L), seqs(log.poll(0L, null, Collections.singletonList("m2"), 100)));
        assertEquals(Arrays.asList(1L, 3L, 4L, 5L), seqs(log.poll(0L, null, Arrays.asList("m1", "m2"), 100)));
        assertEquals(
            Arrays.asList(1L, 5L),
            seqs(log.poll(0L, Collections.singletonList("machine.state"), Collections.singletonList("m1"), 100)));
        assertEquals(
            Collections.<Long>emptyList(),
            seqs(log.poll(0L, Collections.singletonList("job.state"), Collections.singletonList("m1"), 100)));
        assertEquals(Arrays.asList(3L, 5L), seqs(log.poll(1L, Collections.singletonList("machine.state"), null, 100)));
        assertEquals(Arrays.asList(1L, 2L), seqs(log.poll(0L, null, null, 2)));
        assertEquals(Collections.<Long>emptyList(), seqs(log.poll(0L, null, null, 0)));
        assertEquals(Collections.<Long>emptyList(), seqs(log.poll(5L, null, null, 100)));
    }

    @Test
    public void listenersAreNotifiedSynchronouslyInOrderAndCanBeRemoved() {
        EventLog log = new EventLog(new TestFixtures.MutableClock(1L), 16);
        List<Long> seen = new ArrayList<>();
        EventLog.Listener listener = event -> seen.add(event.seq);
        log.addListener(listener);
        log.publish("a", emptyData());
        assertEquals(Collections.singletonList(1L), seen);
        assertEquals(1L, log.currentSeq());
        log.publish("b", emptyData());
        assertEquals(Arrays.asList(1L, 2L), seen);
        log.removeListener(listener);
        log.publish("c", emptyData());
        assertEquals(Arrays.asList(1L, 2L), seen);
    }

    @Test
    public void throwingListenerDoesNotBreakOtherListenersOrPublishing() {
        EventLog log = new EventLog(new TestFixtures.MutableClock(1L), 16);
        AtomicInteger goodCalls = new AtomicInteger();
        log.addListener(event -> { throw new RuntimeException("bad listener"); });
        log.addListener(event -> goodCalls.incrementAndGet());
        log.publish("a", emptyData());
        assertEquals(1, goodCalls.get());
        assertEquals(1L, log.currentSeq());
        assertEquals(
            1,
            log.poll(0L, null, null, 10)
                .size());
    }

    @Test
    public void listenerSeesStoredEventPayloadCopy() {
        EventLog log = new EventLog(new TestFixtures.MutableClock(1L), 16);
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("k", "v");
        final Event[] received = new Event[1];
        log.addListener(event -> received[0] = event);
        log.publish("type", data, "h");
        data.put("k", "changed");
        assertEquals("v", received[0].data.get("k"));
        assertEquals("type", received[0].type);
        assertEquals(Collections.singletonList("h"), received[0].handles);
        assertTrue(
            log.poll(0L, null, null, 10)
                .get(0)
                .equals(received[0]));
    }

    private static Map<String, Object> emptyData() {
        return new LinkedHashMap<String, Object>();
    }

    private static List<Long> seqs(List<Event> events) {
        List<Long> result = new ArrayList<>();
        for (Event event : events) result.add(event.seq);
        return result;
    }
}
