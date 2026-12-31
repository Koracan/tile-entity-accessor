package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AeLevelEmitterUpdate {

    public final boolean hasThreshold;
    public final Long threshold;
    public final boolean hasSlots;
    public final List<SlotUpdate> slots;

    public static final class SlotUpdate {

        public final int index;
        public final Long threshold;
        public final Boolean active;
        public final Boolean inverted;

        public SlotUpdate(int index, Long threshold, Boolean active, Boolean inverted) {
            this.index = index;
            this.threshold = threshold;
            this.active = active;
            this.inverted = inverted;
        }
    }

    public AeLevelEmitterUpdate(boolean hasThreshold, Long threshold, boolean hasSlots, List<SlotUpdate> slots) {
        this.hasThreshold = hasThreshold;
        this.threshold = threshold;
        this.hasSlots = hasSlots;
        this.slots = slots == null ? Collections.<SlotUpdate>emptyList()
            : Collections.unmodifiableList(new ArrayList<SlotUpdate>(slots));
    }
}
