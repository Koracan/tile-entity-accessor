package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.TeaException;

final class Fakes {

    static final String HANDLE = "n-0123456789abcdef";
    static final String HANDLE2 = "n-fedcba9876543210";
    static final String CPU_ID = "k-00000000000000aa";

    static final CraftCpuInfo CPU = new CraftCpuInfo(
        CPU_ID,
        "Main CPU",
        false,
        4,
        4096L,
        Long.valueOf(0L),
        Long.valueOf(0L),
        Long.valueOf(0L),
        null,
        Long.valueOf(0L),
        "ALLOW_ALL");

    /** Fake parser avoiding Minecraft/FML registry bootstrap in the plain JUnit JVM. */
    static final CraftTargetParser PARSER = new CraftTargetParser() {

        @Override
        public CraftTarget parse(ResourceStack resourceSpec, long count) {
            String item = resourceSpec != null && resourceSpec.isItem() && !resourceSpec.item.isEmpty()
                ? resourceSpec.item
                : "minecraft:coal";
            ResourceStack resource = resourceSpec != null ? resourceSpec.withCount(count)
                : ResourceStack.item(item, 0, count, null, "", "");
            return new CraftTarget("payload:" + item + ":" + count, resource);
        }
    };

    private Fakes() {}

    static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    static final class SimulationCall {

        final String handle;
        final CraftTarget target;
        final CraftSimulationCallback callback;

        SimulationCall(String handle, CraftTarget target, CraftSimulationCallback callback) {
            this.handle = handle;
            this.target = target;
            this.callback = callback;
        }
    }

    interface SubmitHandler {

        CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle, CraftJobListener listener);
    }

    static final class FakeCraftAccess implements AeCraftAccess {

        final Set<String> networks = new LinkedHashSet<String>();
        final List<CraftCpuInfo> cpus = new ArrayList<CraftCpuInfo>();
        final List<SimulationCall> simulations = new ArrayList<SimulationCall>();
        SubmitHandler submitHandler;

        FakeCraftAccess(String... knownNetworks) {
            for (String network : knownNetworks) {
                if (network != null) networks.add(network);
            }
        }

        private void requireNetwork(String handle) {
            if (!networks.contains(handle)) {
                throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + handle);
            }
        }

        @Override
        public void beginSimulation(String networkHandle, CraftTarget target, CraftSimulationCallback callback) {
            requireNetwork(networkHandle);
            simulations.add(new SimulationCall(networkHandle, target, callback));
        }

        @Override
        public CraftSubmission submit(String networkHandle, CraftPlanResult simulation, String cpuHandle,
            CraftJobListener listener) {
            requireNetwork(networkHandle);
            if (submitHandler == null) throw new AssertionError("unexpected submit call");
            return submitHandler.submit(networkHandle, simulation, cpuHandle, listener);
        }

        @Override
        public List<CraftCpuInfo> cpus(String networkHandle) {
            requireNetwork(networkHandle);
            return new ArrayList<CraftCpuInfo>(cpus);
        }

        SimulationCall lastSimulation() {
            return simulations.isEmpty() ? null : simulations.get(simulations.size() - 1);
        }
    }

    static final class FakeJobHandle implements CraftJobHandle {

        private final CraftJobListener listener;
        boolean cancelled;
        boolean done;
        int cancelCalls;
        boolean cancelNotifies = true;
        CraftProgress progress;

        FakeJobHandle(CraftJobListener listener) {
            this.listener = listener;
        }

        @Override
        public void cancel() {
            cancelCalls++;
            cancelled = true;
            if (cancelNotifies) notifyListener();
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public boolean isDone() {
            return done;
        }

        @Override
        public CraftProgress progress() {
            return progress;
        }

        void complete() {
            done = true;
            notifyListener();
        }

        void completeSilently() {
            done = true;
        }

        void cancelSilently() {
            cancelled = true;
        }

        void notifyListener() {
            if (listener != null) listener.onStateChange();
        }
    }

    static final class EventRecord {

        final String type;
        final JsonObject data;
        final List<String> handles;

        EventRecord(String type, JsonObject data, List<String> handles) {
            this.type = type;
            this.data = data;
            this.handles = handles;
        }
    }

    static final class RecordingSink implements EventSink {

        final List<EventRecord> events = new ArrayList<EventRecord>();

        @Override
        public void publish(String type, JsonObject data, String... handles) {
            List<String> handleList = handles == null ? Collections.<String>emptyList() : Arrays.asList(handles);
            events.add(new EventRecord(type, data, handleList));
        }
    }
}
