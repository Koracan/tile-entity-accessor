package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public final class RecipeDef {

    public static final String KIND_VANILLA = "vanilla";
    public static final String KIND_MACHINE = "machine";

    public static final int FULL_CHANCE = 10000;

    public final String id;

    public final String kind;

    public final String mapId;
    public final List<Ingredient> inputs;

    public final List<ItemStackData> outputs;

    public final List<Integer> outputChances;

    public final List<ItemStackData> byproducts;

    public final List<FluidStackData> fluidInputs;

    public final List<FluidStackData> fluidOutputs;

    public final List<Integer> fluidOutputChances;
    public final int durationTicks;

    public final String voltageTier;

    public final int euPerTick;

    public final int amperage;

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
        this(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            byproducts,
            fluidInputs,
            fluidOutputs,
            outputChances,
            fluidOutputChances,
            durationTicks,
            true,
            null,
            0,
            0);
    }

    public static RecipeDef trusted(String id, String kind, String mapId, List<Ingredient> inputs,
        List<ItemStackData> outputs, List<ItemStackData> byproducts, int durationTicks) {
        return trusted(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            byproducts,
            Collections.<FluidStackData>emptyList(),
            Collections.<FluidStackData>emptyList(),
            null,
            null,
            durationTicks);
    }

    public static RecipeDef trusted(String id, String kind, String mapId, List<Ingredient> inputs,
        List<ItemStackData> outputs, List<ItemStackData> byproducts, List<FluidStackData> fluidInputs,
        List<FluidStackData> fluidOutputs, List<Integer> outputChances, List<Integer> fluidOutputChances,
        int durationTicks) {
        return trusted(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            byproducts,
            fluidInputs,
            fluidOutputs,
            outputChances,
            fluidOutputChances,
            durationTicks,
            null,
            0,
            0);
    }

    public static RecipeDef trusted(String id, String kind, String mapId, List<Ingredient> inputs,
        List<ItemStackData> outputs, List<ItemStackData> byproducts, List<FluidStackData> fluidInputs,
        List<FluidStackData> fluidOutputs, List<Integer> outputChances, List<Integer> fluidOutputChances,
        int durationTicks, String voltageTier, int euPerTick, int amperage) {
        return new RecipeDef(
            id,
            kind,
            mapId,
            inputs,
            outputs,
            byproducts,
            fluidInputs,
            fluidOutputs,
            outputChances,
            fluidOutputChances,
            durationTicks,
            false,
            voltageTier,
            euPerTick,
            amperage);
    }

    private RecipeDef(String id, String kind, String mapId, List<Ingredient> inputs, List<ItemStackData> outputs,
        List<ItemStackData> byproducts, List<FluidStackData> fluidInputs, List<FluidStackData> fluidOutputs,
        List<Integer> outputChances, List<Integer> fluidOutputChances, int durationTicks, boolean copyLists,
        String voltageTier, int euPerTick, int amperage) {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("id must not be empty");
        if (kind == null) throw new IllegalArgumentException("kind must not be null");
        this.id = id;
        this.kind = kind;
        this.mapId = mapId;
        this.inputs = copyList(inputs, copyLists, Collections.<Ingredient>emptyList());
        this.outputs = copyList(outputs, copyLists, Collections.<ItemStackData>emptyList());
        this.byproducts = copyList(byproducts, copyLists, Collections.<ItemStackData>emptyList());
        this.fluidInputs = copyList(fluidInputs, copyLists, Collections.<FluidStackData>emptyList());
        this.fluidOutputs = copyList(fluidOutputs, copyLists, Collections.<FluidStackData>emptyList());
        this.outputChances = normalizeChances(outputChances, this.outputs.size());
        this.fluidOutputChances = normalizeChances(fluidOutputChances, this.fluidOutputs.size());
        this.durationTicks = Math.max(0, durationTicks);
        this.voltageTier = voltageTier == null || voltageTier.isEmpty() ? null : voltageTier;
        this.euPerTick = Math.max(0, euPerTick);
        this.amperage = Math.max(0, amperage);
    }

    private static <T> List<T> copyList(List<T> source, boolean copy, List<T> empty) {
        if (source == null) return empty;
        if (!copy) return source;
        return Collections.unmodifiableList(new ArrayList<T>(source));
    }

    private static final List<List<Integer>> FULL_CHANCE_LISTS = buildFullChanceLists();

    private static List<List<Integer>> buildFullChanceLists() {
        List<List<Integer>> lists = new ArrayList<List<Integer>>();
        for (int size = 0; size <= 32; size++) {
            lists.add(Collections.unmodifiableList(Collections.<Integer>nCopies(size, Integer.valueOf(FULL_CHANCE))));
        }
        return lists;
    }

    private static List<Integer> normalizeChances(List<Integer> chances, int size) {
        if (chances == null || chances.isEmpty()) {
            if (size < FULL_CHANCE_LISTS.size()) return FULL_CHANCE_LISTS.get(size);
            return Collections.unmodifiableList(Collections.<Integer>nCopies(size, Integer.valueOf(FULL_CHANCE)));
        }
        boolean allFull = true;
        int limit = Math.min(size, chances.size());
        for (int i = 0; i < limit; i++) {
            Integer chance = chances.get(i);
            if (chance != null && chance.intValue() != FULL_CHANCE) {
                allFull = false;
                break;
            }
        }
        if (allFull) {
            if (size < FULL_CHANCE_LISTS.size()) return FULL_CHANCE_LISTS.get(size);
            return Collections.unmodifiableList(Collections.<Integer>nCopies(size, Integer.valueOf(FULL_CHANCE)));
        }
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

    public int outputChance(int index) {
        if (index < 0 || index >= outputChances.size()) return FULL_CHANCE;
        return outputChances.get(index)
            .intValue();
    }

    public int fluidOutputChance(int index) {
        if (index < 0 || index >= fluidOutputChances.size()) return FULL_CHANCE;
        return fluidOutputChances.get(index)
            .intValue();
    }

    public boolean isMachine() {
        return KIND_MACHINE.equals(kind);
    }

    public boolean uses(ItemStackData target, ItemLookup lookup) {
        if (target == null) return false;
        for (Ingredient ingredient : inputs) {
            if (ingredient == null) continue;
            for (ItemPattern pattern : ingredient.options) {
                if (pattern == null) continue;
                if (pattern.isOre()) {
                    if (pattern.matches(target, lookup)) return true;
                    continue;
                }
                if (!pattern.item.equals(target.item)) continue;
                if (pattern.meta == ItemPattern.WILDCARD_META || target.meta == ItemPattern.WILDCARD_META
                    || pattern.meta == target.meta) return true;
            }
        }
        return false;
    }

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
