package com.koracan.bea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.Pos;

public class AeViewsTest {

    @Test
    public void storageAggregationSumsCountsByItemIdentityAndSorts() {
        ItemStackData coalA = new ItemStackData("minecraft:coal", 0, 10, "Coal", null, "");
        ItemStackData coalB = new ItemStackData("minecraft:coal", 0, 20, "Coal", null, "");
        ItemStackData charcoal = new ItemStackData("minecraft:coal", 2, 5, "Charcoal", null, "");
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("x", 1);
        ItemStackData tagged = AeItemConverter.fromFields("alpha:item", 0, 4, "Tagged", tag);
        ItemStackData taggedAgain = AeItemConverter.fromFields("alpha:item", 0, 6, "Tagged", tag);

        List<ItemStackData> raw = new ArrayList<ItemStackData>();
        raw.add(coalB);
        raw.add(tagged);
        raw.add(charcoal);
        raw.add(coalA);
        raw.add(taggedAgain);

        AeStorageInfo storage = AeStorageInfo.aggregate(raw);
        assertEquals(3, storage.totalTypes);
        assertEquals(3, storage.items.size());

        // Sorted by item, then meta, then digest: alpha:item (nbt), minecraft:coal meta 0, minecraft:coal meta 2.
        assertEquals("alpha:item", storage.items.get(0).item);
        assertEquals(10, storage.items.get(0).count);
        assertEquals("minecraft:coal", storage.items.get(1).item);
        assertEquals(0, storage.items.get(1).meta);
        assertEquals(30, storage.items.get(1).count);
        assertEquals(2, storage.items.get(2).meta);
        assertEquals(5, storage.items.get(2).count);

        JsonObject compact = storage.toJson(false);
        assertEquals(
            3,
            compact.get("totalTypes")
                .getAsInt());
        JsonArray items = compact.getAsJsonArray("items");
        assertEquals(3, items.size());
        assertTrue(
            items.get(0)
                .getAsJsonObject()
                .has("nbtDigest"));
        assertFalse(
            items.get(0)
                .getAsJsonObject()
                .has("nbt"));
        JsonObject withNbt = storage.toJson(true);
        assertTrue(
            withNbt.getAsJsonArray("items")
                .get(0)
                .getAsJsonObject()
                .has("nbt"));
    }

    @Test
    public void storageAggregationHandlesEmptyAndSaturates() {
        AeStorageInfo empty = AeStorageInfo.aggregate(null);
        assertEquals(0, empty.totalTypes);
        assertEquals(
            0,
            empty.toJson(false)
                .getAsJsonArray("items")
                .size());

        List<ItemStackData> raw = new ArrayList<ItemStackData>();
        raw.add(new ItemStackData("a:b", 0, Integer.MAX_VALUE - 2, "", null, ""));
        raw.add(new ItemStackData("a:b", 0, 10, "", null, ""));
        AeStorageInfo saturated = AeStorageInfo.aggregate(raw);
        assertEquals(Integer.MAX_VALUE, saturated.items.get(0).count);
        assertEquals(Integer.MAX_VALUE, AeStorageInfo.saturatedAdd(Integer.MAX_VALUE, 1));
        assertEquals(15, AeStorageInfo.saturatedAdd(5, 10));
    }

    @Test
    public void nodeAndEnergyAndSummaryJsonShapes() {
        AeNodeInfo node = new AeNodeInfo(
            "TileDrive",
            "ME Drive",
            new Pos(0, 10, 64, -20),
            true,
            false,
            Arrays.asList("REQUIRE_CHANNEL"));
        JsonObject nodeJson = node.toJson();
        assertEquals(
            "TileDrive",
            nodeJson.get("type")
                .getAsString());
        assertEquals(
            "ME Drive",
            nodeJson.get("name")
                .getAsString());
        JsonObject pos = nodeJson.getAsJsonObject("pos");
        assertEquals(
            0,
            pos.get("dim")
                .getAsInt());
        assertEquals(
            10,
            pos.get("x")
                .getAsInt());
        assertEquals(
            64,
            pos.get("y")
                .getAsInt());
        assertEquals(
            -20,
            pos.get("z")
                .getAsInt());
        assertTrue(
            nodeJson.get("active")
                .getAsBoolean());
        assertFalse(
            nodeJson.get("meetsChannelRequirements")
                .getAsBoolean());
        JsonArray flags = nodeJson.getAsJsonArray("flags");
        assertEquals(1, flags.size());
        assertEquals(
            "REQUIRE_CHANNEL",
            flags.get(0)
                .getAsString());

        AeEnergyInfo energy = new AeEnergyInfo(1000.0, 2000.0, 4.5, 6.0);
        JsonObject energyJson = energy.toJson();
        assertEquals(
            1000.0,
            energyJson.get("stored")
                .getAsDouble(),
            0.0);
        assertEquals(
            2000.0,
            energyJson.get("maxStored")
                .getAsDouble(),
            0.0);
        assertEquals(
            4.5,
            energyJson.get("avgUsage")
                .getAsDouble(),
            0.0);
        assertEquals(
            6.0,
            energyJson.get("avgInjection")
                .getAsDouble(),
            0.0);

        AeNetworkSummary summary = new AeNetworkSummary("n-0000000000000001", 5, true, 3, 2, 1);
        JsonObject summaryJson = summary.toJson();
        assertEquals(
            "n-0000000000000001",
            summaryJson.get("handle")
                .getAsString());
        assertEquals(
            5,
            summaryJson.get("nodeCount")
                .getAsInt());
        assertTrue(
            summaryJson.get("powered")
                .getAsBoolean());
        assertEquals(
            3,
            summaryJson.get("storageTypes")
                .getAsInt());
        assertEquals(
            2,
            summaryJson.get("craftingCpus")
                .getAsInt());
        assertEquals(
            1,
            summaryJson.get("busyCpus")
                .getAsInt());
    }

