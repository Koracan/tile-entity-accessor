package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.ae.ResourceStack;

public final class PatternSpecData {

    public final String type;
    public final List<ResourceStack> inputs;
    public final List<ResourceStack> outputs;
    public final boolean substitutes;
    public final boolean beSubstitute;
    public final String author;
    public final Long encodedAt;

    public PatternSpecData(String type, List<ResourceStack> inputs, List<ResourceStack> outputs, boolean substitutes,
        boolean beSubstitute, String author, Long encodedAt) {
        this.type = type;
        this.inputs = inputs == null ? null : Collections.unmodifiableList(new ArrayList<ResourceStack>(inputs));
        this.outputs = outputs == null ? null : Collections.unmodifiableList(new ArrayList<ResourceStack>(outputs));
        this.substitutes = substitutes;
        this.beSubstitute = beSubstitute;
        this.author = author;
        this.encodedAt = encodedAt;
    }

    public boolean isCrafting() {
        return "crafting".equals(type);
    }
}
