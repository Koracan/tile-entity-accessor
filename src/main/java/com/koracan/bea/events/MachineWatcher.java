package com.koracan.bea.events;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonObject;
import com.koracan.bea.model.ContainerRef;
import com.koracan.bea.model.EventSink;
import com.koracan.bea.model.MachineState;
import com.koracan.bea.model.WorldGateway;

/**
 * Watches loaded machines and publishes a "machine.state" event whenever their state changes. Scans every 5 server
 * ticks. The first state observed for a handle only seeds the snapshot and is not published; machines that disappear
 * are dropped from tracking and reappearing machines are seeded silently again.
 * <p>
 * Must be called on the server tick thread.
 */
public final class MachineWatcher {

    public static final String EVENT_TYPE = "machine.state";
    public static final long SCAN_INTERVAL_TICKS = 5L;

    private static final Logger LOG = LogManager.getLogger(MachineWatcher.class);

    private final WorldGateway gateway;
    private final EventSink sink;
    private final Map<String, MachineState> lastStates = new HashMap<>();
    private long lastScanTick = Long.MIN_VALUE;
    private boolean gatewayErrorLogged = false;

    public MachineWatcher(WorldGateway gateway, EventSink sink) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    /** Call once per server tick; scans only every {@link #SCAN_INTERVAL_TICKS} game ticks. */
    public void onTick() {
        long now;
        try {
            now = gateway.gameTime();
        } catch (RuntimeException e) {
            logGatewayError(e);
            return;
        }
        if (lastScanTick != Long.MIN_VALUE && now >= lastScanTick && now - lastScanTick < SCAN_INTERVAL_TICKS) {
            return;
        }
        lastScanTick = now;
        scan();
    }

    private void scan() {
        List<ContainerRef> refs;
        try {
            refs = gateway.listLoaded();
        } catch (RuntimeException e) {
            logGatewayError(e);
            return;
        }
        gatewayErrorLogged = false;

        Set<String> seen = new HashSet<>();
        if (refs != null) {
            for (ContainerRef ref : refs) {
                if (ref == null || ref.handle == null || !ref.isMachine() || ref.machine == null) continue;
                String handle = ref.handle;
                MachineState state = ref.machine;
                seen.add(handle);
                MachineState previous = lastStates.get(handle);
                if (previous == null) {
                    // Seed silently on first observation.
                    lastStates.put(handle, state);
                } else if (!previous.equals(state)) {
                    lastStates.put(handle, state);
                    publish(handle, state);
                }
            }
        }
        lastStates.keySet()
            .retainAll(seen);
    }

    private void publish(String handle, MachineState state) {
        JsonObject data = new JsonObject();
        data.addProperty("handle", handle);
        data.add("state", state.toJson());
        sink.publish(EVENT_TYPE, data, handle);
    }

    private void logGatewayError(RuntimeException e) {
        if (!gatewayErrorLogged) {
            gatewayErrorLogged = true;
            LOG.warn("MachineWatcher: gateway scan failed; will retry on the next scan interval", e);
        }
    }
}
