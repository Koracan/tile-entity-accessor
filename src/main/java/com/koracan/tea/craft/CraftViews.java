package com.koracan.tea.craft;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.CompactStacks;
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
        ItemLookup resolved = lookup == null ? ItemLookup.empty() : lookup;
        CompactStacks.Names names = new CompactStacks.Names();
        JsonObject o = new JsonObject();
        if (plan.target == null) {
            o.addProperty("item", "");
        } else {
            names.addItem(plan.target, CompactStacks.itemDisplayName(plan.target, resolved));
            o.addProperty("item", CompactStacks.itemToken(plan.target, plan.target.count));
        }
        o.addProperty("count", plan.count);
        o.addProperty("feasible", plan.feasible);
        JsonArray stepsJson = new JsonArray();
        for (CraftStep step : plan.steps) {
            JsonArray s = new JsonArray();
            s.add(new JsonPrimitive(step.recipe.id));
            s.add(new JsonPrimitive(Integer.valueOf(step.crafts)));
            s.add(stackTokens(step.consumes, resolved, names));
            s.add(stackTokens(step.produces, resolved, names));
            if (step.recipe.durationTicks != 0) {
                s.add(new JsonPrimitive(Integer.valueOf(step.recipe.durationTicks)));
            }
            stepsJson.add(s);
        }
        o.add("steps", stepsJson);
        if (!plan.missing.isEmpty()) o.add("missing", missingList(plan.missing, resolved, names));
        names.addTo(o);
        return o;
    }

    static JsonArray missingList(List<MissingItem> missing, ItemLookup lookup, CompactStacks.Names names) {
        ItemLookup resolved = lookup == null ? ItemLookup.empty() : lookup;
        JsonArray arr = new JsonArray();
        if (missing != null) {
            for (MissingItem item : missing) arr.add(missing(item, resolved, names));
        }
        return arr;
    }

    static JsonArray missing(MissingItem missing, ItemLookup lookup, CompactStacks.Names names) {
        ItemLookup resolved = lookup == null ? ItemLookup.empty() : lookup;
        JsonArray arr = new JsonArray();
        if (missing == null) return arr;
        if (missing.ore != null) {
            arr.add(new JsonPrimitive("#" + missing.ore));
            arr.add(new JsonPrimitive(Integer.valueOf(missing.count)));
            return arr;
        }
        ItemStackData stack = missing.item;
        if (names != null && stack != null) {
            names.addItem(stack, CompactStacks.itemDisplayName(stack, resolved));
        }
        arr.add(new JsonPrimitive(stack == null ? "" : CompactStacks.itemToken(stack, 1)));
        arr.add(new JsonPrimitive(Integer.valueOf(missing.count)));
        return arr;
    }

    private static JsonArray stackTokens(List<ItemStackData> stacks, ItemLookup lookup, CompactStacks.Names names) {
        JsonArray arr = new JsonArray();
        if (stacks != null) {
            for (ItemStackData stack : stacks) {
                if (stack == null) continue;
                if (names != null) names.addItem(stack, CompactStacks.itemDisplayName(stack, lookup));
                arr.add(new JsonPrimitive(CompactStacks.itemToken(stack, stack.count)));
            }
        }
        return arr;
    }

    static JsonArray recipe(RecipeDef recipe, boolean favorite, boolean includeFavorite, ItemLookup lookup,
        CompactStacks.Names names) {
        ItemLookup resolved = lookup == null ? ItemLookup.empty() : lookup;
        JsonArray view = new JsonArray();
        view.add(new JsonPrimitive(recipe.id));
        JsonArray inputs = new JsonArray();
        for (Ingredient ingredient : recipe.inputs) {
            inputs.add(ingredient(ingredient, resolved, names));
        }
        view.add(inputs);
        JsonArray outputs = new JsonArray();
        for (int i = 0; i < recipe.outputs.size(); i++) {
            ItemStackData output = recipe.outputs.get(i);
            if (output == null) continue;
            if (names != null) names.addItem(output, CompactStacks.itemDisplayName(output, resolved));
            String token = CompactStacks.itemToken(output, output.count);
            token = CompactStacks.appendChance(token, recipe.outputChance(i), RecipeDef.FULL_CHANCE);
            outputs.add(new JsonPrimitive(token));
        }
        view.add(outputs);
        JsonObject meta = new JsonObject();
        if (recipe.durationTicks != 0) meta.addProperty("d", recipe.durationTicks);
        if (recipe.voltageTier != null) meta.addProperty("tier", recipe.voltageTier);
        if (recipe.euPerTick > 0) meta.addProperty("eu", recipe.euPerTick);
        if (recipe.amperage > 0) meta.addProperty("amp", recipe.amperage);
        if (!recipe.fluidInputs.isEmpty()) {
            JsonArray fluids = new JsonArray();
            for (FluidStackData fluid : recipe.fluidInputs) {
                if (fluid == null) continue;
                if (names != null) names.addFluid(fluid, CompactStacks.fluidDisplayName(fluid));
                fluids.add(new JsonPrimitive(CompactStacks.fluidToken(fluid, fluid.amount)));
            }
            if (fluids.size() > 0) meta.add("fi", fluids);
        }
        if (!recipe.byproducts.isEmpty()) {
            JsonArray byproducts = new JsonArray();
            for (ItemStackData byproduct : recipe.byproducts) {
                if (byproduct == null) continue;
                if (names != null) names.addItem(byproduct, CompactStacks.itemDisplayName(byproduct, resolved));
                byproducts.add(new JsonPrimitive(CompactStacks.itemToken(byproduct, byproduct.count)));
            }
            if (byproducts.size() > 0) meta.add("by", byproducts);
        }
        if (!recipe.fluidOutputs.isEmpty()) {
            JsonArray fluids = new JsonArray();
            for (int i = 0; i < recipe.fluidOutputs.size(); i++) {
                FluidStackData fluid = recipe.fluidOutputs.get(i);
                if (fluid == null) continue;
                if (names != null) names.addFluid(fluid, CompactStacks.fluidDisplayName(fluid));
                String token = CompactStacks.fluidToken(fluid, fluid.amount);
                token = CompactStacks.appendChance(token, recipe.fluidOutputChance(i), RecipeDef.FULL_CHANCE);
                fluids.add(new JsonPrimitive(token));
            }
            if (fluids.size() > 0) meta.add("fo", fluids);
        }
        if (includeFavorite && favorite) meta.addProperty("fav", true);
        if (!meta.entrySet()
            .isEmpty()) view.add(meta);
        return view;
    }

    private static JsonElement ingredient(Ingredient ingredient, ItemLookup lookup, CompactStacks.Names names) {
        if (ingredient.count == 1 && ingredient.consumed && ingredient.options.size() == 1) {
            return new JsonPrimitive(optionToken(ingredient.options.get(0), lookup, names));
        }
        JsonArray compact = new JsonArray();
        compact.add(new JsonPrimitive(Integer.valueOf(ingredient.count)));
        if (ingredient.options.size() == 1) {
            compact.add(new JsonPrimitive(optionToken(ingredient.options.get(0), lookup, names)));
        } else {
            JsonArray options = new JsonArray();
            for (ItemPattern pattern : ingredient.options) {
                options.add(new JsonPrimitive(optionToken(pattern, lookup, names)));
            }
            compact.add(options);
        }
        if (!ingredient.consumed) compact.add(new JsonPrimitive(Integer.valueOf(0)));
        return compact;
    }

    private static String optionToken(ItemPattern pattern, ItemLookup lookup, CompactStacks.Names names) {
        if (pattern.isOre()) return "#" + pattern.ore;
        String display = lookup == null ? "" : lookup.displayName(pattern.item, pattern.meta);
        ItemStackData stack = new ItemStackData(pattern.item, pattern.meta, 1, display, null, "");
        if (names != null) names.addItem(stack, CompactStacks.itemDisplayName(stack, lookup));
        return CompactStacks.itemToken(stack, 1);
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
