package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemStackData;

/** A crafting or machine recipe description, independent of Minecraft. */
public final class RecipeDef {

    public static final String KIND_VANILLA = "vanilla";
    public static final String KIND_MACHINE = "machine";

    public final String id;
    /** {@link #KIND_VANILLA} or {@link #KIND_MACHINE}. */
    public final String kind;
    /** GT recipe map id for machine recipes, null for vanilla. */
    public final String mapId;
    public final List<Ingredient> inputs;
    /** Output prototypes with per-craft counts. */
    public final List<ItemStackData> outputs;
    public final int durationTicks;

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        int durationTicks) {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("id must not be empty");
        if (kind == null) throw new IllegalArgumentException("kind must not be null");
        this.id = id;
        this.kind = kind;
        this.mapId = mapId;
        this.inputs = inputs == null ? Collections.<Ingredient>emptyList()
            : Collections.unmodifiableList(new ArrayList<Ingredient>(inputs));
        this.outputs = outputs == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(outputs));
        this.durationTicks = Math.max(0, durationTicks);
    }

    public boolean isMachine() {
        return KIND_MACHINE.equals(kind);
    }

    @Override
    public String toString() {
        return id + " (" + kind + (mapId == null ? "" : ", " + mapId) + ")";
    }
}
