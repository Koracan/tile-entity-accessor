package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.FluidStackData;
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
    /** Guaranteed extra items returned per craft (for example container items such as empty buckets). */
    public final List<ItemStackData> byproducts;
    /** Fluid inputs in mB; empty for vanilla recipes. */
    public final List<FluidStackData> fluidInputs;
    /** Fluid outputs in mB; empty for vanilla recipes. */
    public final List<FluidStackData> fluidOutputs;
    public final int durationTicks;

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        int durationTicks) {
        this(id, kind, mapId, inputs, outputs, Collections.<ItemStackData>emptyList(), durationTicks);
    }

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        List<ItemStackData> byproducts, int durationTicks) {
        this(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            byproducts,
            Collections.<FluidStackData>emptyList(),
            Collections.<FluidStackData>emptyList(),
            durationTicks);
    }

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        List<FluidStackData> fluidInputs, List<FluidStackData> fluidOutputs, int durationTicks) {
        this(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            Collections.<ItemStackData>emptyList(),
            fluidInputs,
            fluidOutputs,
            durationTicks);
    }

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        List<ItemStackData> byproducts, List<FluidStackData> fluidInputs, List<FluidStackData> fluidOutputs,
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
        this.byproducts = byproducts == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(byproducts));
        this.fluidInputs = fluidInputs == null ? Collections.<FluidStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<FluidStackData>(fluidInputs));
        this.fluidOutputs = fluidOutputs == null ? Collections.<FluidStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<FluidStackData>(fluidOutputs));
        this.durationTicks = Math.max(0, durationTicks);
    }

    public boolean isMachine() {
        return KIND_MACHINE.equals(kind);
    }

    /** True when any item input option matches the target item identity (meta -1 is a wildcard on either side). */
    public boolean uses(ItemStackData target) {
        if (target == null) return false;
        for (Ingredient ingredient : inputs) {
            if (ingredient == null) continue;
            for (ItemPattern pattern : ingredient.options) {
                if (pattern == null || !pattern.item.equals(target.item)) continue;
                if (pattern.meta == ItemPattern.WILDCARD_META || target.meta == ItemPattern.WILDCARD_META
                    || pattern.meta == target.meta) return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return id + " (" + kind + (mapId == null ? "" : ", " + mapId) + ")";
    }
}
