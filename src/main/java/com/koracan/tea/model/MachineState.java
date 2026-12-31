package com.koracan.tea.model;

import com.google.gson.JsonObject;

public final class MachineState {

    public final boolean formed;

    public final boolean running;

    public final boolean active;
    public final int progress;
    public final int maxProgress;

    public final String error;

    public final String reason;

    public final JsonObject extra;

    public MachineState(boolean formed, boolean running, boolean active, int progress, int maxProgress, String error,
        String reason, JsonObject extra) {
        this.formed = formed;
        this.running = running;
        this.active = active;
        this.progress = progress;
        this.maxProgress = maxProgress;
        this.error = error == null ? "" : error;
        this.reason = reason == null ? "" : reason;
        this.extra = extra == null ? new JsonObject() : extra;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("formed", formed);
        o.addProperty("running", running);
        o.addProperty("active", active);
        o.addProperty("progress", progress);
        o.addProperty("maxProgress", maxProgress);
        if (!error.isEmpty()) o.addProperty("error", error);
        if (!reason.isEmpty()) o.addProperty("reason", reason);
        if (extra != null && extra.entrySet()
            .size() > 0) o.add("extra", extra);
        return o;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MachineState)) return false;
        MachineState m = (MachineState) o;
        return formed == m.formed && running == m.running
            && active == m.active
            && progress == m.progress
            && maxProgress == m.maxProgress
            && error.equals(m.error)
            && reason.equals(m.reason)
            && extra.equals(m.extra);
    }

    @Override
    public int hashCode() {
        int h = formed ? 1 : 0;
        h = 31 * h + (running ? 1 : 0);
        h = 31 * h + (active ? 1 : 0);
        h = 31 * h + progress;
        h = 31 * h + maxProgress;
        h = 31 * h + error.hashCode();
        h = 31 * h + reason.hashCode();
        h = 31 * h + extra.hashCode();
        return h;
    }
}
