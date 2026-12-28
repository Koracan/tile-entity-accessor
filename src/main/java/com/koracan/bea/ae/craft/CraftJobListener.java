package com.koracan.bea.ae.craft;

/** Called on the server tick thread when AE reports a requester link state change. */
public interface CraftJobListener {

    void onStateChange();
}