    @Test
    public void craftingCpuJsonIncludesOptionalFieldsOnlyWhenAvailable() {
        ItemStackData output = AeItemConverter.fromFields("minecraft:iron_ingot", 0, 64, "Iron Ingot", null);
        AeCraftingCpuInfo busy = new AeCraftingCpuInfo("CPU #1", true, 4, 8192L, 1024L, 64L, 32L, output);
        JsonObject busyJson = busy.toJson(false);
        assertEquals(
            "CPU #1",
            busyJson.get("name")
                .getAsString());
        assertTrue(
            busyJson.get("busy")
                .getAsBoolean());
        assertEquals(
            4,
            busyJson.get("coProcessors")
                .getAsInt());
        assertEquals(
            8192L,
            busyJson.get("availableStorage")
                .getAsLong());
        assertEquals(
            1024L,
            busyJson.get("usedStorage")
                .getAsLong());
        assertEquals(
            64L,
            busyJson.get("startCount")
                .getAsLong());
        assertEquals(
            32L,
            busyJson.get("remainingCount")
                .getAsLong());
        assertEquals(
            "minecraft:iron_ingot",
            busyJson.getAsJsonObject("finalOutput")
                .get("item")
                .getAsString());

        AeCraftingCpuInfo idle = new AeCraftingCpuInfo("CPU #2", false, 1, 4096L, null, 0L, 0L, null);
        JsonObject idleJson = idle.toJson(false);
        assertEquals(
            "CPU #2",
            idleJson.get("name")
                .getAsString());
        assertFalse(
            idleJson.get("busy")
                .getAsBoolean());
        assertEquals(
            1,
            idleJson.get("coProcessors")
                .getAsInt());
        assertEquals(
            4096L,
            idleJson.get("availableStorage")
                .getAsLong());
        assertFalse(idleJson.has("usedStorage"));
        assertFalse(idleJson.has("startCount"));
        assertFalse(idleJson.has("remainingCount"));
        assertFalse(idleJson.has("finalOutput"));
    }

    @Test
    public void listAndInspectResponsesHaveExpectedShape() {
        JsonObject list = AeJson
            .listResponse(Collections.singletonList(new AeNetworkSummary("n-0000000000000002", 3, false, 0, 0, 0)));
        JsonArray networks = list.getAsJsonArray("networks");
        assertEquals(1, networks.size());
        assertEquals(
            "n-0000000000000002",
            networks.get(0)
                .getAsJsonObject()
                .get("handle")
                .getAsString());

        AeNetworkDetails details = new AeNetworkDetails(
            "n-0000000000000002",
            true,
            new AeEnergyInfo(1, 2, 3, 4),
            Collections.singletonList(
                new AeNodeInfo(
                    "TileController",
                    "ME Controller",
                    new Pos(0, 1, 2, 3),
                    true,
                    true,
                    Collections.<String>emptyList())),
            AeStorageInfo
                .aggregate(Collections.singletonList(new ItemStackData("minecraft:coal", 0, 5, "Coal", null, ""))),
            Collections.singletonList(new AeCraftingCpuInfo("CPU #1", false, 1, 1024L, null, 0L, 0L, null)));
        JsonObject inspect = AeJson.inspectResponse(details, false);
        assertEquals(
            "n-0000000000000002",
            inspect.get("handle")
                .getAsString());
        assertTrue(
            inspect.get("powered")
                .getAsBoolean());
        assertTrue(inspect.has("energy"));
        assertEquals(
            1,
            inspect.getAsJsonArray("nodes")
                .size());
        assertTrue(
            inspect.getAsJsonObject("storage")
                .has("items"));
        assertEquals(
            1,
            inspect.getAsJsonObject("storage")
                .get("totalTypes")
                .getAsInt());
        assertTrue(
            inspect.getAsJsonObject("crafting")
                .has("cpus"));
        assertEquals(
            1,
            inspect.getAsJsonObject("crafting")
                .getAsJsonArray("cpus")
                .size());
    }
}
