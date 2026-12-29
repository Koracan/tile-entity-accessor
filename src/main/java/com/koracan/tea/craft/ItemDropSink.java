package com.koracan.tea.craft;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;

/** Spawns dropped item entities as the final delivery fallback. */
public interface ItemDropSink {

    void drop(Pos pos, ItemStackData stack);
}
