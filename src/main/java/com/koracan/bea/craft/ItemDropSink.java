package com.koracan.bea.craft;

import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.Pos;

/** Spawns dropped item entities as the final delivery fallback. */
public interface ItemDropSink {

    void drop(Pos pos, ItemStackData stack);
}
