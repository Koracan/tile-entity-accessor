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
    /** Raw chance value representing 100% (GT uses 1/10000 units). */
    public static final int FULL_CHANCE = 10000;

    public final String id;
    /** {@link #KIND_VANILLA} or {@link #KIND_MACHINE}. */
    public final String kind;
    /** GT recipe map id for machine recipes, null for vanilla. */
    public final String mapId;
    public final List<Ingredient> inputs;
    /** Output prototypes with per-craft counts. */
    public final List<ItemStackData> outputs;
    /** Raw output chances in 1/10000, same order as {@link #outputs}; 10000 means guaranteed. */
    public final List<Integer> outputChances;
    /** Guaranteed extra items returned per craft (for example container items such as empty buckets). */
    public final List<ItemStackData> byproducts;
    /** Fluid inputs in mB; empty for vanilla recipes. */
    public final List<FluidStackData> fluidInputs;
    /** Fluid outputs in mB; empty for vanilla recipes. */
    public final List<FluidStackData> fluidOutputs;
    /** Raw fluid output chances in 1/10000, same order as {@link #fluidOutputs}; 10000 means guaranteed. */
    public final List<Integer> fluidOutputChances;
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
        this(id, kind, mapId, inputs, outputs, byproducts, fluidInputs, fluidOutputs, null, null, durationTicks);
    }

    public RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        List<ItemStackData> byproducts, List<FluidStackData> fluidInputs, List<FluidStackData> fluidOutputs,
        List<Integer> outputChances, List<Integer> fluidOutputChances, int durationTicks) {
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
        this.outputChances = normalizeChances(outputChances, this.outputs.size());
        this.fluidOutputChances = normalizeChances(fluidOutputChances, this.fluidOutputs.size());
        this.durationTicks = Math.max(0, durationTicks);
    }

    private static List<Integer> normalizeChances(List<Integer> chances, int size) {
        List<Integer> normalized = new ArrayList<Integer>(size);
        for (int i = 0; i < size; i++) {
            int chance = FULL_CHANCE;
            if (chances != null && i < chances.size() && chances.get(i) != null) {
                chance = chances.get(i)
                    .intValue();
                if (chance < 0) chance = 0;
                else if (chance > FULL_CHANCE) chance = FULL_CHANCE;
            }
            normalized.add(Integer.valueOf(chance));
        }
        return Collections.unmodifiableList(normalized);
    }

    /** Raw chance in 1/10000 for the output at {@code index}; 10000 when unset. */
    public int outputChance(int index) {
        if (index < 0 || index >= outputChances.size()) return FULL_CHANCE;
        return outputChances.get(index)
            .intValue();
    }

    /** Raw chance in 1/10000 for the fluid output at {@code index}; 10000 when unset. */
    public int fluidOutputChance(int index) {
        if (index < 0 || index >= fluidOutputChances.size()) return FULL_CHANCE;
        return fluidOutputChances.get(index)
            .intValue();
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
                if (pattern == null) continue;
                if (pattern.isOre()) {
                    if (pattern.matches(target)) return true;
                    continue;
                }
                if (!pattern.item.equals(target.item)) continue;
                if (pattern.meta == ItemPattern.WILDCARD_META || target.meta == ItemPattern.WILDCARD_META
                    || pattern.meta == target.meta) return true;
            }
        }
        return false;
    }

    /** True when any input accepts the given ore dictionary name. */
    public boolean usesOre(String oreName) {
        if (oreName == null || oreName.isEmpty()) return false;
        for (Ingredient ingredient : inputs) {
            if (ingredient == null) continue;
            for (ItemPattern pattern : ingredient.options) {
                if (pattern != null && pattern.isOre() && oreName.equalsIgnoreCase(pattern.ore)) return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return id + " (" + kind + (mapId == null ? "" : ", " + mapId) + ")";
    }
}
