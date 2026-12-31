package com.koracan.tea.ae.craft;

public interface CraftJobHandle {

    void cancel();

    boolean isCancelled();

    boolean isDone();

    CraftProgress progress();
}
