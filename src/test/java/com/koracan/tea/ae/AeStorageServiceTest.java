package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcException;

public class AeStorageServiceTest {

    private static final String HANDLE = "n-0000000000000001";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static final class StorageQueryAdapter {

        private final Map<String, RawRpcMethod> methods = new HashMap<String, RawRpcMethod>();

        StorageQueryAdapter(AeStorageSnapshot snapshot) {
            final Map<String, AeStorageSnapshot> snapshots = new HashMap<String, AeStorageSnapshot>();
            snapshots.put(HANDLE, snapshot);
            AeApi api = new AeApi(new AeNetworkReadAccess() {

                @Override
                public List<AeNetworkSummary> listNetworks() {
                    return Collections.<AeNetworkSummary>emptyList();
                }

                @Override
                public AeNetworkView readNetwork(String networkHandle) {
                    throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
                }

                @Override
                public AeResolveResult resolve(int dim, int x, int y, int z, Integer side) {
                    throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "No AE node at position");
                }
            }, new AeStorageReadAccess() {

                @Override
                public AeStorageSnapshot snapshot(String networkHandle) {
                    AeStorageSnapshot found = snapshots.get(networkHandle);
                    if (found == null) {
                        throw new TeaException(
                            ErrorCodes.UNKNOWN_HANDLE,
                            "Unknown AE network handle: " + networkHandle);
                    }
                    return found;
                }
            }, ItemLookup.empty());
            api.register(new com.koracan.tea.rpc.ApiRegistry() {

                @Override
                public void register(String method, RawRpcMethod implementation) {
                    methods.put(method, implementation);
                }
            });
        }

        JsonObject list(JsonObject params) {
            return invoke("ae.storage.list", params);
        }

        JsonObject get(JsonObject params) {
            return invoke("ae.storage.get", params);
        }

