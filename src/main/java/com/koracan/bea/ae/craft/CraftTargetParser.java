package com.koracan.bea.ae.craft;

import com.google.gson.JsonObject;

/** Parses a ResourceSpec into a craft target for a requested count. */
public interface CraftTargetParser {

    CraftTarget parse(JsonObject resourceSpec, long count);
}
