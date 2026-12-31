package com.koracan.tea.events;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.WorldGateway;

public final class MachineWatcher {

    public static final String EVENT_TYPE = "machine.state";
    public static final long SCAN_INTERVAL_TICKS = 5L;

    private static final Logger LOG = LogManager.getLogger(MachineWatcher.class);

    private final WorldGateway gateway;
    private final EventLog log;
    private final Map<String, MachineState> lastStates = new HashMap<String, MachineState>();
    private long lastScanTick = Long.MIN_VALUE;
    private boolean gatewayErrorLogged = false;

    public MachineWatcher(WorldGateway gateway, EventLog log) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.log = Objects.requireNonNull(log, "log");
    }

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

        Set<String> seen = new HashSet<String>();
        if (refs != null) {
            for (ContainerRef ref : refs) {
                if (ref == null || ref.handle == null || !ref.isMachine() || ref.machine == null) continue;
                String handle = ref.handle;
                MachineState state = ref.machine;
                seen.add(handle);
                MachineState previous = lastStates.get(handle);
                if (previous == null) {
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
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("handle", handle);
        data.put("state", state);
        log.publish(EVENT_TYPE, data, handle);
    }

    private void logGatewayError(RuntimeException e) {
        if (!gatewayErrorLogged) {
            gatewayErrorLogged = true;
            LOG.warn("MachineWatcher: gateway scan failed; will retry on the next scan interval", e);
        }
    }
}
