package com.koracan.tea.rpc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;

final class FakeTickQueue implements TickQueue {

    private final ArrayBlockingQueue<Runnable> pending;
    private final List<Runnable> tickTasks = new CopyOnWriteArrayList<>();
    private final Object monitor = new Object();

    FakeTickQueue() {
        this(ServerTickQueue.DEFAULT_CAPACITY);
    }

    FakeTickQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.pending = new ArrayBlockingQueue<>(capacity);
    }

    @Override
    public boolean submit(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        if (!pending.offer(task)) {
            return false;
        }
        synchronized (monitor) {
            monitor.notifyAll();
        }
        return true;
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
