package com.koracan.tea.rpc;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public class ServerTickQueue implements TickQueue {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final long SLOW_TICK_WARN_NANOS = 50L * 1000L * 1000L;
    private static final long DEFAULT_BUDGET_NANOS = 8L * 1000L * 1000L;
    private static final long REJECT_WARN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10L);
    static final int DEFAULT_CAPACITY = 1024;

    private final ArrayBlockingQueue<Runnable> pending;
    private final CopyOnWriteArrayList<Runnable> tickTasks = new CopyOnWriteArrayList<>();
    private final Object attachLock = new Object();
    private final AtomicBoolean attached = new AtomicBoolean(false);
    private final AtomicLong rejected = new AtomicLong();
    private final AtomicLong lastRejectWarnNanos = new AtomicLong(Long.MIN_VALUE);
    private final int capacity;
    private final long budgetNanos;
    private final LongSupplier clock;

    public ServerTickQueue() {
        this(DEFAULT_CAPACITY, DEFAULT_BUDGET_NANOS, System::nanoTime);
    }

    ServerTickQueue(long budgetNanos, LongSupplier clock) {
        this(DEFAULT_CAPACITY, budgetNanos, clock);
    }

    ServerTickQueue(int capacity, long budgetNanos, LongSupplier clock) {
        if (clock == null) throw new NullPointerException("clock");
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
        this.pending = new ArrayBlockingQueue<>(capacity);
        this.budgetNanos = Math.max(0L, budgetNanos);
        this.clock = clock;
    }

    @Override
    public boolean submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        if (pending.offer(task)) {
            return true;
        }
        onRejected();
        return false;
    }

    @Override
    public void addTickTask(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        tickTasks.add(task);
    }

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

    private void onRejected() {
        long total = rejected.incrementAndGet();
        long now = System.nanoTime();
        long last = lastRejectWarnNanos.get();
        if (last != Long.MIN_VALUE && now - last < REJECT_WARN_INTERVAL_NANOS) {
            return;
        }
        if (lastRejectWarnNanos.compareAndSet(last, now)) {
            LOG.warn(
                "TEA request queue is full (capacity {}); rejected {} task(s)",
                Integer.valueOf(capacity),
                Long.valueOf(total));
        }
    }

}
