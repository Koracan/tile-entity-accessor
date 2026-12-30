package com.koracan.tea.rpc;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Tick queue wired to the Forge server tick event. Network threads hand work to {@link #submit(Runnable)} and the
 * server tick thread drains it together with the persistent per-tick tasks.
 */
public class ServerTickQueue implements TickQueue {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final long SLOW_TICK_WARN_NANOS = 50L * 1000L * 1000L;
    private static final long DEFAULT_BUDGET_NANOS = 8L * 1000L * 1000L;

    private final ConcurrentLinkedQueue<Runnable> pending = new ConcurrentLinkedQueue<>();
    private final CopyOnWriteArrayList<Runnable> tickTasks = new CopyOnWriteArrayList<>();
    private final Object attachLock = new Object();
    private final AtomicBoolean attached = new AtomicBoolean(false);
    private final long budgetNanos;
    private final LongSupplier clock;

    public ServerTickQueue() {
        this(DEFAULT_BUDGET_NANOS, System::nanoTime);
    }

    ServerTickQueue(long budgetNanos, LongSupplier clock) {
        if (clock == null) throw new NullPointerException("clock");
        this.budgetNanos = Math.max(0L, budgetNanos);
        this.clock = clock;
    }

    @Override
    public void submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        pending.add(task);
    }

    @Override
    public void addTickTask(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        tickTasks.add(task);
    }

    /**
     * Registers the Forge server tick handler. Safe to call multiple times; must be called on or after server start.
     */
    public void attach() {
        synchronized (attachLock) {
            if (!attached.compareAndSet(false, true)) {
                return;
            }
            FMLCommonHandler.instance()
                .bus()
                .register(this);
            LOG.info("TEA tick queue attached to server tick event");
        }
    }

    /**
     * Unregisters the Forge server tick handler. Safe to call multiple times or without a preceding {@link #attach()}.
     */
    public void detach() {
        synchronized (attachLock) {
            if (!attached.compareAndSet(true, false)) {
                return;
            }
            try {
                FMLCommonHandler.instance()
                    .bus()
                    .unregister(this);
            } catch (RuntimeException e) {
                LOG.debug("Failed to unregister TEA tick listener", e);
            }
            LOG.info("TEA tick queue detached from server tick event");
        }
    }

    public boolean isAttached() {
        return attached.get();
    }

    /**
     * Drains all submitted tasks, then runs the per-tick tasks. Exposed for unit tests and called from the Forge tick
     * event listener.
     */
    public void runTick() {
        long tickStart = clock.getAsLong();
        long deadline = tickStart + budgetNanos;
        int drainCount = pending.size();
        int ran = 0;
        for (int i = 0; i < drainCount; i++) {
            Runnable task = pending.poll();
            if (task == null) {
                break;
            }
            runSafely(task);
            ran++;
            if (clock.getAsLong() >= deadline) break;
        }
        long afterPending = clock.getAsLong();
        for (Runnable tickTask : tickTasks) {
            runSafely(tickTask);
        }
        long tickEnd = clock.getAsLong();
        if (tickEnd - tickStart >= SLOW_TICK_WARN_NANOS) {
            LOG.warn(
                "TEA server tick overrun: {} queued task(s) took {} ms, tick tasks took {} ms, total {} ms, {} still queued",
                Integer.valueOf(ran),
                String.format("%.1f", Double.valueOf((afterPending - tickStart) / 1000000.0)),
                String.format("%.1f", Double.valueOf((tickEnd - afterPending) / 1000000.0)),
                String.format("%.1f", Double.valueOf((tickEnd - tickStart) / 1000000.0)),
                Integer.valueOf(pending.size()));
        }
    }

    /**
     * Forge server tick listener (Phase.END only). Public so FML's generated event handler can invoke it.
     */
    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            runTick();
        }
    }

    private static void runSafely(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            LOG.error("TEA tick task failed", t);
        }
    }

}
