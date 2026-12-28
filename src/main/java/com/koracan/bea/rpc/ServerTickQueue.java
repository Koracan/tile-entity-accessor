package com.koracan.bea.rpc;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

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

    private static final Logger LOG = LogManager.getLogger("bea");

    private final ConcurrentLinkedQueue<Runnable> pending = new ConcurrentLinkedQueue<>();
    private final CopyOnWriteArrayList<Runnable> tickTasks = new CopyOnWriteArrayList<>();
    private final Object attachLock = new Object();
    private final AtomicBoolean attached = new AtomicBoolean(false);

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
            LOG.info("BEA tick queue attached to server tick event");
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
                LOG.debug("Failed to unregister BEA tick listener", e);
            }
            LOG.info("BEA tick queue detached from server tick event");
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
        int drainCount = pending.size();
        for (int i = 0; i < drainCount; i++) {
            Runnable task = pending.poll();
            if (task == null) {
                break;
            }
            runSafely(task);
        }
        for (Runnable tickTask : tickTasks) {
            runSafely(tickTask);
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
            LOG.error("BEA tick task failed", t);
        }
    }

}
