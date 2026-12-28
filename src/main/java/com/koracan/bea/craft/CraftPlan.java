package com.koracan.bea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.bea.model.ItemStackData;

/** Result of planning a craft. */
public final class CraftPlan {

    public final boolean feasible;
    /** Ordered steps, dependencies before consumers. Empty when infeasible. */
    public final List<CraftStep> steps;
    /** Missing leaf items when infeasible. Empty when feasible. */
    public final List<MissingItem> missing;
    /** Target prototype with the requested count. */
    public final ItemStackData target;
    public final int count;
    /**
     * Existing target stock consumed at the root requirement (not produced by a step). Execution withdraws these
     * items from stock into the job buffer so they can be delivered like crafted outputs.
     */
    public final List<ItemStackData> initialStock;

    public CraftPlan(boolean feasible, List<CraftStep> steps, List<MissingItem> missing, ItemStackData target,
        int count, List<ItemStackData> initialStock) {
        this.feasible = feasible;
        this.steps = steps == null ? Collections.<CraftStep>emptyList()
            : Collections.unmodifiableList(new ArrayList<CraftStep>(steps));
        this.missing = missing == null ? Collections.<MissingItem>emptyList()
            : Collections.unmodifiableList(new ArrayList<MissingItem>(missing));
        this.target = target;
        this.count = count;
        this.initialStock = initialStock == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(initialStock));
    }

    /** JSON shape used by {@code craft.plan}. */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.add("item", target == null ? null : target.toJson(false));
        o.addProperty("count", count);
        o.addProperty("feasible", feasible);
        JsonArray stepsJson = new JsonArray();
        for (CraftStep step : steps) {
            JsonObject s = new JsonObject();
            s.addProperty("recipe", step.recipe.id);
            s.addProperty("kind", step.recipe.kind);
            if (step.recipe.mapId != null) s.addProperty("mapId", step.recipe.mapId);
            s.addProperty("crafts", step.crafts);
            s.addProperty("durationTicks", step.recipe.durationTicks);
            s.add("consumes", stacksToJson(step.consumes));
            s.add("produces", stacksToJson(step.produces));
            stepsJson.add(s);
        }
        o.add("steps", stepsJson);
        JsonArray missingJson = new JsonArray();
        for (MissingItem m : missing) missingJson.add(m.toJson());
        o.add("missing", missingJson);
        return o;
    }

    public static JsonArray stacksToJson(List<ItemStackData> stacks) {
        JsonArray arr = new JsonArray();
        for (ItemStackData s : stacks) arr.add(s.toJson(false));
        return arr;
    }
}
