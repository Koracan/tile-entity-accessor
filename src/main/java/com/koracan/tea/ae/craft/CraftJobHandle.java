package com.koracan.tea.ae.craft;

/** Seam-side handle for a submitted AE crafting job (link lifecycle plus CPU progress). */
public interface CraftJobHandle {

    void cancel();

    boolean isCancelled();

    boolean isDone();

    /** Latest progress snapshot, or null when the CPU/job is no longer current. */
    CraftProgress progress();
}
