package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Validated level emitter update patch. Basic patches set a threshold; advanced patches edit slots. */
public final class AeLevelEmitterPatch {

    public final boolean advanced;
    public final Long threshold;
    public final List<Slot> slots;

    public static final class Slot {

        public final int index;
        public final Long threshold;
        public final Boolean active;
        public final Boolean inverted;

        public Slot(int index, Long threshold, Boolean active, Boolean inverted) {
            this.index = index;
            this.threshold = threshold;
            this.active = active;
            this.inverted = inverted;
        }

        public boolean hasChanges() {
            return threshold != null || active != null || inverted != null;
        }
    }

    private AeLevelEmitterPatch(boolean advanced, Long threshold, List<Slot> slots) {
        this.advanced = advanced;
        this.threshold = threshold;
        this.slots = slots == null ? Collections.<Slot>emptyList()
            : Collections.unmodifiableList(new ArrayList<Slot>(slots));
    }

    public static AeLevelEmitterPatch basic(Long threshold) {
        return new AeLevelEmitterPatch(false, threshold, null);
    }

    public static AeLevelEmitterPatch advancedSlots(List<Slot> slots) {
        return new AeLevelEmitterPatch(true, null, slots);
    }

    public boolean hasChanges() {
        if (!advanced) return threshold != null;
        for (Slot slot : slots) {
            if (slot != null && slot.hasChanges()) return true;
        }
        return false;
    }
}
