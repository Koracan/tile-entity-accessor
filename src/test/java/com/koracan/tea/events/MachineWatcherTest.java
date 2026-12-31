package com.koracan.tea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.events.TestFixtures.MutableClock;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.WorldGateway;

public class MachineWatcherTest {

    @Test
    public void firstScanSeedsSilently() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        gateway.refs = Arrays.asList(
            ref("m1", "machine", state(true, false, 0)),
            ref("m2", "multiblock", state(true, true, 10)),
            ref("c1", "chest", null));
        MachineWatcher watcher = new MachineWatcher(gateway, log);

        watcher.onTick();
        assertTrue(events(log).isEmpty());
    }

    @Test
    public void publishesOnlyWhenStateChanges() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 25);
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        for (int i = 1; i <= 4; i++) {
            gateway.clock.tick = i;
            watcher.onTick();
        }
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 5L;
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 10L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(1, events(log).size());
        Event published = events(log).get(0);
        assertEquals("machine.state", published.type);
        assertEquals(Collections.singletonList("m1"), published.handles);
        assertEquals("m1", published.data.get("handle"));
        assertEquals(
            s1b.toJson(),
            EventPayloads.toJson(published.data)
                .getAsJsonObject("state"));

        gateway.clock.tick = 15L;
        watcher.onTick();
        assertEquals(1, events(log).size());
    }

    @Test
    public void tracksMultipleMachinesAndPublishesEachChange() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        MachineState a1 = state(true, false, 0);
        MachineState b1 = state(true, false, 0);
        MachineState a2 = state(true, true, 1);
        MachineState b2 = state(false, false, 0);
        gateway.refs = Arrays.asList(ref("a", "machine", a1), ref("b", "multiblock", b1));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();

        gateway.clock.tick = 5L;
        gateway.refs = Arrays.asList(ref("a", "machine", a2), ref("b", "multiblock", b1));
        watcher.onTick();
        assertEquals(1, events(log).size());
        assertEquals("a", events(log).get(0).data.get("handle"));

        gateway.clock.tick = 10L;
        gateway.refs = Arrays.asList(ref("a", "machine", a2), ref("b", "multiblock", b2));
        watcher.onTick();
        assertEquals(2, events(log).size());
        assertEquals("b", events(log).get(1).data.get("handle"));
        assertEquals(Collections.singletonList("b"), events(log).get(1).handles);
        assertEquals(
            b2.toJson(),
            EventPayloads.toJson(events(log).get(1).data)
                .getAsJsonObject("state"));
    }

    @Test
    public void disappearedMachineIsDroppedAndReappearanceSeedsSilently() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        MachineState m1 = state(true, false, 0);
        MachineState m2 = state(true, false, 0);
        MachineState m2b = state(true, true, 5);
        MachineState m2c = state(true, true, 9);
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();

        gateway.clock.tick = 5L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", m1));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 10L;
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2b));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 15L;
        gateway.refs = Arrays.asList(ref("m1", "machine", m1), ref("m2", "machine", m2c));
        watcher.onTick();
        assertEquals(1, events(log).size());
        assertEquals("m2", events(log).get(0).data.get("handle"));
        assertEquals(
            m2c.toJson(),
            EventPayloads.toJson(events(log).get(0).data)
                .getAsJsonObject("state"));
    }

    @Test
    public void skipsMachineRefsWithNullStateAndNonMachineRefs() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 3);
        gateway.refs = Collections.singletonList(ref("m1", "machine", null));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 5L;
        gateway.refs = Arrays.asList(ref("m1", "machine", s1), ref("chest", "chest", s1));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 10L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", null));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 15L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 20L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(1, events(log).size());
        assertEquals("m1", events(log).get(0).data.get("handle"));
    }

    @Test
    public void handlesGatewayExceptionsGracefullyAndRecovers() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        MachineState s1 = state(true, false, 0);
        MachineState s1b = state(true, true, 4);
        gateway.listError = new RuntimeException("boom");
        MachineWatcher watcher = new MachineWatcher(gateway, log);

        watcher.onTick();
        gateway.clock.tick = 1L;
        watcher.onTick();
        gateway.clock.tick = 5L;
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.listError = null;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        gateway.clock.tick = 10L;
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 15L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1b));
        watcher.onTick();
        assertEquals(1, events(log).size());
        assertEquals("m1", events(log).get(0).data.get("handle"));
    }

    @Test
    public void handlesGameTimeExceptionGracefully() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        gateway.gameTimeError = new RuntimeException("clock broke");
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();

        gateway.gameTimeError = null;
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        watcher.onTick();
        assertTrue(events(log).isEmpty());
    }

    @Test
    public void scanIntervalFollowsGameTime() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        gateway.clock.tick = 7L;
        MachineState s1 = state(true, false, 0);
        MachineState s2 = state(true, true, 5);
        MachineState s3 = state(false, false, 0);
        gateway.refs = Collections.singletonList(ref("m1", "machine", s1));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 8L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s2));
        watcher.onTick();
        assertTrue(events(log).isEmpty());

        gateway.clock.tick = 12L;
        watcher.onTick();
        assertEquals(1, events(log).size());
        assertEquals(
            s2.toJson(),
            EventPayloads.toJson(events(log).get(0).data)
                .getAsJsonObject("state"));

        gateway.clock.tick = 100L;
        gateway.refs = Collections.singletonList(ref("m1", "machine", s3));
        watcher.onTick();
        assertEquals(2, events(log).size());
        assertEquals(
            s3.toJson(),
            EventPayloads.toJson(events(log).get(1).data)
                .getAsJsonObject("state"));
    }

    @Test
    public void nullRefListIsHandledAsEmpty() {
        FakeGateway gateway = new FakeGateway();
        EventLog log = new EventLog(gateway::gameTime, 64);
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        MachineWatcher watcher = new MachineWatcher(gateway, log);
        watcher.onTick();
        gateway.refs = null;
        gateway.clock.tick = 5L;
        watcher.onTick();
        gateway.refs = Collections.singletonList(ref("m1", "machine", state(true, false, 0)));
        gateway.clock.tick = 10L;
        watcher.onTick();
        assertTrue(events(log).isEmpty());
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

    private static List<Event> events(EventLog log) {
        return log.poll(0L, null, null, 100);
    }

    private static final class FakeGateway implements WorldGateway {

        final MutableClock clock = new MutableClock(0L);
        List<ContainerRef> refs = new ArrayList<>();
        RuntimeException listError;
        RuntimeException gameTimeError;

        @Override
        public long gameTime() {
            if (gameTimeError != null) throw gameTimeError;
            return clock.tick;
        }

        @Override
        public List<ContainerRef> listLoaded() {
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
