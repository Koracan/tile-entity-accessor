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
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;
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
            this(snapshot, ItemLookup.empty());
        }

        StorageQueryAdapter(AeStorageSnapshot snapshot, ItemLookup lookup) {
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
            }, lookup);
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

    private static StorageQueryAdapter serviceWith(AeStorageSnapshot snapshot, ItemLookup lookup) {
        return new StorageQueryAdapter(snapshot, lookup);
    }

    private static NBTTagCompound charcoalTag() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("v", 1);
        return tag;
    }

    private static String charcoalDigest() {
        return NbtJson.digest(NbtJson.toJson(charcoalTag()));
    }

    private static JsonObject charcoalNbt() {
        return NbtJson.toJson(charcoalTag());
    }

    private static AeStorageSnapshot fixture() {
        JsonObject nbt = charcoalNbt();
        String digest = charcoalDigest();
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

    private static List<String> tokens(JsonArray array) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < array.size(); i++) {
            out.add(
                array.get(i)
                    .getAsString());
        }
        return out;
    }

    private static void assertTokens(JsonArray array, String... expected) {
        assertEquals(Arrays.asList(expected), tokens(array));
    }

    private static void assertIntArray(JsonArray actual, int... expected) {
        assertEquals(expected.length, actual.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(
                expected[i],
                actual.get(i)
                    .getAsInt());
        }
    }

    private static List<String> itemKeys(JsonObject response) {
        List<String> out = new ArrayList<String>();
        JsonArray items = response.getAsJsonArray("items");
        for (int i = 0; i < items.size(); i++) {
            String token = items.get(i)
                .getAsString();
            int end = token.length();
            for (int j = 0; j < token.length(); j++) {
                char ch = token.charAt(j);
                if (ch == '*' || ch == '!' || ch == '+' || ch == '|') {
                    end = j;
                    break;
                }
            }
            out.add(token.substring(0, end));
        }
        return out;
    }

    private static List<String> fluidKeys(JsonObject response) {
        List<String> out = new ArrayList<String>();
        JsonArray fluids = response.getAsJsonArray("fluids");
        for (int i = 0; i < fluids.size(); i++) {
            String token = fluids.get(i)
                .getAsString();
            int star = token.indexOf('*');
            String name = token.substring(1, star < 0 ? token.length() : star);
            out.add("fluid:" + name);
        }
        return out;
    }

    @Test
    public void defaultListSortsByChannelThenNameAndReportsCompactTokensAndTotals() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject result = service.list(json("{\"handle\":\"" + HANDLE + "\"}"));
        assertEquals(
            5,
            result.get("matched")
                .getAsInt());
        assertIntArray(result.getAsJsonArray("totalTypes"), 3, 2);
        assertTokens(
            result.getAsJsonArray("items"),
            "minecraft:coal*30|Coal",
            "minecraft:coal@2*7!" + charcoalDigest() + "|Charcoal",
            "minecraft:diamond*5+|Diamond");
        assertTokens(result.getAsJsonArray("fluids"), "~lava*2000+|Lava", "~water*1500|Water");
        assertEquals(Arrays.asList("minecraft:coal", "minecraft:coal@2", "minecraft:diamond"), itemKeys(result));
        assertEquals(Arrays.asList("fluid:lava", "fluid:water"), fluidKeys(result));
        assertFalse(result.has("nextCursor"));
        assertFalse(result.has("nbt"));
        assertFalse(result.has("resources"));
    }

    @Test
    public void channelAndQueryFilters() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject items = service.list(json("{\"handle\":\"" + HANDLE + "\",\"channel\":\"item\"}"));
        assertEquals(
            3,
            items.get("matched")
                .getAsInt());
        assertEquals(Arrays.asList("minecraft:coal", "minecraft:coal@2", "minecraft:diamond"), itemKeys(items));
        assertEquals(
            0,
            items.getAsJsonArray("fluids")
                .size());
        assertIntArray(items.getAsJsonArray("totalTypes"), 3, 2);

        JsonObject fluids = service.list(json("{\"handle\":\"" + HANDLE + "\",\"channel\":\"fluid\"}"));
        assertEquals(
            2,
            fluids.get("matched")
                .getAsInt());
        assertEquals(
            0,
            fluids.getAsJsonArray("items")
                .size());
        assertEquals(Arrays.asList("fluid:lava", "fluid:water"), fluidKeys(fluids));

        JsonObject charcoal = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"CHARCOAL\"}"));
        assertEquals(Arrays.asList("minecraft:coal@2"), itemKeys(charcoal));
        assertEquals(
            1,
            charcoal.get("matched")
                .getAsInt());

        JsonObject coalMetaZero = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"minecraft:coal@0\"}"));
        assertEquals(Arrays.asList("minecraft:coal"), itemKeys(coalMetaZero));

        JsonObject displayQuery = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"dia\"}"));
        assertEquals(Arrays.asList("minecraft:diamond"), itemKeys(displayQuery));

        JsonObject fluidName = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"WATER\"}"));
        assertEquals(Arrays.asList("fluid:water"), fluidKeys(fluidName));

        JsonObject fluidDisplay = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"lav\"}"));
        assertEquals(Arrays.asList("fluid:lava"), fluidKeys(fluidDisplay));

        JsonObject none = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"nothing\"}"));
        assertEquals(
            0,
            none.get("matched")
                .getAsInt());
        assertEquals(
            0,
            none.getAsJsonArray("items")
                .size());
        assertEquals(
            0,
            none.getAsJsonArray("fluids")
                .size());
    }

    @Test
    public void sortByCountAscendingAndDescendingPreservesPerChannelOrder() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject asc = service.list(json("{\"handle\":\"" + HANDLE + "\",\"sort\":\"count\"}"));
        assertEquals(Arrays.asList("minecraft:diamond", "minecraft:coal@2", "minecraft:coal"), itemKeys(asc));
        assertEquals(Arrays.asList("fluid:water", "fluid:lava"), fluidKeys(asc));
        assertTokens(
            asc.getAsJsonArray("items"),
            "minecraft:diamond*5+|Diamond",
            "minecraft:coal@2*7!" + charcoalDigest() + "|Charcoal",
            "minecraft:coal*30|Coal");
        assertTokens(asc.getAsJsonArray("fluids"), "~water*1500|Water", "~lava*2000+|Lava");

        JsonObject desc = service.list(json("{\"handle\":\"" + HANDLE + "\",\"sort\":\"countDesc\"}"));
        assertEquals(Arrays.asList("minecraft:coal", "minecraft:coal@2", "minecraft:diamond"), itemKeys(desc));
        assertEquals(Arrays.asList("fluid:lava", "fluid:water"), fluidKeys(desc));
    }

    @Test
    public void pagingUsesDecimalOffsetAndNbtMapFlag() {
        StorageQueryAdapter service = serviceWith(fixture());
        JsonObject first = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2}"));
        assertEquals(Arrays.asList("minecraft:coal", "minecraft:coal@2"), itemKeys(first));
        assertEquals(
            0,
            first.getAsJsonArray("fluids")
                .size());
        assertEquals(
            5,
            first.get("matched")
                .getAsInt());
        assertEquals(
            "2",
            first.get("nextCursor")
                .getAsString());

        JsonObject second = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"2\"}"));
        assertEquals(Arrays.asList("minecraft:diamond"), itemKeys(second));
        assertEquals(Arrays.asList("fluid:lava"), fluidKeys(second));
        assertEquals(
            "4",
            second.get("nextCursor")
                .getAsString());

        JsonObject third = service
            .list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"4\",\"nbt\":true}"));
        assertEquals(
            0,
            third.getAsJsonArray("items")
                .size());
        assertEquals(Arrays.asList("fluid:water"), fluidKeys(third));
        assertFalse(third.has("nextCursor"));
        assertFalse(third.has("nbt"));

        JsonObject withNbt = service.list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"charcoal\",\"nbt\":true}"));
        assertTokens(withNbt.getAsJsonArray("items"), "minecraft:coal@2*7!" + charcoalDigest() + "|Charcoal");
        JsonObject nbt = withNbt.getAsJsonObject("nbt");
        assertEquals(
            1,
            nbt.entrySet()
                .size());
        assertEquals(charcoalNbt(), nbt.getAsJsonObject("minecraft:coal@2!" + charcoalDigest()));
        assertEquals(
            "compound",
            nbt.getAsJsonObject("minecraft:coal@2!" + charcoalDigest())
                .get("type")
                .getAsString());

        JsonObject nbtWithoutEntries = service
            .list(json("{\"handle\":\"" + HANDLE + "\",\"query\":\"diamond\",\"nbt\":true}"));
        assertTokens(nbtWithoutEntries.getAsJsonArray("items"), "minecraft:diamond*5+|Diamond");
        assertFalse(nbtWithoutEntries.has("nbt"));

        JsonObject pastEnd = service.list(json("{\"handle\":\"" + HANDLE + "\",\"limit\":2,\"cursor\":\"10\"}"));
        assertEquals(
            0,
            pastEnd.getAsJsonArray("items")
                .size());
        assertEquals(
            0,
            pastEnd.getAsJsonArray("fluids")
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
        assertTokens(result.getAsJsonArray("items"), "a:b*30+|B", "a:c*9223372036854775807|C");
        assertEquals(
            0,
            result.getAsJsonArray("fluids")
                .size());
    }

    @Test
    public void storageListPrefersDisplayZhAndFallsBackToDisplay() throws Exception {
        ItemLookup lookup = new ItemLookup(
            ItemNameIndex.parse(
                "Item Name,Item meta,Has NBT,Display Name\n" + "minecraft:coal,0,false,煤\n"
                    + "minecraft:coal,2,true,木炭\n"),
            OreDictionaryLookup.NONE,
            ItemRegistryLookup.NONE);
        StorageQueryAdapter service = serviceWith(fixture(), lookup);
        JsonObject result = service.list(json("{\"handle\":\"" + HANDLE + "\"}"));
        assertTokens(
            result.getAsJsonArray("items"),
            "minecraft:coal*30|煤",
            "minecraft:coal@2*7!" + charcoalDigest() + "|木炭",
            "minecraft:diamond*5+|Diamond");
        assertTokens(result.getAsJsonArray("fluids"), "~lava*2000+|Lava", "~water*1500|Water");
    }

    @Test
    public void storageListDerivesDigestFromNbtWhenMissingAndOmitsEmptyNbtMap() {
        JsonObject nbt = charcoalNbt();
        String digest = NbtJson.digest(nbt);
        List<AeStoredResource> items = new ArrayList<AeStoredResource>();
        items.add(AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", nbt, ""), 1L, false));
        StorageQueryAdapter service = serviceWith(
            new AeStorageSnapshot(items, Collections.<AeStoredResource>emptyList()));

        JsonObject plain = service.list(json("{\"handle\":\"" + HANDLE + "\"}"));
        assertTokens(plain.getAsJsonArray("items"), "minecraft:coal!" + digest + "|Coal");
        assertEquals(
            0,
            plain.getAsJsonArray("fluids")
                .size());
        assertIntArray(plain.getAsJsonArray("totalTypes"), 1, 0);
        assertFalse(plain.has("nbt"));

        JsonObject withNbt = service.list(json("{\"handle\":\"" + HANDLE + "\",\"nbt\":true}"));
        assertTokens(withNbt.getAsJsonArray("items"), "minecraft:coal!" + digest + "|Coal");
        assertEquals(
            nbt,
            withNbt.getAsJsonObject("nbt")
                .getAsJsonObject("minecraft:coal!" + digest));

        List<AeStoredResource> digestOnly = new ArrayList<AeStoredResource>();
        digestOnly
            .add(AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", null, "deadbeef"), 2L, false));
        JsonObject digestOnlyResult = serviceWith(
            new AeStorageSnapshot(digestOnly, Collections.<AeStoredResource>emptyList()))
                .list(json("{\"handle\":\"" + HANDLE + "\",\"nbt\":true}"));
        assertTokens(digestOnlyResult.getAsJsonArray("items"), "minecraft:coal*2!deadbeef|Coal");
        assertFalse(digestOnlyResult.has("nbt"));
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
            3,
            capped.getAsJsonArray("items")
                .size());
        assertEquals(
            2,
            capped.getAsJsonArray("fluids")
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
