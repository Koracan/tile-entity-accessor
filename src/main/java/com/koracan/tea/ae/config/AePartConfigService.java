package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.ae.AeJson;
import com.koracan.tea.ae.AeTopologyNode;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.Pos;

/** Pure JSON-facing list/get/update logic for AE part configuration, driven through {@link AePartConfigAccess}. */
public final class AePartConfigService {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final AePartConfigAccess access;

    public AePartConfigService(AePartConfigAccess access) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
    }

    public JsonObject list(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        Box box = parseBox(JsonParams.optionalObject(p, "box", "box"));
        int limit = parseLimit(JsonParams.optionalInt(p, "limit", "limit"));
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : parseCursor(cursor);

        List<AePartSummary> all = access.listParts(handle);
        List<AePartSummary> matched = new ArrayList<AePartSummary>();
        if (all != null) {
            for (AePartSummary summary : all) {
                if (summary == null || summary.capabilities == null || !summary.capabilities.any()) continue;
                if (box != null && !box.contains(summary.identity.pos)) continue;
                matched.add(summary);
            }
        }
        Collections.sort(matched, PART_ORDER);

        int count = matched.size();
        int start = Math.min(offset, count);
        int end = (int) Math.min((long) count, (long) start + (long) limit);
        JsonArray parts = new JsonArray();
        for (int i = start; i < end; i++) {
            parts.add(summaryJson(matched.get(i)));
        }
        JsonObject out = new JsonObject();
        out.add("parts", parts);
        if (end < count) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    public JsonObject get(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String node = JsonParams.requireNonEmptyString(p, "node", "node");
        return snapshotJson(access.readPart(node));
    }

    public JsonObject update(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String node = JsonParams.requireNonEmptyString(p, "node", "node");
        AePartSnapshot current = access.readPart(node);
        AePartConfigPatch patch = AePartPatchParser.parse(p, current);
        if (patch.hasChanges()) {
            access.applyPatch(patch);
        }
        return snapshotJson(access.readPart(node));
    }

    private static JsonObject summaryJson(AePartSummary summary) {
        AePartIdentity identity = summary.identity;
        JsonObject o = new JsonObject();
        o.addProperty("node", identity.handle);
        o.add("pos", AeJson.pos(identity.pos));
        String sideName = AeTopologyNode.sideName(identity.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", identity.type);
        o.addProperty("name", identity.name);
        o.add("capabilities", summary.capabilities.toJson());
        return o;
    }

    static JsonObject snapshotJson(AePartSnapshot snapshot) {
        AePartIdentity identity = snapshot.identity;
        JsonObject out = new JsonObject();
        JsonObject node = new JsonObject();
        node.addProperty("handle", identity.handle);
        node.add("pos", AeJson.pos(identity.pos));
        String sideName = AeTopologyNode.sideName(identity.side);
        if (sideName != null) node.addProperty("side", sideName);
        node.addProperty("type", identity.type);
        node.addProperty("name", identity.name);
        node.addProperty("network", identity.network);
        out.add("node", node);
        out.add("capabilities", snapshot.capabilities.toJson());

        if (snapshot.capabilities.settings) {
            JsonObject settings = new JsonObject();
            if (snapshot.settings != null) {
                for (Map.Entry<String, String> entry : snapshot.settings.entrySet()) {
                    settings.addProperty(entry.getKey(), entry.getValue());
                }
            }
            out.add("settings", settings);
            JsonObject options = new JsonObject();
            if (snapshot.settingOptions != null) {
                for (Map.Entry<String, List<String>> entry : snapshot.settingOptions.entrySet()) {
                    JsonArray values = new JsonArray();
                    if (entry.getValue() != null) {
                        for (String value : entry.getValue()) {
                            if (value != null) values.add(new JsonPrimitive(value));
                        }
                    }
                    options.add(entry.getKey(), values);
                }
            }
            out.add("settingOptions", options);
        }
        if (snapshot.capabilities.priority) {
            out.addProperty("priority", snapshot.priority == null ? 0 : snapshot.priority.intValue());
        }
        if (snapshot.capabilities.filter) {
            JsonArray slots = new JsonArray();
            if (snapshot.filterSlots != null) {
                for (JsonObject slot : snapshot.filterSlots) {
                    slots.add(slot == null ? JsonNull.INSTANCE : slot);
                }
            }
            out.add("filterSlots", slots);
        }
        if (snapshot.capabilities.oreFilter) {
            out.addProperty("oreFilter", snapshot.oreFilter == null ? "" : snapshot.oreFilter);
        }
        if (snapshot.upgrades != null) {
            JsonObject upgrades = new JsonObject();
            for (Map.Entry<String, Integer> entry : snapshot.upgrades.entrySet()) {
                if (entry.getValue() != null) upgrades.addProperty(
                    entry.getKey(),
                    entry.getValue()
                        .intValue());
            }
            out.add("upgrades", upgrades);
        }
        if (snapshot.capabilities.levelEmitter && snapshot.levelEmitter != null) {
            out.add("levelEmitter", snapshot.levelEmitter.toJson());
        }
        return out;
    }

    private static int parseLimit(Integer limitParam) {
        int limit = limitParam == null ? DEFAULT_LIMIT : limitParam.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        return limit;
    }

    private static int parseCursor(String cursor) {
        if (cursor == null || cursor.isEmpty()) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
    }

    private static Box parseBox(JsonObject box) {
        if (box == null) return null;
        int dim = requireInt(box, "dim", "box.dim");
        int[] min = JsonParams.requireIntArray(box, "min", "box.min", 3);
        int[] max = JsonParams.requireIntArray(box, "max", "box.max", 3);
        for (int i = 0; i < 3; i++) {
            if (min[i] > max[i]) {
                throw JsonParams.invalid("parameter 'box.min' must be <= 'box.max' on every axis");
            }
        }
        return new Box(dim, min, max);
    }

    private static int requireInt(JsonObject obj, String key, String path) {
        if (!JsonParams.has(obj, key)) throw JsonParams.invalid("missing required parameter '" + path + "'");
        return JsonParams.asInt(obj.get(key), path);
    }

    private static final class Box {

        final int dim;
        final int[] min;
        final int[] max;

        Box(int dim, int[] min, int[] max) {
            this.dim = dim;
            this.min = min;
            this.max = max;
        }

        boolean contains(Pos pos) {
            if (pos == null || pos.dim != dim) return false;
            return pos.x >= min[0] && pos.x <= max[0]
                && pos.y >= min[1]
                && pos.y <= max[1]
                && pos.z >= min[2]
                && pos.z <= max[2];
        }
    }

    private static final Comparator<AePartSummary> PART_ORDER = new Comparator<AePartSummary>() {

        @Override
        public int compare(AePartSummary a, AePartSummary b) {
            AePartIdentity ia = a.identity;
            AePartIdentity ib = b.identity;
            int cmp = Integer.compare(ia.pos.dim, ib.pos.dim);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(ia.pos.x, ib.pos.x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(ia.pos.y, ib.pos.y);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(ia.pos.z, ib.pos.z);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(ia.side, ib.side);
            if (cmp != 0) return cmp;
            cmp = ia.type.compareTo(ib.type);
            if (cmp != 0) return cmp;
            return ia.handle.compareTo(ib.handle);
        }
    };
}
