package com.koracan.tea.ae.craft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ItemLookup;

public final class AeCraftViews {

    private AeCraftViews() {}

    public static JsonObject plan(CraftPlanResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.add("resource", stackJson(response.resource, lookup));
        out.addProperty("count", response.count);
        out.addProperty("feasible", response.feasible);
        out.addProperty("bytes", response.bytes);
        if (response.error != null && !response.error.isEmpty()) out.addProperty("error", response.error);
        if (!response.plan.isEmpty()) {
            JsonArray planArray = new JsonArray();
            for (ResourceStack entry : response.plan) {
                JsonElement json = stackJson(entry, lookup);
                if (json != null) planArray.add(json);
            }
            out.add("plan", planArray);
        }
        return out;
    }

    public static JsonObject order(CraftOrderResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.addProperty("jobId", response.jobId);
        if (response.cpu != null) out.add("cpu", cpuRef(response.cpu));
        out.add("resource", stackJson(response.resource, lookup));
        out.addProperty("count", response.count);
        return out;
    }

    public static JsonObject list(CraftListResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray cpus = new JsonArray();
        for (CraftCpuInfo cpu : response.cpus) {
            if (cpu != null) cpus.add(cpu(cpu, lookup));
        }
        out.add("cpus", cpus);
        JsonArray jobs = new JsonArray();
        for (CraftJobView job : response.jobs) {
            if (job != null) jobs.add(job(job, lookup));
        }
        out.add("jobs", jobs);
        return out;
    }

    public static JsonObject cancel(CraftCancelResponse response) {
        JsonObject out = new JsonObject();
        out.addProperty("cancelled", response.cancelled);
        return out;
    }

    public static JsonObject job(CraftJobView view, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.addProperty("jobId", view.jobId);
        out.addProperty("handle", view.handle);
        out.addProperty("state", view.state.wire);
        out.add("resource", stackJson(view.resource, lookup));
        out.addProperty("count", view.count);
        if (view.cpu != null) out.add("cpu", cpuRef(view.cpu));
        out.addProperty("startedTick", view.startedTick);
        if (view.progress != null) {
            JsonObject progress = progress(view.progress, lookup);
            if (progress.entrySet()
                .size() > 0) out.add("progress", progress);
        }
        if (view.error != null && !view.error.isEmpty()) out.addProperty("error", view.error);
        return out;
    }

    public static JsonObject stateEvent(CraftJobView view, ItemLookup lookup) {
        JsonObject data = new JsonObject();
        data.addProperty("jobId", view.jobId);
        data.addProperty("handle", view.handle);
        data.addProperty("state", view.state.wire);
        data.add("resource", stackJson(view.resource, lookup));
        data.addProperty("count", view.count);
        if (view.cpu != null) data.add("cpu", cpuRef(view.cpu));
        if (view.error != null && !view.error.isEmpty()) data.addProperty("error", view.error);
        return data;
    }

    private static JsonObject progress(CraftProgress progress, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        if (progress.usedBytes != null) out.addProperty("usedBytes", progress.usedBytes.longValue());
        if (progress.startCount != null) out.addProperty("startCount", progress.startCount.longValue());
        if (progress.remainingCount != null) out.addProperty("remainingCount", progress.remainingCount.longValue());
        if (progress.finalOutput != null) out.add("finalOutput", stackJson(progress.finalOutput, lookup));
        return out;
    }

    private static JsonObject cpu(CraftCpuInfo info, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.addProperty("id", info.id);
        out.addProperty("name", info.name);
        out.addProperty("busy", info.busy);
        out.addProperty("coProcessors", info.coProcessors);
        out.addProperty("availableBytes", info.availableBytes);
        if (info.usedBytes != null) out.addProperty("usedBytes", info.usedBytes.longValue());
        if (info.startCount != null) out.addProperty("startCount", info.startCount.longValue());
        if (info.remainingCount != null) out.addProperty("remainingCount", info.remainingCount.longValue());
        if (info.finalOutput != null) out.add("finalOutput", stackJson(info.finalOutput, lookup));
        if (info.elapsedTicks != null) out.addProperty("elapsedTicks", info.elapsedTicks.longValue());
        if (info.craftingAllow != null) out.addProperty("craftingAllow", info.craftingAllow);
        return out;
    }

    private static JsonObject cpuRef(CraftCpuInfo cpu) {
        JsonObject out = new JsonObject();
        out.addProperty("id", cpu.id == null ? "" : cpu.id);
        out.addProperty("name", cpu.name == null ? "" : cpu.name);
        return out;
    }

    private static JsonElement stackJson(ResourceStack stack, ItemLookup lookup) {
        if (stack == null) return new JsonPrimitive("");
        return new JsonPrimitive(AeResourceViews.stackToken(stack, lookup));
    }
}
