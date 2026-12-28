package com.koracan.bea.rpc;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/** Manual tick queue for unit tests: submitted work only runs when runTick() is called explicitly. */
final class FakeTickQueue implements TickQueue {

    private final Queue<Runnable> pending = new ConcurrentLinkedQueue<>();
    private final List<Runnable> tickTasks = new CopyOnWriteArrayList<>();
    private final Object monitor = new Object();

    @Override
    public void submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        pending.add(task);
        synchronized (monitor) {
            monitor.notifyAll();
        }
    }

    @Override
    public void addTickTask(Runnable task) {
        tickTasks.add(task);
    }

    /** Runs one simulated server tick and returns the number of runnables executed. */
    int runTick() {
        int ran = 0;
        int drainCount = pending.size();
        for (int i = 0; i < drainCount; i++) {
            Runnable task = pending.poll();
            if (task == null) {
                break;
            }
            task.run();
            ran++;
        }
        List<Runnable> tasks = new ArrayList<>(tickTasks);
        for (Runnable task : tasks) {
            task.run();
            ran++;
        }
        return ran;
    }

    int pendingCount() {
        return pending.size();
    }

    /** Waits until at least {@code count} tasks are queued (or timeout). */
    boolean awaitPendingAtLeast(int count, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (monitor) {
            while (pending.size() < count) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    return false;
                }
                monitor.wait(remaining);
            }
            return true;
        }
    }
}
