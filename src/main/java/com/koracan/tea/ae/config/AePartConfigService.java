package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class AePartConfigService {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final AePartConfigAccess access;

    public AePartConfigService(AePartConfigAccess access) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
    }

    public PartListResponse list(PartListRequest request) {
        List<AePartSummary> all = access.listParts(request.handle);
        List<AePartSummary> matched = new ArrayList<AePartSummary>();
        if (all != null) {
            for (AePartSummary summary : all) {
                if (summary == null || summary.capabilities == null || !summary.capabilities.any()) continue;
                if (request.box != null && !request.box.contains(summary.identity.pos)) continue;
                matched.add(summary);
            }
        }
        Collections.sort(matched, PART_ORDER);
        int count = matched.size();
        int start = Math.min(request.offset, count);
        int end = (int) Math.min((long) count, (long) start + (long) request.limit);
        List<AePartSummary> page = new ArrayList<AePartSummary>();
        for (int i = start; i < end; i++) page.add(matched.get(i));
        Integer nextOffset = end < count ? Integer.valueOf(end) : null;
        return new PartListResponse(page, nextOffset);
    }

    public AePartSnapshot get(PartGetRequest request) {
        return access.readPart(request.node);
    }

    public AePartSnapshot update(AePartUpdateRequest request) {
        AePartSnapshot current = access.readPart(request.node);
        AePartConfigPatch patch = AePartPatchValidator.validate(request, current);
        if (patch.hasChanges()) {
            access.applyPatch(patch);
        }
        return access.readPart(request.node);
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