        private JsonObject invoke(String method, JsonObject params) {
            try {
                return (JsonObject) methods.get(method)
                    .invoke(params, null);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    private static StorageQueryAdapter serviceWith(AeStorageSnapshot snapshot) {
        return new StorageQueryAdapter(snapshot);
    }

    private static AeStorageSnapshot fixture() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("v", 1);
        JsonObject nbt = NbtJson.toJson(tag);
        String digest = NbtJson.digest(nbt);
        List<AeStoredResource> items = new ArrayList<AeStoredResource>();
        items.add(AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", null, ""), 30L, false));
        items.add(AeStoredResource.item(new ItemStackData("minecraft:coal", 2, 1, "Charcoal", nbt, digest), 7L, false));
        items.add(AeStoredResource.item(new ItemStackData("minecraft:diamond", 0, 1, "Diamond", null, ""), 5L, true));
        items.add(AeStoredResource.item(new ItemStackData("minecraft:emerald", 0, 1, "Emerald", null, ""), 0L, true));
        List<AeStoredResource> fluids = new ArrayList<AeStoredResource>();
        fluids.add(AeStoredResource.fluid(new FluidStackData("water", 1, "Water"), 1500L, false));
        fluids.add(AeStoredResource.fluid(new FluidStackData("lava", 1, "Lava"), 2000L, true));
        return new AeStorageSnapshot(items, fluids);
    }

    private static List<String> resourceKeys(JsonObject response) {
        List<String> out = new ArrayList<String>();
        JsonArray resources = response.getAsJsonArray("resources");
        for (int i = 0; i < resources.size(); i++) {
            JsonObject r = resources.get(i)
                .getAsJsonObject();
            if ("item".equals(
                r.get("kind")
                    .getAsString())) {
                out.add(
                    r.get("item")
                        .getAsString() + "@"
                        + (r.has("meta") ? r.get("meta")
                            .getAsInt() : 0));
            } else {
                out.add(
                    "fluid:" + r.get("fluid")
                        .getAsString());
            }
        }
        return out;
    }

    @Test
    public void defaultListSortsByChannelThenNameAndReportsTotals() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject result = service.list(json("{\"handle\":\"" + HANDLE + "\"}"));
        assertEquals(
            5,
            result.get("matched")
                .getAsInt());
        assertEquals(
            3,
            result.getAsJsonObject("totalTypes")
                .get("item")
                .getAsInt());
        assertEquals(
            2,
            result.getAsJsonObject("totalTypes")
                .get("fluid")
                .getAsInt());
        assertEquals(
            Arrays.asList("minecraft:coal@0", "minecraft:coal@2", "minecraft:diamond@0", "fluid:lava", "fluid:water"),
            resourceKeys(result));
        assertFalse(result.has("nextCursor"));

        JsonArray resources = result.getAsJsonArray("resources");
        JsonObject coal = resources.get(0)
            .getAsJsonObject();
        assertEquals(
            30L,
            coal.get("count")
                .getAsLong());
        assertEquals(
            "Coal",
            coal.get("display")
                .getAsString());
        assertFalse(coal.has("craftable"));
        assertFalse(coal.has("nbtDigest"));

        JsonObject charcoal = resources.get(1)
            .getAsJsonObject();
        assertEquals(
            2,
            charcoal.get("meta")
                .getAsInt());
        assertEquals(
            7L,
            charcoal.get("count")
                .getAsLong());
        assertTrue(charcoal.has("nbtDigest"));
        assertFalse(charcoal.has("nbt"));

        JsonObject diamond = resources.get(2)
            .getAsJsonObject();
        assertTrue(
            diamond.get("craftable")
                .getAsBoolean());

        JsonObject lava = resources.get(3)
            .getAsJsonObject();
        assertEquals(
            "fluid",
            lava.get("kind")
                .getAsString());
        assertEquals(
            2000L,
            lava.get("amount")
                .getAsLong());
        assertTrue(
            lava.get("craftable")
                .getAsBoolean());
    }

    @Test
    public void channelAndQueryFilters() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject items = service.list(json("{\"handle\":\"" + HANDLE + "\",\"channel\":\"item\"}"));
        assertEquals(
            3,
            items.get("matched")
                .getAsInt());
        assertEquals(Arrays.asList("minecraft:coal@0", "minecraft:coal@2", "minecraft:diamond@0"), resourceKeys(items));
        assertEquals(
            2,
            items.getAsJsonObject("totalTypes")
                .get("fluid")
                .getAsInt());

        JsonObject fluids = service.list(json("{\"handle\":\"" + HANDLE + "\",\"channel\":\"fluid\"}"));
        assertEquals(
            2,
            fluids.get("matched")
                .getAsInt());
        assertEquals(Arrays.asList("fluid:lava", "fluid:water"), resourceKeys(fluids));

        JsonObject charcoal = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"CHARCOAL\"}"));
        assertEquals(Arrays.asList("minecraft:coal@2"), resourceKeys(charcoal));
        assertEquals(
            1,
            charcoal.get("matched")
                .getAsInt());

        JsonObject coalMetaZero = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"minecraft:coal@0\"}"));
        assertEquals(Arrays.asList("minecraft:coal@0"), resourceKeys(coalMetaZero));

        JsonObject displayQuery = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"dia\"}"));
        assertEquals(Arrays.asList("minecraft:diamond@0"), resourceKeys(displayQuery));

        JsonObject fluidName = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"WATER\"}"));
        assertEquals(Arrays.asList("fluid:water"), resourceKeys(fluidName));

        JsonObject fluidDisplay = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"lav\"}"));
        assertEquals(Arrays.asList("fluid:lava"), resourceKeys(fluidDisplay));

        JsonObject none = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"nothing\"}"));
        assertEquals(
            0,
            none.get("matched")
                .getAsInt());
        assertEquals(
            0,
            none.getAsJsonArray("resources")
                .size());
    }

    @Test
    public void sortByCountAscendingAndDescending() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject asc = service.list(json("{\"handle\":\"" + HANDLE + "\",\"sort\":\"count\"}"));
        assertEquals(
            Arrays.asList("minecraft:diamond@0", "minecraft:coal@2", "minecraft:coal@0", "fluid:water", "fluid:lava"),
            resourceKeys(asc));
        JsonObject desc = service.list(json("{\"handle\":\"" + HANDLE + "\",\"sort\":\"countDesc\"}"));
        assertEquals(
            Arrays.asList("fluid:lava", "fluid:water", "minecraft:coal@0", "minecraft:coal@2", "minecraft:diamond@0"),
            resourceKeys(desc));
    }

    @Test
    public void pagingUsesDecimalOffsetAndNbtFlag() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject first = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2}"));
        assertEquals(Arrays.asList("minecraft:coal@0", "minecraft:coal@2"), resourceKeys(first));
        assertEquals(
            5,
            first.get("matched")
                .getAsInt());
        assertEquals(
            "2",
            first.get("nextCursor")
                .getAsString());

        JsonObject second = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"2\"}"));
        assertEquals(Arrays.asList("minecraft:diamond@0", "fluid:lava"), resourceKeys(second));
        assertEquals(
            "4",
            second.get("nextCursor")
                .getAsString());

        JsonObject third = service
            .list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"4\",\"nbt\":true}"));
        assertEquals(Arrays.asList("fluid:water"), resourceKeys(third));
        assertFalse(third.has("nextCursor"));

        JsonObject withNbt = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"charcoal\",\"nbt\":true}"));
        JsonObject charcoal = withNbt.getAsJsonArray("resources")
            .get(0)
            .getAsJsonObject();
        assertTrue(charcoal.has("nbt"));
        assertEquals(
            "compound",
            charcoal.getAsJsonObject("nbt")
                .get("type")
                .getAsString());

        JsonObject pastEnd = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"10\"}"));
        assertEquals(
            0,
            pastEnd.getAsJsonArray("resources")
                .size());
        assertEquals(
            5,
            pastEnd.get("matched")
                .getAsInt());
        assertFalse(pastEnd.has("nextCursor"));
    }

    @Test
    public void duplicateEntriesAreMergedAndCountsSaturate() {
        List<AeStoredResource> items = new ArrayList<AeStoredResource>();
        items.add(AeStoredResource.item(new ItemStackData("a:b", 0, 1, "B", null, ""), 10L, false));
        items.add(AeStoredResource.item(new ItemStackData("a:b", 0, 1, "B", null, ""), 20L, true));
        items.add(AeStoredResource.item(new ItemStackData("a:c", 0, 1, "C", null, ""), Long.MAX_VALUE - 2, false));
        items.add(AeStoredResource.item(new ItemStackData("a:c", 0, 1, "C", null, ""), 10L, false));
        StorageQueryAdapter service = serviceWith(new AeStorageSnapshot(items, null));
        JsonObject result = service.list(json("{\"handle\":\"" + HANDLE + "\"}"));
        assertEquals(
            2,
            result.get("matched")
                .getAsInt());
        JsonArray resources = result.getAsJsonArray("resources");
        assertEquals(
            30L,
            resources.get(0)
                .getAsJsonObject()
                .get("count")
                .getAsLong());
        assertTrue(
            resources.get(0)
                .getAsJsonObject()
                .get("craftable")
                .getAsBoolean());
        assertEquals(
            Long.MAX_VALUE,
            resources.get(1)
                .getAsJsonObject()
                .get("count")
                .getAsLong());
    }

    @Test
    public void getMatchesExactResourceKeysAndDefaultsToNoNbtVariant() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("v", 1);
        JsonObject nbt = NbtJson.toJson(tag);
        String digest = NbtJson.digest(nbt);
        List<AeStoredResource> items = new ArrayList<AeStoredResource>();
        items.add(AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", null, ""), 10L, false));
        items.add(AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", nbt, digest), 5L, true));
        items.add(AeStoredResource.item(new ItemStackData("minecraft:emerald", 0, 1, "Emerald", null, ""), 0L, true));
        List<AeStoredResource> fluids = new ArrayList<AeStoredResource>();
        fluids.add(AeStoredResource.fluid(new FluidStackData("water", 1, "Water"), 1500L, false));
        fluids.add(AeStoredResource.fluid(new FluidStackData("lava", 1, "Lava"), 2000L, true));
        StorageQueryAdapter service = serviceWith(new AeStorageSnapshot(items, fluids));

        JsonObject plainCoal = service
            .get(json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"}}"));
        assertEquals(
            10L,
            plainCoal.get("stored")
                .getAsLong());
        assertFalse(
            plainCoal.get("craftable")
                .getAsBoolean());

        JsonObject taggedCoal = service.get(
            json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\",\"nbtDigest\":\""
                    + digest
                    + "\"}}"));
        assertEquals(
            5L,
            taggedCoal.get("stored")
                .getAsLong());
        assertTrue(
            taggedCoal.get("craftable")
                .getAsBoolean());

        JsonObject craftableOnly = service.get(
            json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:emerald\"}}"));
        assertEquals(
            0L,
            craftableOnly.get("stored")
                .getAsLong());
        assertTrue(
            craftableOnly.get("craftable")
                .getAsBoolean());

        JsonObject missing = service
            .get(json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:stone\"}}"));
        assertEquals(
            0L,
            missing.get("stored")
                .getAsLong());
        assertFalse(
            missing.get("craftable")
                .getAsBoolean());

        JsonObject water = service
            .get(json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\"water\"}}"));
        assertEquals(
            1500L,
            water.get("stored")
                .getAsLong());
        assertFalse(
            water.get("craftable")
                .getAsBoolean());

        JsonObject lava = service
            .get(json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\"lava\"}}"));
        assertEquals(
            2000L,
            lava.get("stored")
                .getAsLong());
        assertTrue(
            lava.get("craftable")
                .getAsBoolean());

        JsonObject absentFluid = service
            .get(json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\"oil\"}}"));
        assertEquals(
            0L,
            absentFluid.get("stored")
                .getAsLong());
        assertFalse(
            absentFluid.get("craftable")
                .getAsBoolean());
    }

    @Test
    public void validationAndErrorPropagation() {
        StorageQueryAdapter service = serviceWith(fixture());
        assertInvalidList(service, null);
        assertInvalidList(service, new JsonObject());
        assertInvalidList(service, json("{\"handle\":\"\"}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"channel\":\"other\"}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"sort\":\"other\"}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"limit\":0}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"limit\":-5}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"cursor\":\"x\"}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"cursor\":\"\"}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"query\":5}"));
        assertInvalidList(service, json("{\"handle\":\"" + HANDLE + "\",\"nbt\":\"yes\"}"));

        JsonObject capped = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":5000}"));
        assertEquals(
            5,
            capped.getAsJsonArray("resources")
                .size());

        try {
            service.list(json("{\"handle\":\"n-ffffffffffffffff\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }

        assertInvalidGet(service, null);
        assertInvalidGet(service, new JsonObject());
        assertInvalidGet(service, json("{\"handle\":\"" + HANDLE + "\"}"));
        assertInvalidGet(service, json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\"}}"));
        assertInvalidGet(
            service,
            json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"bad\",\"item\":\"a\"}}"));
        try {
            service.get(json("{\"handle\":\"n-ffffffffffffffff\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"}}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
    }

    private static void assertInvalidList(StorageQueryAdapter service, JsonObject params) {
        try {
            service.list(params);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    private static void assertInvalidGet(StorageQueryAdapter service, JsonObject params) {
        try {
            service.get(params);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }
}
