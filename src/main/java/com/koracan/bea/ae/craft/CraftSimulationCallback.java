package com.koracan.bea.ae.craft;

/** Called on the server tick thread when an AE crafting simulation finishes. */
public interface CraftSimulationCallback {

    void onSimulationComplete(CraftPlanResult result);
}
