package com.koracan.bea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.bea.events.TestFixtures.MutableClock;
import com.koracan.bea.model.ContainerAccess;
import com.koracan.bea.model.ContainerRef;
import com.koracan.bea.model.EventSink;
import com.koracan.bea.model.MachineState;
import com.koracan.bea.model.Pos;
import com.koracan.bea.model.WorldGateway;

public class MachineWatcherTest {

    @Test
    public void firstScanSeedsSilently() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        gateway.refs = Arrays.asList(
            ref("m1", "machine", state(true, false, 0)),
            ref("m2", "multiblock", state(true, true, 10)),
            ref("c1", "chest", null));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);

        watcher.onTick();
        assertEquals(1, gateway.listCalls);
        assertTrue(sink.events.isEmpty());
    }

    @Test
    public void publishesOnlyWhenStateChanges() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 25);
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // Before the 5 tick scan interval nothing is queried.
        for (int i = 1; i <= 4; i++) {
            gateway.clock.tick = i;
            watcher.onTick();
        }
        assertEquals(1, gateway.listCalls);
        assertTrue(sink.events.isEmpty());

        // Unchanged scan does not publish.
        gateway.clock.tick = 5L;
        watcher.onTick();
        assertEquals(2, gateway.listCalls);
        assertTrue(sink.events.isEmpty());

        gateway.clock.tick = 10L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(3, gateway.listCalls);
        assertEquals(1, sink.events.size());
        Published published = sink.events.get(0);
        assertEquals("machine.state", published.type);
        assertEquals(Collections.singletonList("m1"), published.handles);
        assertEquals(
            "m1",
            published.data.get("handle")
                .getAsString());
        assertEquals(s1b.toJson(), published.data.getAsJsonObject("state"));

        // Repeating the new state stays quiet.
        gateway.clock.tick = 15L;
        watcher.onTick();
        assertEquals(1, sink.events.size());
    }

    @Test
    public void tracksMultipleMachinesAndPublishesEachChange() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        MachineState a1 = state(true, false, 0);
        MachineState b1 = state(true, false, 0);
        MachineState a2 = state(true, true, 1);
        MachineState b2 = state(false, false, 0);
        gateway.refs = Arrays.asList(ref("a", "machine", a1), ref("b", "multiblock", b1));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();

        gateway.clock.tick = 5L;
        gateway.refs = Arrays.asList(ref("a", "machine", a2), ref("b", "multiblock", b1));
        watcher.onTick();
        assertEquals(1, sink.events.size());
        assertEquals(
            "a",
            sink.events.get(0).data.get("handle")
                .getAsString());

        gateway.clock.tick = 10L;
        gateway.refs = Arrays.asList(ref("a", "machine", a2), ref("b", "multiblock", b2));
        watcher.onTick();
        assertEquals(2, sink.events.size());
        assertEquals(
            "b",
            sink.events.get(1).data.get("handle")
                .getAsString());
        assertEquals(Collections.singletonList("b"), sink.events.get(1).handles);
        assertEquals(b2.toJson(), sink.events.get(1).data.getAsJsonObject("state"));
    }

    @Test
    public void disappearedMachineIsDroppedAndReappearanceSeedsSilently() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        MachineState m1 = state(true, false, 0);
        MachineState m2 = state(true, false, 0);
        MachineState m2b = state(true, true, 5);
        MachineState m2c = state(true, true, 9);
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();

        gateway.clock.tick = 5L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", m1));
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // m2 comes back with a different state; because it was dropped it is seeded silently.
        gateway.clock.tick = 10L;
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2b));
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // A later change to m2 is published against the freshly seeded state.
        gateway.clock.tick = 15L;
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2c));
        watcher.onTick();
        assertEquals(1, sink.events.size());
        assertEquals(
            "m2",
            sink.events.get(0).data.get("handle")
                .getAsString());
        assertEquals(m2c.toJson(), sink.events.get(0).data.getAsJsonObject("state"));
    }

    @Test
    public void skipsMachineRefsWithNullStateAndNonMachineRefs() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 3);
        gateway.refs = Collections.singletonList(ref("m1", "machine", null));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // First valid observation seeds silently.
        gateway.clock.tick = 5L;
        gateway.refs = Arrays.asList(ref("m1", "machine", s1), ref("chest", "chest", s1));
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // Null state on a machine ref is skipped and drops tracking; no exception, no event.
        gateway.clock.tick = 10L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", null));
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        // Returning with the same state reseeds silently.
        gateway.clock.tick = 15L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        gateway.clock.tick = 20L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(1, sink.events.size());
        assertEquals(
            "m1",
            sink.events.get(0).data.get("handle")
                .getAsString());
    }

    @Test
    public void handlesGatewayExceptionsGracefullyAndRecovers() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 4);
        gateway.listError = new RuntimeException("boom");
        MachineWatcher watcher = new MachineWatcher(gateway, sink);

        // Must not throw out of the tick loop; retries only on the next scan interval.
        watcher.onTick();
        gateway.clock.tick = 1L;
        watcher.onTick();
        gateway.clock.tick = 5L;
        watcher.onTick();
        assertEquals(2, gateway.listCalls);
        assertTrue(sink.events.isEmpty());

        gateway.listError = null;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        gateway.clock.tick = 10L;
        watcher.onTick();
        assertTrue(sink.events.isEmpty());

        gateway.clock.tick = 15L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(1, sink.events.size());
        assertEquals(
            "m1",
            sink.events.get(0).data.get("handle")
                .getAsString());
    }

    @Test
    public void handlesGameTimeExceptionGracefully() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        gateway.gameTimeError = new RuntimeException("clock broke");
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();
        assertEquals(0, gateway.listCalls);

        gateway.gameTimeError = null;
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        watcher.onTick();
        assertEquals(1, gateway.listCalls);
        assertTrue(sink.events.isEmpty());
    }

    @Test
    public void scanIntervalFollowsGameTime() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        gateway.clock.tick = 7L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();
        assertEquals(1, gateway.listCalls);

        gateway.clock.tick = 11L; // 4 ticks later
        watcher.onTick();
        assertEquals(1, gateway.listCalls);

        gateway.clock.tick = 12L; // 5 ticks later
        watcher.onTick();
        assertEquals(2, gateway.listCalls);

        gateway.clock.tick = 100L; // large jump scans immediately
        watcher.onTick();
        assertEquals(3, gateway.listCalls);
    }

    @Test
    public void nullRefListIsHandledAsEmpty() {
        FakeGateway gateway = new FakeGateway();
        RecordingSink sink = new RecordingSink();
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        MachineWatcher watcher = new MachineWatcher(gateway, sink);
        watcher.onTick();
        gateway.refs = null;
        gateway.clock.tick = 5L;
        watcher.onTick();
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        gateway.clock.tick = 10L;
        watcher.onTick();
        assertTrue(sink.events.isEmpty());
    }

    private static MachineState state(boolean formed, boolean running, int progress) {
        return new MachineState(
            formed,
            running,
            running,
            progress,
            100,
            "",
            running ? "running" : "idle",
            new JsonObject());
    }

    private static ContainerRef ref(String handle, String kind, MachineState state) {
        return new ContainerRef(handle, kind, handle, new Pos(0, 0, 0, 0), state);
    }

    private static final class Published {

        final String type;
        final JsonObject data;
        final List<String> handles;

        Published(String type, JsonObject data, List<String> handles) {
            this.type = type;
            this.data = data;
            this.handles = handles;
        }
    }

    private static final class RecordingSink implements EventSink {

        final List<Published> events = new ArrayList<>();

        @Override
        public void publish(String type, JsonObject data, String... handles) {
            events.add(new Published(type, data, Arrays.asList(handles)));
        }
    }

    private static final class FakeGateway implements WorldGateway {

        final MutableClock clock = new MutableClock(0L);
        List<ContainerRef> refs = new ArrayList<>();
        RuntimeException listError;
        RuntimeException gameTimeError;
        int listCalls;

        @Override
        public long gameTime() {
            if (gameTimeError != null) throw gameTimeError;
            return clock.tick;
        }

        @Override
        public List<ContainerRef> listLoaded() {
            listCalls++;
            if (listError != null) throw listError;
            return refs;
        }

        @Override
        public ContainerAccess open(String handle) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ContainerAccess> openIfPresent(String handle) {
            return Optional.empty();
        }
    }
}
