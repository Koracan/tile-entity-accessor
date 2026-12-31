package com.koracan.tea.craft;

import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ItemQueryText;

public final class CraftRequests {

    private CraftRequests() {}

    public static final class Empty {

        public static final Empty INSTANCE = new Empty();

        private Empty() {}
    }

    public static final class RecipeFind {

        public final ItemQueryText item;
        public final String direction;
        public final String kind;
        public final String mapId;
        public final int limit;

        public RecipeFind(ItemQueryText item, String direction, String kind, String mapId, int limit) {
            this.item = item == null ? ItemQueryText.empty() : item;
            this.direction = direction;
            this.kind = kind;
            this.mapId = mapId;
            this.limit = limit;
        }

        public RecipeFind(String item, String direction, String kind, String mapId, int limit) {
            this(ItemQueryText.of(item), direction, kind, mapId, limit);
        }
    }

    public static final class RecipeId {

        public final String recipeId;

        public RecipeId(String recipeId) {
            this.recipeId = recipeId;
        }
    }

    public static final class Plan {

        public final ItemQueryText item;
        public final int count;

        public Plan(ItemQueryText item, int count) {
            this.item = item == null ? ItemQueryText.empty() : item;
            this.count = count;
        }

        public Plan(String item, int count) {
            this(ItemQueryText.of(item), count);
        }
    }

    public static final class Order {

        public final ItemQueryText item;
        public final int count;
        public final String destinationHandle;
        public final Integer destinationSlot;

        public Order(ItemQueryText item, int count, String destinationHandle, Integer destinationSlot) {
            this.item = item == null ? ItemQueryText.empty() : item;
            this.count = count;
            this.destinationHandle = destinationHandle;
            this.destinationSlot = destinationSlot;
        }

        public Order(String item, int count, String destinationHandle, Integer destinationSlot) {
            this(ItemQueryText.of(item), count, destinationHandle, destinationSlot);
        }
    }

    public static final class JobId {

        public final String jobId;

        public JobId(String jobId) {
            this.jobId = jobId;
        }
    }

    public static final class ToolRedeem {

        public final SlotSelector from;
        public final SlotSelector to;
        public final boolean dryRun;

        public ToolRedeem(SlotSelector from, SlotSelector to, boolean dryRun) {
            this.from = from;
            this.to = to;
            this.dryRun = dryRun;
        }
    }
}
