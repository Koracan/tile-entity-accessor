package com.koracan.tea.craft;

import java.math.BigDecimal;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;

/**
 * Pure GT meta-tool to GigaGramFab single-use tool redemption rules. Every accepted tool is consumed as a whole:
 * the number of single-use tool items returned is the tool's remaining durability divided by the tool type's
 * crafting durability cost (floor), and any remainder below one crafting use is discarded and reported.
 */
public final class ToolRedemption {

    public static final String GT_TOOL_ITEM = "gregtech:gt.metatool.01";
    public static final String SINGLE_USE_TOOL_ITEM = "ggfab:gt.ggfab.d1";

    /** GT meta tool types that have a GigaGramFab single-use equivalent. */
    public enum ToolType {

        FILE(18, 0, 400),
        WRENCH(16, 1, 800),
        CROWBAR(20, 2, 100),
        WIRE_CUTTER(26, 3, 400),
        HARD_HAMMER(12, 4, 400),
        SOFT_MALLET(14, 5, 800),
        SCREWDRIVER(22, 6, 400),
        SAW(10, 7, 200);

        public final int gtMeta;
        public final int singleUseMeta;
        public final int durabilityPerUse;

        ToolType(int gtMeta, int singleUseMeta, int durabilityPerUse) {
            this.gtMeta = gtMeta;
            this.singleUseMeta = singleUseMeta;
            this.durabilityPerUse = durabilityPerUse;
        }

        public static ToolType byGtMeta(int meta) {
            for (ToolType type : values()) {
                if (type.gtMeta == meta) return type;
            }
            return null;
        }
    }

    public static final class Redemption {

        public final ItemStackData tool;
        public final ToolType type;
        public final long maxDurability;
        public final long damage;
        public final long remainingDurability;
        public final int durabilityPerUse;
        public final int uses;
        public final long unusedDurability;
        public final ItemStackData redeemed;

        Redemption(ItemStackData tool, ToolType type, long maxDurability, long damage, long remainingDurability,
            int durabilityPerUse, int uses, long unusedDurability, ItemStackData redeemed) {
            this.tool = tool;
            this.type = type;
            this.maxDurability = maxDurability;
            this.damage = damage;
            this.remainingDurability = remainingDurability;
            this.durabilityPerUse = durabilityPerUse;
            this.uses = uses;
            this.unusedDurability = unusedDurability;
            this.redeemed = redeemed;
        }
    }

    private ToolRedemption() {}

    /** Validates a tool stack and computes its single-use tool conversion. */
    public static Redemption prepare(ItemStackData tool) throws TeaException {
        if (tool == null) throw new TeaException(ErrorCodes.BAD_STATE, "Source slot is empty");
        if (!GT_TOOL_ITEM.equals(tool.item)) {
            if (SINGLE_USE_TOOL_ITEM.equals(tool.item)) {
                throw new TeaException(ErrorCodes.BAD_STATE, "Item is already a single-use tool");
            }
            throw new TeaException(
                ErrorCodes.UNSUPPORTED,
                "Item " + describe(tool) + " is not a redeemable GT meta tool");
        }
        if (tool.count != 1) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "GT meta tool slot must contain exactly one tool, found " + tool.count);
        }
        ToolType type = ToolType.byGtMeta(tool.meta);
        if (type == null) {
            throw new TeaException(
                ErrorCodes.UNSUPPORTED,
                "GT meta tool " + GT_TOOL_ITEM + "@" + tool.meta + " has no single-use tool equivalent");
        }
        JsonObject root = compoundValue(tool.nbt);
        JsonElement statsTag = root == null ? null : root.get("GT.ToolStats");
        if (root == null || !isCompoundTag(statsTag)) {
            throw new TeaException(ErrorCodes.BAD_STATE, "GT meta tool has no GT.ToolStats NBT");
        }
        if (isUnbreakable(root)) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "Unbreakable GT tools cannot be redeemed");
        }
        JsonObject stats = compoundValue(statsTag.getAsJsonObject());
        if (isElectric(stats)) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "Electric GT tools cannot be redeemed");
        }
        long maxDurability = readLong(stats, "MaxDamage", -1L);
        if (maxDurability <= 0L) {
            throw new TeaException(ErrorCodes.BAD_STATE, "GT meta tool has no valid MaxDamage");
        }
        long damage = readLong(stats, "Damage", 0L);
        if (damage < 0L) {
            throw new TeaException(ErrorCodes.BAD_STATE, "GT meta tool has invalid negative damage");
        }
        long remaining = maxDurability - damage;
        if (remaining <= 0L) {
            throw new TeaException(ErrorCodes.BAD_STATE, "GT meta tool has no durability left");
        }
        int durabilityPerUse = type.durabilityPerUse;
        long usesLong = remaining / durabilityPerUse;
        if (usesLong <= 0L) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "GT meta tool has less than one crafting use of durability left: " + remaining
                    + " < "
                    + durabilityPerUse);
        }
        if (usesLong > Integer.MAX_VALUE) {
            throw new TeaException(ErrorCodes.BAD_STATE, "GT meta tool yields too many single-use tools");
        }
        int uses = (int) usesLong;
        long unused = remaining % durabilityPerUse;
        ItemStackData redeemed = new ItemStackData(SINGLE_USE_TOOL_ITEM, type.singleUseMeta, uses, "", null, "");
        return new Redemption(tool, type, maxDurability, damage, remaining, durabilityPerUse, uses, unused, redeemed);
    }

    private static String describe(ItemStackData stack) {
        return stack.item + (stack.meta != 0 ? "@" + stack.meta : "");
    }

    private static boolean isCompoundTag(JsonElement element) {
        if (element == null || !element.isJsonObject()) return false;
        return compoundValue(element.getAsJsonObject()) != null;
    }

    private static JsonObject compoundValue(JsonObject wrapper) {
        if (wrapper == null) return null;
        JsonElement type = wrapper.get("type");
        if (type == null || !type.isJsonPrimitive() || !"compound".equals(type.getAsString())) return null;
        JsonElement value = wrapper.get("value");
        if (value == null || !value.isJsonObject()) return null;
        return value.getAsJsonObject();
    }

    private static boolean isUnbreakable(JsonObject root) {
        JsonElement tag = root.get("Unbreakable");
        if (tag == null || !tag.isJsonObject()) return false;
        return isTruthyTag(tag.getAsJsonObject());
    }

    private static boolean isElectric(JsonObject stats) {
        JsonElement tag = stats.get("Electric");
        if (tag == null || !tag.isJsonObject()) return false;
        return isTruthyTag(tag.getAsJsonObject());
    }

    private static boolean isTruthyTag(JsonObject tag) {
        JsonElement value = tag.get("value");
        if (value == null || !value.isJsonPrimitive()) return false;
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        String raw = primitive.getAsString();
        if ("true".equalsIgnoreCase(raw)) return true;
        if ("false".equalsIgnoreCase(raw)) return false;
        try {
            return new BigDecimal(raw).compareTo(BigDecimal.ZERO) != 0;
        } catch (NumberFormatException e) {
            TeaMod.LOG.debug("tool redemption: invalid boolean tag value " + raw, e);
            return false;
        }
    }

    private static long readLong(JsonObject compound, String key, long fallback) {
        JsonElement tag = compound.get(key);
        if (tag == null || !tag.isJsonObject()) return fallback;
        JsonElement value = tag.getAsJsonObject()
            .get("value");
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try {
            return new BigDecimal(
                value.getAsJsonPrimitive()
                    .getAsString()).longValueExact();
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("tool redemption: invalid numeric tag for " + key, e);
            return fallback;
        }
    }
}
