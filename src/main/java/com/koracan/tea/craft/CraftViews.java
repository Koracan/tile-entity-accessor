package com.koracan.tea.craft;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

final class CraftViews {

    private CraftViews() {}

    static JsonArray stacks(List<ItemStackData> stacks, ItemLookup lookup) {
        JsonArray arr = new JsonArray();
        if (stacks != null) {
            for (ItemStackData stack : stacks) arr.add(stack.toJson(false, lookup));
        }
        return arr;
    }

    static JsonObject plan(CraftPlan plan, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.add("item", plan.target == null ? null : plan.target.toJson(false, lookup));
        o.addProperty("count", plan.count);
        o.addProperty("feasible", plan.feasible);
        JsonArray stepsJson = new JsonArray();
        for (CraftStep step : plan.steps) {
            JsonObject s = new JsonObject();
            s.addProperty("recipe", step.recipe.id);
            s.addProperty("kind", step.recipe.kind);
            if (step.recipe.mapId != null) s.addProperty("mapId", step.recipe.mapId);
            s.addProperty("crafts", step.crafts);
            s.addProperty("durationTicks", step.recipe.durationTicks);
            s.add("consumes", stacks(step.consumes, lookup));
            s.add("produces", stacks(step.produces, lookup));
            stepsJson.add(s);
        }
        o.add("steps", stepsJson);
        JsonArray missingJson = new JsonArray();
        for (MissingItem m : plan.missing) missingJson.add(missing(m, lookup));
        o.add("missing", missingJson);
        return o;
    }

    static JsonObject missing(MissingItem missing, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        if (missing.ore != null) o.addProperty("ore", missing.ore);
        else o.add("item", missing.item.toJson(false, lookup));
        o.addProperty("count", missing.count);
        return o;
    }

    static JsonObject recipe(RecipeDef recipe, boolean favorite, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("id", recipe.id);
        o.addProperty("kind", recipe.kind);
        if (recipe.mapId != null) o.addProperty("mapId", recipe.mapId);
        o.addProperty("durationTicks", recipe.durationTicks);
        if (recipe.voltageTier != null) o.addProperty("voltageTier", recipe.voltageTier);
        if (recipe.euPerTick > 0) o.addProperty("euPerTick", recipe.euPerTick);
        if (recipe.amperage > 0) o.addProperty("amperage", recipe.amperage);
        JsonArray inputs = new JsonArray();
        for (Ingredient ingredient : recipe.inputs) {
            JsonObject ing = new JsonObject();
            ing.addProperty("count", ingredient.count);
            if (!ingredient.consumed) ing.addProperty("consumed", false);
            JsonArray options = new JsonArray();
            for (ItemPattern pattern : ingredient.options) {
                JsonObject option = new JsonObject();
                if (pattern.isOre()) {
                    option.addProperty("ore", pattern.ore);
                } else {
                    option.addProperty("item", pattern.item.externalId());
                    option.addProperty("meta", pattern.meta);
                    String displayZh = lookup.displayZh(pattern.item, pattern.meta, false);
                    if (!displayZh.isEmpty()) option.addProperty("displayZh", displayZh);
                }
                options.add(option);
            }
            ing.add("options", options);
            inputs.add(ing);
        }
        o.add("inputs", inputs);
        if (!recipe.fluidInputs.isEmpty()) {
            JsonArray fluidInputs = new JsonArray();
            for (FluidStackData fluid : recipe.fluidInputs) fluidInputs.add(fluid.toJson());
            o.add("fluidInputs", fluidInputs);
        }
        JsonArray outputs = new JsonArray();
        for (int i = 0; i < recipe.outputs.size(); i++) {
            JsonObject output = recipe.outputs.get(i)
                .toJson(false, lookup);
            addChance(output, recipe.outputChance(i));
            outputs.add(output);
        }
        o.add("outputs", outputs);
        if (!recipe.byproducts.isEmpty()) o.add("byproducts", stacks(recipe.byproducts, lookup));
        if (!recipe.fluidOutputs.isEmpty()) {
            JsonArray fluidOutputs = new JsonArray();
            for (int i = 0; i < recipe.fluidOutputs.size(); i++) {
                FluidStackData fluid = recipe.fluidOutputs.get(i);
                JsonObject output = fluid.toJson();
                addChance(output, recipe.fluidOutputChance(i));
                fluidOutputs.add(output);
            }
            o.add("fluidOutputs", fluidOutputs);
        }
        o.addProperty("favorite", favorite);
        return o;
    }

    private static void addChance(JsonObject output, int rawChance) {
        if (rawChance >= RecipeDef.FULL_CHANCE) return;
        output.addProperty("chance", rawChance / (double) RecipeDef.FULL_CHANCE);
    }

    static JsonObject jobStatus(CraftResults.JobStatus status, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("jobId", status.jobId);
        o.addProperty("state", status.state);
        o.addProperty("item", status.item);
        o.addProperty("count", status.count);
        JsonObject progress = new JsonObject();
        progress.addProperty("stepsDone", status.stepsDone);
        progress.addProperty("stepsTotal", status.stepsTotal);
        if (status.currentStep != null) progress.addProperty("currentStep", status.currentStep);
        o.add("progress", progress);
        if (status.resultReady) {
            JsonObject result = new JsonObject();
            result.add("delivered", stacks(status.delivered, lookup));
            result.add("produced", stacks(status.produced, lookup));
            result.add("leftoverDropped", stacks(status.dropped, lookup));
            o.add("result", result);
        }
        if (!status.error.isEmpty()) o.addProperty("error", status.error);
        return o;
    }

    static JsonObject jobList(CraftResults.JobList list, ItemLookup lookup) {
        JsonArray jobs = new JsonArray();
        for (CraftResults.JobStatus status : list.jobs) jobs.add(jobStatus(status, lookup));
        JsonObject out = new JsonObject();
        out.add("jobs", jobs);
        if (list.activeJobId != null) out.addProperty("activeJobId", list.activeJobId);
        return out;
    }

    static JsonObject toolRedemption(ToolRedemptionService.Result result, ItemLookup lookup) {
        ToolRedemption.Redemption redemption = result.redemption;
        JsonObject out = new JsonObject();
        out.addProperty("dryRun", result.dryRun);
        out.add("tool", redemption.tool.toJson(false, lookup));
        out.addProperty("toolType", redemption.type.name());
        out.addProperty("maxDurability", redemption.maxDurability);
        out.addProperty("damage", redemption.damage);
        out.addProperty("remainingDurability", redemption.remainingDurability);
        out.addProperty("durabilityPerUse", redemption.durabilityPerUse);
        out.addProperty("uses", redemption.uses);
        out.addProperty("unusedDurability", redemption.unusedDurability);
        out.add("redeemed", redemption.redeemed.toJson(false, lookup));
        JsonObject source = new JsonObject();
        source.addProperty("handle", result.sourceHandle);
        source.addProperty("owner", result.sourceSlot.ownerHandle());
        source.addProperty("slot", result.sourceSlot.index());
        out.add("source", source);
        out.addProperty("destination", result.destinationHandle);
        out.addProperty("toCapacityLeft", result.toCapacityLeft);
        return out;
    }
}
