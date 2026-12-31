package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public interface CraftTargetParser {

    CraftTarget parse(ResourceStack resource, long count);
}
