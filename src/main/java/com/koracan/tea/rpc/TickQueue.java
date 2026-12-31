package com.koracan.tea.rpc;

public interface TickQueue {

    boolean submit(Runnable task);

    void addTickTask(Runnable task);
}
