package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Immutable view of a basic or advanced level emitter's threshold state. */
public final class AeLevelEmitterView {

    public final boolean advanced;
    public final long threshold;
    public final long stored;
    public final List<Slot> slots;

    public static final class Slot {

        public final int index;
        public final long threshold;
        public final boolean active;
        public final boolean inverted;
        public final long stored;

        public Slot(int index, long threshold, boolean active, boolean inverted, long stored) {
            this.index = index;
            this.threshold = threshold;
            this.active = active;
            this.inverted = inverted;
            this.stored = stored;
        }
    }

    private AeLevelEmitterView(boolean advanced, long threshold, long stored, List<Slot> slots) {
        this.advanced = advanced;
        this.threshold = threshold;
        this.stored = stored;
        this.slots = slots == null ? Collections.<Slot>emptyList()
            : Collections.unmodifiableList(new ArrayList<Slot>(slots));
    }

    public static AeLevelEmitterView basic(long threshold, long stored) {
        return new AeLevelEmitterView(false, threshold, stored, null);
    }

    public static AeLevelEmitterView advancedSlots(List<Slot> slots) {
        return new AeLevelEmitterView(true, 0L, 0L, slots);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        if (!advanced) {
            o.addProperty("threshold", threshold);
            o.addProperty("stored", stored);
            return o;
        }
        JsonArray array = new JsonArray();
        for (Slot slot : slots) {
            if (slot == null) continue;
            JsonObject s = new JsonObject();
            s.addProperty("index", slot.index);
            s.addProperty("threshold", slot.threshold);
            s.addProperty("active", slot.active);
            s.addProperty("inverted", slot.inverted);
            s.addProperty("stored", slot.stored);
            array.add(s);
        }
        o.add("slots", array);
        return o;
    }
}
