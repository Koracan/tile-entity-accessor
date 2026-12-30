package com.koracan.tea.core;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.CircuitSlotAccess;

/** Shared JSON shape for virtual configuration circuit slots. */
final class CircuitJson {

    private CircuitJson() {}

    static JsonArray circuitsJson(List<CircuitSlotAccess> circuits) {
        JsonArray array = new JsonArray();
        if (circuits == null) return array;
        for (CircuitSlotAccess circuit : circuits) {
            if (circuit == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("owner", circuit.ownerHandle() == null ? "" : circuit.ownerHandle());
            o.addProperty("index", circuit.index());
            o.addProperty("label", circuit.label() == null ? "" : circuit.label());
            o.addProperty("circuit", circuit.circuit());
            o.addProperty("maxCircuit", circuit.maxCircuit());
            array.add(o);
        }
        return array;
    }
}
