package com.koracan.tea.ae.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class AeStorageMoveServiceTest {

    private static final String NET = "n-0000000000000001";
    private static final String CHEST = "c-chest";
    private static final String TANK = "c-tank";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static ItemStackData item(String name, int meta, int count, String display) {
        return new ItemStackData(name, meta, count, display == null ? "" : display, null, "");
    }

    private static ItemStackData coal(int count) {
        return item("minecraft:coal", 0, count, "Coal");
    }

    private static ItemStackData diamond(int count) {
        return item("minecraft:diamond", 0, count, "Diamond");
    }

    private static ItemStackData nbtCoal(int count) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("v", 1);
        JsonObject nbt = NbtJson.toJson(tag);
        String digest = NbtJson.digest(nbt);
        return new ItemStackData("minecraft:coal", 0, count, "Tagged Coal", nbt, digest);
    }

    private static String nbtDigest(ItemStackData data) {
        return data.nbtDigest;
    }

    private static FluidStackData water(int amount) {
        return new FluidStackData("water", amount, "Water");
    }

    private static FluidStackData lava(int amount) {
        return new FluidStackData("lava", amount, "Lava");
    }

    private static void assertRpcCode(int code, Runnable action) {
        try {
            action.run();
            fail("expected RpcException " + code);
        } catch (RpcException ex) {
            assertEquals(code, ex.code);
        }
    }

    private static void assertTeaCode(int code, Runnable action) {
        try {
            action.run();
            fail("expected TeaException " + code);
        } catch (TeaException ex) {
            assertEquals(code, ex.code);
        }
    }

    private static final class Fixture {

        final FakeStorageAccess ae = new FakeStorageAccess(NET);
        final FakeWorld world = new FakeWorld();
        final AeStorageMoveService service = new AeStorageMoveService(ae, world, ItemLookup.empty());
        final FakeWorldContainer chest = new FakeWorldContainer(CHEST, "chest", "Chest");
        final FakeWorldContainer tank = new FakeWorldContainer(TANK, "fluid", "Tank");

        Fixture() {
            world.add(chest);
            world.add(tank);
        }

        String extractItemJson(String extra) {
            return "{\"handle\":\"" + NET
                + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                + CHEST
                + "\"}"
                + (extra == null || extra.isEmpty() ? "" : "," + extra)
                + "}";
        }

        String extractFluidJson(String fluid, String extra) {
            return "{\"handle\":\"" + NET
                + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\""
                + fluid
                + "\"},\"to\":{\"handle\":\""
                + TANK
                + "\"}"
                + (extra == null || extra.isEmpty() ? "" : "," + extra)
                + "}";
        }

        String injectFromChestJson(String extra) {
            return "{\"handle\":\"" + NET
                + "\",\"from\":{\"handle\":\""
                + CHEST
                + "\"}"
                + (extra == null || extra.isEmpty() ? "" : "," + extra)
                + "}";
        }

        String injectFromTankJson(String extra) {
            return "{\"handle\":\"" + NET
                + "\",\"from\":{\"handle\":\""
                + TANK
                + "\"}"
                + (extra == null || extra.isEmpty() ? "" : "," + extra)
                + "}";
        }
    }

    @Test
    public void extractItemsMovesAcrossSlotsRespectsCapacityAndCount() {
        Fixture f = new Fixture();
        f.ae.addItem(coal(1), 100L);
        FakeWorldSlot s0 = f.chest.addSlot(0, Roles.STORAGE, 64, null);
        FakeWorldSlot s1 = f.chest.addSlot(1, Roles.STORAGE, 64, null);

        JsonObject result = f.service.extract(json(f.extractItemJson("")));
        assertEquals(
            100L,
            result.get("moved")
                .getAsLong());
        assertFalse(
            result.get("dryRun")
                .getAsBoolean());
        assertEquals(64, s0.get().count);
        assertEquals(36, s1.get().count);
        assertEquals(0L, f.ae.itemCount(coal(1)));
        assertEquals(1, f.ae.extractCalls);
        assertEquals(0, f.ae.injectCalls);

        Fixture f2 = new Fixture();
        f2.ae.addItem(coal(1), 100L);
        FakeWorldSlot t0 = f2.chest.addSlot(0, Roles.STORAGE, 64, null);
        JsonObject partial = f2.service.extract(json(f2.extractItemJson("\"count\":30")));
        assertEquals(
            30L,
            partial.get("moved")
                .getAsLong());
        assertEquals(30, t0.get().count);
        assertEquals(70L, f2.ae.itemCount(coal(1)));

        Fixture f3 = new Fixture();
        f3.ae.addItem(coal(1), 100L);
        FakeWorldSlot nearFull = f3.chest.addSlot(0, Roles.STORAGE, 64, coal(60));
        JsonObject capped = f3.service.extract(json(f3.extractItemJson("\"count\":\"max\"")));
        assertEquals(
            4L,
            capped.get("moved")
                .getAsLong());
        assertEquals(64, nearFull.get().count);
        assertEquals(96L, f3.ae.itemCount(coal(1)));
    }

    @Test
    public void extractItemsSupportsOwnerPartSlotSelection() {
        Fixture f = new Fixture();
        f.ae.addItem(coal(1), 20L);
        FakeWorldSlot partA = f.chest.addSlot(new FakeWorldSlot("c-part-a", 0, Roles.STORAGE, 64, null));
        FakeWorldSlot partB = f.chest.addSlot(new FakeWorldSlot("c-part-b", 0, Roles.STORAGE, 64, null));
        String request = "{\"handle\":\"" + NET
            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
            + CHEST
            + "\",\"owner\":\"c-part-b\",\"slot\":0},\"count\":10}";

        JsonObject result = f.service.extract(json(request));
        assertEquals(
            10L,
            result.get("moved")
                .getAsLong());
        assertNull(partA.get());
        assertNotNull(partB.get());
        assertEquals(10, partB.get().count);
        assertRpcCode(
            -32602,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\",\"owner\":\"c-nope\",\"slot\":0}}")));
    }

    @Test
    public void extractItemsMatchesExactNbtKeyAndPreservesNbt() {
        Fixture f = new Fixture();
        ItemStackData tagged = nbtCoal(1);
        f.ae.addItem(coal(1), 5L);
        f.ae.addItem(tagged, 10L);
        FakeWorldSlot slot = f.chest.addSlot(0, Roles.STORAGE, 64, null);
        String request = "{\"handle\":\"" + NET
            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\",\"nbtDigest\":\""
            + nbtDigest(tagged)
            + "\"},\"to\":{\"handle\":\""
            + CHEST
            + "\"},\"count\":4}";

        JsonObject result = f.service.extract(json(request));
        assertEquals(
            4L,
            result.get("moved")
                .getAsLong());
        assertEquals(5L, f.ae.itemCount(coal(1)));
        assertEquals(6L, f.ae.itemCount(tagged));
        ItemStackData moved = slot.get();
        assertNotNull(moved);
        assertEquals("minecraft:coal", moved.item);
        assertEquals(4, moved.count);
        assertEquals(nbtDigest(tagged), moved.nbtDigest);
        assertEquals(tagged.nbt, moved.nbt);
        assertEquals("Tagged Coal", moved.display);
    }

    @Test
    public void extractItemsDryRunAndNoCapacityNeverMutate() {
        Fixture f = new Fixture();
        f.ae.addItem(coal(1), 100L);
        FakeWorldSlot s0 = f.chest.addSlot(0, Roles.STORAGE, 64, null);
        FakeWorldSlot s1 = f.chest.addSlot(1, Roles.STORAGE, 64, null);

        JsonObject dry = f.service.extract(json(f.extractItemJson("\"dryRun\":true,\"count\":80")));
        assertEquals(
            80L,
            dry.get("moved")
                .getAsLong());
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(100L, f.ae.itemCount(coal(1)));
        assertEquals(0, f.ae.extractCalls);
        assertEquals(0, f.ae.injectCalls);
        assertEquals(1, f.ae.simulateExtractCalls);
        assertNull(s0.get());
        assertNull(s1.get());
        assertEquals(0, s0.setCalls);
        assertEquals(0, s1.setCalls);

        Fixture f2 = new Fixture();
        f2.ae.addItem(coal(1), 100L);
        FakeWorldSlot full = f2.chest.addSlot(0, Roles.STORAGE, 64, diamond(10));
        JsonObject blocked = f2.service.extract(json(f2.extractItemJson("")));
        assertEquals(
            0L,
            blocked.get("moved")
                .getAsLong());
        assertFalse(
            blocked.get("dryRun")
                .getAsBoolean());
        assertEquals(100L, f2.ae.itemCount(coal(1)));
        assertEquals(0, f2.ae.extractCalls);
        assertEquals(0, full.setCalls);
        assertEquals("minecraft:diamond", full.get().item);
    }

    @Test
    public void extractItemsCompensatesWhenWorldWriteFails() {
        Fixture f = new Fixture();
        f.ae.addItem(coal(1), 100L);
        FakeWorldSlot s0 = f.chest.addSlot(0, Roles.STORAGE, 64, null);
        FakeWorldSlot s1 = f.chest.addSlot(1, Roles.STORAGE, 64, null);
        s1.failOnceOnSet(new RuntimeException("slot boom"), false);

        try {
            f.service.extract(json(f.extractItemJson("")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("slot boom"));
        }
        assertEquals(100L, f.ae.itemCount(coal(1)));
        assertNull(s0.get());
        assertNull(s1.get());
        assertEquals(1, f.ae.extractCalls);
        assertEquals(1, f.ae.injectCalls);
    }

    @Test
    public void extractFluidsMovesAcrossPortsRespectsCapacityCountAndCompatibility() {
        Fixture f = new Fixture();
        f.ae.addFluid(water(1), 2000L);
        FakeWorldFluidPort p0 = f.tank.addFluidPort(0, Roles.STORAGE, 500, null);
        FakeWorldFluidPort p1 = f.tank.addFluidPort(1, Roles.STORAGE, 500, null);

        JsonObject result = f.service.extract(json(f.extractFluidJson("water", "\"count\":\"max\"")));
        assertEquals(
            1000L,
            result.get("moved")
                .getAsLong());
        assertFalse(
            result.get("dryRun")
                .getAsBoolean());
        assertEquals(500, p0.get().amount);
        assertEquals(500, p1.get().amount);
        assertEquals(1000L, f.ae.fluidCount("water"));
        assertEquals(1, f.ae.extractCalls);

        Fixture partial = new Fixture();
        partial.ae.addFluid(water(1), 500L);
        FakeWorldFluidPort nearFull = partial.tank.addFluidPort(0, Roles.STORAGE, 1000, water(900));
        JsonObject capped = partial.service.extract(json(partial.extractFluidJson("water", "")));
        assertEquals(
            100L,
            capped.get("moved")
                .getAsLong());
        assertEquals(1000, nearFull.get().amount);
        assertEquals(400L, partial.ae.fluidCount("water"));

        Fixture blocked = new Fixture();
        blocked.ae.addFluid(water(1), 500L);
        FakeWorldFluidPort lavaPort = blocked.tank.addFluidPort(0, Roles.STORAGE, 1000, lava(100));
        JsonObject none = blocked.service.extract(json(blocked.extractFluidJson("water", "\"count\":250")));
        assertEquals(
            0L,
            none.get("moved")
                .getAsLong());
        assertEquals(500L, blocked.ae.fluidCount("water"));
        assertEquals(0, blocked.ae.extractCalls);
        assertEquals(100, lavaPort.get().amount);
    }

    @Test
    public void extractFluidsDryRunAndCompensationOnFillFailure() {
        Fixture f = new Fixture();
        f.ae.addFluid(water(1), 500L);
        FakeWorldFluidPort port = f.tank.addFluidPort(0, Roles.STORAGE, 1000, null);
        JsonObject dry = f.service.extract(json(f.extractFluidJson("water", "\"dryRun\":true,\"count\":200")));
        assertEquals(
            200L,
            dry.get("moved")
                .getAsLong());
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertNull(port.get());
        assertEquals(0, port.fillCalls);
        assertEquals(1, port.simulateFillCalls);
        assertEquals(0, f.ae.extractCalls);
        assertEquals(0, f.ae.injectCalls);
        assertEquals(500L, f.ae.fluidCount("water"));

        port.failNextApplyFill = true;
        try {
            f.service.extract(json(f.extractFluidJson("water", "\"count\":100")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("fill boom"));
        }
        assertEquals(500L, f.ae.fluidCount("water"));
        assertNull(port.get());
        assertEquals(1, f.ae.extractCalls);
        assertEquals(1, f.ae.injectCalls);
    }

    @Test
    public void extractFluidsRollsBackEarlierFillsOnLaterFailure() {
        Fixture f = new Fixture();
        f.ae.addFluid(water(1), 500L);
        FakeWorldFluidPort p0 = f.tank.addFluidPort(0, Roles.STORAGE, 300, null);
        FakeWorldFluidPort p1 = f.tank.addFluidPort(1, Roles.STORAGE, 300, null);
        p1.failNextApplyFill = true;
        try {
            f.service.extract(json(f.extractFluidJson("water", "")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
        }
        assertNull(p0.get());
        assertNull(p1.get());
        assertEquals(1, p0.drainCalls);
        assertEquals(500L, f.ae.fluidCount("water"));
        assertEquals(1, f.ae.injectCalls);
    }

    @Test
    public void injectItemsTransfersSlotsWithFilterCapacityAndDryRun() {
        Fixture f = new Fixture();
        FakeWorldSlot coalSlot = f.chest.addSlot(0, Roles.STORAGE, 64, coal(64));
        FakeWorldSlot diamondSlot = f.chest.addSlot(1, Roles.STORAGE, 64, diamond(10));
        JsonObject dry = f.service.inject(json(f.injectFromChestJson("\"dryRun\":true")));
        assertEquals(
            74L,
            dry.get("moved")
                .getAsLong());
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(64, coalSlot.get().count);
        assertEquals(10, diamondSlot.get().count);
        assertEquals(0, f.ae.injectCalls);
        assertEquals(2, f.ae.simulateInjectCalls);
        assertEquals(0L, f.ae.itemCount(coal(1)));

        JsonObject all = f.service.inject(json(f.injectFromChestJson("\"count\":\"max\"")));
        assertEquals(
            74L,
            all.get("moved")
                .getAsLong());
        assertNull(coalSlot.get());
        assertNull(diamondSlot.get());
        assertEquals(64L, f.ae.itemCount(coal(1)));
        assertEquals(10L, f.ae.itemCount(diamond(1)));
        assertEquals(2, f.ae.injectCalls);

        Fixture filtered = new Fixture();
        FakeWorldSlot fCoal = filtered.chest.addSlot(0, Roles.STORAGE, 64, coal(64));
        FakeWorldSlot fDiamond = filtered.chest.addSlot(1, Roles.STORAGE, 64, diamond(10));
        String filterJson = filtered
            .injectFromChestJson("\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"}");
        JsonObject filteredResult = filtered.service.inject(json(filterJson));
        assertEquals(
            64L,
            filteredResult.get("moved")
                .getAsLong());
        assertNull(fCoal.get());
        assertEquals(10, fDiamond.get().count);
        assertEquals(0L, filtered.ae.itemCount(diamond(1)));

        Fixture capped = new Fixture();
        capped.ae.injectLimit(coal(1), 20L);
        FakeWorldSlot cCoal = capped.chest.addSlot(0, Roles.STORAGE, 64, coal(64));
        JsonObject capResult = capped.service.inject(json(filterJsonWithHandle(capped, "minecraft:coal")));
        assertEquals(
            20L,
            capResult.get("moved")
                .getAsLong());
        assertEquals(44, cCoal.get().count);
        assertEquals(20L, capped.ae.itemCount(coal(1)));
    }

    private static String filterJsonWithHandle(Fixture f, String item) {
        return "{\"handle\":\"" + NET
            + "\",\"from\":{\"handle\":\""
            + CHEST
            + "\"},\"resource\":{\"kind\":\"item\",\"item\":\""
            + item
            + "\"}}";
    }

    @Test
    public void injectItemsPartialAeCapacityAcrossSlotsAndCompensationOnFailure() {
        Fixture f = new Fixture();
        f.ae.injectLimit(coal(1), 15L);
        FakeWorldSlot s0 = f.chest.addSlot(0, Roles.STORAGE, 64, coal(10));
        FakeWorldSlot s1 = f.chest.addSlot(1, Roles.STORAGE, 64, coal(10));
        JsonObject partial = f.service.inject(json(f.injectFromChestJson("")));
        assertEquals(
            15L,
            partial.get("moved")
                .getAsLong());
        assertNull(s0.get());
        assertEquals(5, s1.get().count);
        assertEquals(15L, f.ae.itemCount(coal(1)));
        assertEquals(2, f.ae.injectCalls);

        Fixture failed = new Fixture();
        FakeWorldSlot slot = failed.chest.addSlot(0, Roles.STORAGE, 64, coal(64));
        slot.failOnceOnSet(new RuntimeException("remove boom"), false);
        try {
            failed.service.inject(json(failed.injectFromChestJson("")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("remove boom"));
        }
        assertEquals(64, slot.get().count);
        assertEquals(0L, failed.ae.itemCount(coal(1)));
        assertEquals(1, failed.ae.extractCalls);

        Fixture aeFailure = new Fixture();
        FakeWorldSlot untouched = aeFailure.chest.addSlot(0, Roles.STORAGE, 64, coal(64));
        aeFailure.ae.failNextInject = new RuntimeException("inject boom");
        try {
            aeFailure.service.inject(json(aeFailure.injectFromChestJson("")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("inject boom"));
        }
        assertEquals(64, untouched.get().count);
        assertEquals(0L, aeFailure.ae.itemCount(coal(1)));
    }

    @Test
    public void injectFluidsTransfersPortsWithFilterCountCapacityAndDryRun() {
        Fixture f = new Fixture();
        FakeWorldFluidPort p0 = f.tank.addFluidPort(0, Roles.STORAGE, 1000, water(800));
        FakeWorldFluidPort p1 = f.tank.addFluidPort(1, Roles.STORAGE, 1000, lava(200));
        JsonObject dry = f.service.inject(json(f.injectFromTankJson("\"dryRun\":true")));
        assertEquals(
            1000L,
            dry.get("moved")
                .getAsLong());
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(800, p0.get().amount);
        assertEquals(200, p1.get().amount);
        assertEquals(0, f.ae.injectCalls);
        assertEquals(2, f.ae.simulateInjectCalls);
        assertEquals(0L, f.ae.fluidCount("water"));

        JsonObject all = f.service.inject(json(f.injectFromTankJson("")));
        assertEquals(
            1000L,
            all.get("moved")
                .getAsLong());
        assertNull(p0.get());
        assertNull(p1.get());
        assertEquals(800L, f.ae.fluidCount("water"));
        assertEquals(200L, f.ae.fluidCount("lava"));
        assertEquals(2, f.ae.injectCalls);

        Fixture filtered = new Fixture();
        FakeWorldFluidPort fWater = filtered.tank.addFluidPort(0, Roles.STORAGE, 1000, water(800));
        String lavaOnly = "{\"handle\":\"" + NET
            + "\",\"from\":{\"handle\":\""
            + TANK
            + "\"},\"resource\":{\"kind\":\"fluid\",\"fluid\":\"lava\"}}";
        JsonObject none = filtered.service.inject(json(lavaOnly));
        assertEquals(
            0L,
            none.get("moved")
                .getAsLong());
        assertEquals(800, fWater.get().amount);
        assertEquals(0, filtered.ae.simulateInjectCalls);
        assertEquals(0, filtered.ae.injectCalls);

        Fixture capped = new Fixture();
        capped.ae.injectLimitFluid("water", 100L);
        FakeWorldFluidPort cPort = capped.tank.addFluidPort(0, Roles.STORAGE, 1000, water(500));
        JsonObject capResult = capped.service
            .inject(json("{\"handle\":\"" + NET + "\",\"from\":{\"handle\":\"" + TANK + "\"}}"));
        assertEquals(
            100L,
            capResult.get("moved")
                .getAsLong());
        assertEquals(400, cPort.get().amount);
        assertEquals(100L, capped.ae.fluidCount("water"));

        Fixture composed = new Fixture();
        composed.tank.addFluidPort(0, Roles.STORAGE, 1000, water(300));
        composed.tank.addFluidPort(1, Roles.STORAGE, 1000, lava(200));
        JsonObject count = composed.service.inject(json(composed.injectFromTankJson("\"count\":350")));
        assertEquals(
            350L,
            count.get("moved")
                .getAsLong());
        assertEquals(300L, composed.ae.fluidCount("water"));
        assertEquals(50L, composed.ae.fluidCount("lava"));
    }

    @Test
    public void injectFluidsCompensatesWhenDrainFails() {
        Fixture f = new Fixture();
        FakeWorldFluidPort port = f.tank.addFluidPort(0, Roles.STORAGE, 1000, water(500));
        port.failNextApplyDrain = true;
        try {
            f.service.inject(json(f.injectFromTankJson("")));
            fail("expected TeaException");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("drain boom"));
        }
        assertEquals(500, port.get().amount);
        assertEquals(0L, f.ae.fluidCount("water"));
        assertEquals(1, f.ae.extractCalls);
    }

    @Test
    public void validationErrorsAndNoOpCases() {
        Fixture f = new Fixture();
        f.ae.addItem(coal(1), 10L);
        f.chest.addSlot(0, Roles.STORAGE, 64, null);

        assertRpcCode(-32602, () -> f.service.extract(null));
        assertRpcCode(-32602, () -> f.service.extract(json("{}")));
        assertRpcCode(
            -32602,
            () -> f.service.extract(json("{\"handle\":\"" + NET + "\",\"to\":{\"handle\":\"" + CHEST + "\"}}")));
        assertRpcCode(-32602, () -> f.service.extract(json(f.extractItemJson("\"count\":0"))));
        assertRpcCode(-32602, () -> f.service.extract(json(f.extractItemJson("\"count\":-1"))));
        assertRpcCode(-32602, () -> f.service.extract(json(f.extractItemJson("\"count\":\"bogus\""))));
        assertRpcCode(-32602, () -> f.service.extract(json(f.extractItemJson("\"count\":1.5"))));
        assertRpcCode(
            -32602,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\",\"port\":0}}")));
        assertRpcCode(
            -32602,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\"water\"},\"to\":{\"handle\":\""
                        + TANK
                        + "\",\"slot\":0}}")));
        assertRpcCode(
            -32602,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\",\"slot\":0,\"port\":0}}")));
        assertRpcCode(
            -32602,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\",\"role\":\"bogus\"}}")));
        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"n-ffffffffffffffff\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\"}}")));
        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> f.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\"c-nope\"}}")));

        assertRpcCode(-32602, () -> f.service.inject(null));
        assertRpcCode(-32602, () -> f.service.inject(json("{\"handle\":\"" + NET + "\"}")));
        assertRpcCode(
            -32602,
            () -> f.service.inject(
                json("{\"handle\":\"" + NET + "\",\"from\":{\"handle\":\"" + CHEST + "\",\"slot\":0,\"port\":0}}")));
        assertRpcCode(
            -32602,
            () -> f.service.inject(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"from\":{\"handle\":\""
                        + CHEST
                        + "\",\"port\":0},\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"}}")));
        assertRpcCode(
            -32602,
            () -> f.service.inject(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"from\":{\"handle\":\""
                        + CHEST
                        + "\",\"slot\":0},\"resource\":{\"kind\":\"fluid\",\"fluid\":\"water\"}}")));
        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> f.service
                .inject(json("{\"handle\":\"n-ffffffffffffffff\",\"from\":{\"handle\":\"" + CHEST + "\"}}")));

        Fixture loaded = new Fixture();
        loaded.ae.notLoaded();
        assertTeaCode(
            ErrorCodes.NOT_LOADED,
            () -> loaded.service.extract(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\""
                        + CHEST
                        + "\"}}")));

        Fixture missing = new Fixture();
        FakeWorldSlot slot = missing.chest.addSlot(0, Roles.STORAGE, 64, null);
        JsonObject zeroExtract = missing.service.extract(json(missing.extractItemJson("")));
        assertEquals(
            0L,
            zeroExtract.get("moved")
                .getAsLong());
        assertFalse(
            zeroExtract.get("dryRun")
                .getAsBoolean());
        assertEquals(0, missing.ae.extractCalls);
        assertEquals(0, slot.setCalls);

        Fixture emptyChest = new Fixture();
        emptyChest.chest.addSlot(0, Roles.STORAGE, 64, null);
        JsonObject zeroInject = emptyChest.service.inject(json(emptyChest.injectFromChestJson("")));
        assertEquals(
            0L,
            zeroInject.get("moved")
                .getAsLong());
        assertEquals(0, emptyChest.ae.injectCalls);

        Fixture emptyTank = new Fixture();
        emptyTank.tank.addFluidPort(0, Roles.STORAGE, 1000, null);
        JsonObject zeroFluid = emptyTank.service.inject(json(emptyTank.injectFromTankJson("")));
        assertEquals(
            0L,
            zeroFluid.get("moved")
                .getAsLong());
        assertEquals(0, emptyTank.ae.injectCalls);
    }
}
