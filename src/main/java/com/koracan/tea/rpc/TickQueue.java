package com.koracan.tea.rpc;

/** Executes submitted tasks on the server tick thread and runs registered per-tick tasks. */
public interface TickQueue {

    /** Submit a task from any thread; it runs on the tick thread on the next tick. */
    void submit(Runnable task);

    /** Register a task executed once every server tick on the tick thread. */
    void addTickTask(Runnable task);
}
