package com.koracan.tea.craft;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;

public interface ItemDropSink {

    void drop(Pos pos, ItemStackData stack);
}
