package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class FluidTransferTest {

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

    private static List<FluidPortAccess> ports(FluidPortAccess... values) {
        return new ArrayList<FluidPortAccess>(Arrays.asList(values));
    }

    @Test
    public void selectFluidPortsByPortRoleAndDefaults() {
        FakeContainer tank = new FakeContainer("c-tank", "machine", "Tank", new Pos(0, 1, 2, 3));
        FakeFluidPort in = new FakeFluidPort("c-tank", 0, Roles.INPUT, "input tank", 1000, water(200));
        FakeFluidPort out = new FakeFluidPort("c-tank", 1, Roles.OUTPUT, "output tank", 1000, lava(100));
        tank.addFluidPort(in)
            .addFluidPort(out);

        List<FluidPortAccess> byPort = TransferService.selectFluidPorts(tank, FluidSelector.byPort("c-tank", 1));
        assertEquals(1, byPort.size());
        assertEquals(out, byPort.get(0));

        List<FluidPortAccess> inputs = TransferService
            .selectFluidPorts(tank, FluidSelector.byRole("c-tank", Roles.INPUT));
        assertEquals(1, inputs.size());
        assertEquals(in, inputs.get(0));

        assertEquals(
            2,
            TransferService.selectFluidPorts(tank, FluidSelector.all("c-tank"))
                .size());
        assertEquals(
            2,
            TransferService.selectFluidPorts(tank, new FluidSelector("c-tank", null, Roles.ALL))
                .size());
        assertEquals(
            0,
            TransferService.selectFluidPorts(tank, FluidSelector.byRole("c-tank", Roles.STORAGE))
                .size());

        assertRpcCode(-32602, () -> TransferService.selectFluidPorts(tank, FluidSelector.byPort("c-tank", 7)));
        assertRpcCode(-32602, () -> TransferService.selectFluidPorts(tank, FluidSelector.byPort("c-tank", -1)));
        assertRpcCode(-32602, () -> TransferService.selectFluidPorts(tank, FluidSelector.byRole("c-tank", "bogus")));
    }

    @Test
    public void moveFluidTransfersAggregatesRespectsCapacityAndCount() {
        FakeFluidPort src = new FakeFluidPort("c-src", 0, Roles.STORAGE, "src", 1000, water(800));
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "dst", 500, null);

        FluidTransferResult partial = TransferService.moveFluid(ports(src), ports(dst), null, 100, false);
        assertEquals(100, partial.moved);
        assertEquals("water", partial.fluid.fluid);
        assertEquals(100, partial.fluid.amount);
        assertEquals(400, partial.toCapacityLeft);
        assertEquals(700, src.stack.amount);
        assertEquals(100, dst.stack.amount);
        assertEquals(1, src.drainCalls);
        assertEquals(1, dst.fillCalls);
        assertEquals(1, src.simulateDrainCalls);
        assertEquals(1, dst.simulateFillCalls);

        FakeFluidPort src2 = new FakeFluidPort("c-src2", 0, Roles.STORAGE, "src2", 1000, water(500));
        FakeFluidPort dst2 = new FakeFluidPort("c-dst2", 0, Roles.STORAGE, "dst2", 400, null);
        FluidTransferResult capped = TransferService.moveFluid(ports(src2), ports(dst2), "water", 1000, false);
        assertEquals(400, capped.moved);
        assertEquals(0, capped.toCapacityLeft);
        assertEquals(100, src2.stack.amount);
        assertEquals(400, dst2.stack.amount);

        FakeFluidPort srcA = new FakeFluidPort("c-a", 0, Roles.STORAGE, "a", 1000, water(300));
        FakeFluidPort srcB = new FakeFluidPort("c-b", 0, Roles.STORAGE, "b", 1000, water(200));
        FakeFluidPort dstA = new FakeFluidPort("c-da", 0, Roles.STORAGE, "da", 100, water(50));
        FakeFluidPort dstB = new FakeFluidPort("c-db", 0, Roles.STORAGE, "db", 1000, null);
        FluidTransferResult agg = TransferService
            .moveFluid(ports(srcA, srcB), ports(dstA, dstB), null, Integer.MAX_VALUE, false);
        assertEquals(500, agg.moved);
        assertNull(srcA.stack);
        assertNull(srcB.stack);
        assertEquals(100, dstA.stack.amount);
        assertEquals(450, dstB.stack.amount);
        assertEquals(550, agg.toCapacityLeft);

        JsonObject json = agg.toJson();
        assertEquals(
            500,
            json.get("moved")
                .getAsInt());
        assertEquals(
            "water",
            json.getAsJsonObject("fluid")
                .get("fluid")
                .getAsString());
        assertEquals(
            500,
            json.getAsJsonObject("fluid")
                .get("amount")
                .getAsInt());
        assertFalse(
            json.get("dryRun")
                .getAsBoolean());
    }

    @Test
    public void moveFluidMatchesQueriesAndMovesSingleFluidType() {
        FakeFluidPort srcWater = new FakeFluidPort("c-srcw", 0, Roles.STORAGE, "w", 1000, water(300));
        FakeFluidPort srcLava = new FakeFluidPort("c-srcl", 0, Roles.STORAGE, "l", 1000, lava(200));
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "d", 1000, null);

        FluidTransferResult first = TransferService
            .moveFluid(ports(srcWater, srcLava), ports(dst), null, Integer.MAX_VALUE, false);
        assertEquals(300, first.moved);
        assertEquals("water", first.fluid.fluid);
        assertEquals(200, srcLava.stack.amount);
        assertEquals(300, dst.stack.amount);

        FakeFluidPort dst2 = new FakeFluidPort("c-dst2", 0, Roles.STORAGE, "d2", 1000, null);
        FluidTransferResult byName = TransferService.moveFluid(
            ports(
                new FakeFluidPort("c-srcw2", 0, Roles.STORAGE, "w2", 1000, water(100)),
                new FakeFluidPort("c-srcl2", 0, Roles.STORAGE, "l2", 1000, lava(250))),
            ports(dst2),
            "LAVA",
            Integer.MAX_VALUE,
            false);
        assertEquals(250, byName.moved);
        assertEquals("lava", byName.fluid.fluid);
        assertEquals("lava", dst2.stack.fluid);

        FakeFluidPort dst3 = new FakeFluidPort("c-dst3", 0, Roles.STORAGE, "d3", 1000, null);
        FluidTransferResult byDisplay = TransferService.moveFluid(
            ports(new FakeFluidPort("c-s3", 0, Roles.STORAGE, "s3", 1000, new FluidStackData("oil", 70, "Heavy Oil"))),
            ports(dst3),
            "heavy",
            Integer.MAX_VALUE,
            false);
        assertEquals(70, byDisplay.moved);
        assertEquals("oil", dst3.stack.fluid);

        FluidTransferResult none = TransferService.moveFluid(
            ports(new FakeFluidPort("c-s4", 0, Roles.STORAGE, "s4", 1000, water(10))),
            ports(new FakeFluidPort("c-d4", 0, Roles.STORAGE, "d4", 1000, null)),
            "lava",
            Integer.MAX_VALUE,
            false);
        assertEquals(0, none.moved);
        assertEquals(0, none.fluid.amount);
        assertEquals("lava", none.fluid.fluid);
    }

    @Test
    public void dryRunAndIncompatibleFluidLaunchesNoWrites() {
        FakeFluidPort src = new FakeFluidPort("c-src", 0, Roles.STORAGE, "src", 1000, water(300));
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "dst", 1000, null);
        FluidTransferResult dry = TransferService.moveFluid(ports(src), ports(dst), "water", 250, true);
        assertEquals(250, dry.moved);
        assertTrue(dry.dryRun);
        assertEquals("water", src.stack.fluid);
        assertEquals(300, src.stack.amount);
        assertNull(dst.stack);
        assertEquals(0, src.drainCalls);
        assertEquals(0, dst.fillCalls);
        assertEquals(1, src.simulateDrainCalls);
        assertEquals(1, dst.simulateFillCalls);

        FakeFluidPort src2 = new FakeFluidPort("c-src2", 0, Roles.STORAGE, "s2", 1000, water(300));
        FakeFluidPort dstLava = new FakeFluidPort("c-dst2", 0, Roles.STORAGE, "d2", 1000, lava(100));
        FluidTransferResult incompatible = TransferService
            .moveFluid(ports(src2), ports(dstLava), "water", Integer.MAX_VALUE, false);
        assertEquals(0, incompatible.moved);
        assertEquals(300, src2.stack.amount);
        assertEquals(100, dstLava.stack.amount);
        assertEquals("lava", dstLava.stack.fluid);
        assertEquals(0, src2.drainCalls);
        assertEquals(0, dstLava.fillCalls);
    }

    @Test
    public void samePortSelfTransferIsNoOpAndPermissionsAreRespected() {
        FakeFluidPort port = new FakeFluidPort("c-self", 0, Roles.STORAGE, "p", 1000, water(100));
        FluidTransferResult self = TransferService.moveFluid(ports(port), ports(port), null, Integer.MAX_VALUE, false);
        assertEquals(0, self.moved);
        assertEquals(100, port.stack.amount);
        assertEquals(0, port.drainCalls);
        assertEquals(0, port.fillCalls);

        FakeFluidPort lockedSrc = new FakeFluidPort("c-lsrc", 0, Roles.STORAGE, "s", 1000, water(100))
            .extractable(false);
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "d", 1000, null);
        assertEquals(0, TransferService.moveFluid(ports(lockedSrc), ports(dst), null, Integer.MAX_VALUE, false).moved);

        FakeFluidPort src = new FakeFluidPort("c-src", 0, Roles.STORAGE, "s", 1000, water(100));
        FakeFluidPort lockedDst = new FakeFluidPort("c-ld", 0, Roles.STORAGE, "d", 1000, null).insertable(false);
        assertEquals(0, TransferService.moveFluid(ports(src), ports(lockedDst), null, Integer.MAX_VALUE, false).moved);
        assertEquals(0, src.drainCalls);
    }

    @Test
    public void applyFailureRollsBackDrainedFluid() {
        FakeFluidPort src = new FakeFluidPort("c-src", 0, Roles.STORAGE, "s", 1000, water(100));
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "d", 1000, null);
        dst.failNextApplyFill = true;
        try {
            TransferService.moveFluid(ports(src), ports(dst), null, 50, false);
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("fill boom"));
        }
        assertNotNull(src.stack);
        assertEquals(100, src.stack.amount);
        assertNull(dst.stack);
    }

    @Test
    public void partialTargetAcceptanceRefundsRemainderAndReportsActualMoved() {
        FakeFluidPort src = new FakeFluidPort("c-src", 0, Roles.STORAGE, "src", 1000, water(1000));
        FakeFluidPort dst = new FakeFluidPort("c-dst", 0, Roles.STORAGE, "dst", 1000, null);
        dst.applyFillLimit = 600;

        FluidTransferResult result = TransferService.moveFluid(ports(src), ports(dst), "water", 1000, false);

        assertEquals(600, result.moved);
        assertEquals(600, result.fluid.amount);
        assertEquals(400, src.stack.amount);
        assertEquals(600, dst.stack.amount);
    }

    @Test
    public void transferServiceOpensHandlesAndValidates() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = new FakeContainer("c-src", "container", "Src", new Pos(0, 0, 0, 0));
        src.addFluidPort(new FakeFluidPort("c-src", 0, Roles.STORAGE, "tank", 1000, water(500)));
        FakeContainer dst = new FakeContainer("c-dst", "container", "Dst", new Pos(0, 1, 0, 0));
        dst.addFluidPort(new FakeFluidPort("c-dst", 0, Roles.STORAGE, "tank", 1000, null));
        gw.add(src)
            .add(dst);
        gw.markNotLoaded("c-gone");
        TransferService service = new TransferService(gw, ItemLookup.empty());

        FluidTransferResult moved = service
            .transferFluid(FluidSelector.byPort("c-src", 0), FluidSelector.all("c-dst"), "water", 200, false);
        assertEquals(200, moved.moved);
        assertEquals(300, ((FakeFluidPort) src.fluidPorts.get(0)).stack.amount);
        assertEquals(200, ((FakeFluidPort) dst.fluidPorts.get(0)).stack.amount);

        gw.openCalls = 0;
        FluidTransferResult self = service
            .transferFluid(FluidSelector.all("c-dst"), FluidSelector.all("c-dst"), null, 10, true);
        assertEquals(0, self.moved);
        assertEquals(1, gw.openCalls);

        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> service.transferFluid(FluidSelector.all("c-nope"), FluidSelector.all("c-dst"), null, 1, false));
        assertTeaCode(
            ErrorCodes.NOT_LOADED,
            () -> service.transferFluid(FluidSelector.all("c-src"), FluidSelector.all("c-gone"), null, 1, false));
        assertRpcCode(
            -32602,
            () -> service.transferFluid(FluidSelector.byPort("c-src", 9), FluidSelector.all("c-dst"), null, 1, false));
    }

    @Test
    public void containerApiFluidModeJsonAndValidation() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = new FakeContainer("c-src", "container", "Src", new Pos(0, 0, 0, 0));
        src.addFluidPort(new FakeFluidPort("c-src", 0, Roles.STORAGE, "tank", 1000, water(400)));
        FakeContainer dst = new FakeContainer("c-dst", "container", "Dst", new Pos(0, 1, 0, 0));
        dst.addFluidPort(new FakeFluidPort("c-dst", 0, Roles.STORAGE, "tank", 1000, null));
        gw.add(src)
            .add(dst);
        ContainerApi api = new ContainerApi(gw, ItemLookup.empty());

        JsonObject result = api.transfer(
            TestData.json(
                "{\"from\":{\"handle\":\"c-src\",\"port\":0},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\",\"count\":150}"));
        assertEquals(
            150,
            result.get("moved")
                .getAsInt());
        assertFalse(
            result.get("dryRun")
                .getAsBoolean());
        JsonObject fluid = result.getAsJsonObject("fluid");
        assertEquals(
            "water",
            fluid.get("fluid")
                .getAsString());
        assertEquals(
            150,
            fluid.get("amount")
                .getAsInt());
        assertEquals(
            850,
            result.get("toCapacityLeft")
                .getAsInt());

        JsonObject dry = api.transfer(
            TestData.json(
                "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\",\"dryRun\":true,\"count\":\"max\"}"));
        assertEquals(
            250,
            dry.get("moved")
                .getAsInt());
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(250, ((FakeFluidPort) src.fluidPorts.get(0)).stack.amount);

        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\",\"item\":\"coal\"}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\",\"slot\":0,\"port\":0},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\"}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\",\"slot\":0},\"fluid\":\"water\"}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\",\"port\":-1},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\"}")));
        assertRpcCode(
            -32602,
            () -> api
                .transfer(TestData.json("{\"from\":{\"handle\":\"c-src\",\"port\":0},\"to\":{\"handle\":\"c-dst\"}}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData
                    .json("{\"from\":{\"handle\":\"c-src\",\"port\":0,\"slot\":0},\"to\":{\"handle\":\"c-dst\"}}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\",\"role\":\"bad\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\"}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json("{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":5}")));
        assertRpcCode(
            -32602,
            () -> api.transfer(
                TestData.json(
                    "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\",\"count\":0}")));
        assertRpcCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> api.transfer(
                TestData.json("{\"from\":{\"handle\":\"c-nope\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\"}")));
    }

    @Test
    public void inspectIncludesFluidPortsAndSearchSupportsFluidKind() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer tank = new FakeContainer("c-tank", "fluid", "Fluid Tank", new Pos(0, 4, 5, 6));
        tank.parts.clear();
        tank.addPart(new com.koracan.tea.model.PartInfo("c-tank", "Fluid Tank", "container"));
        tank.addFluidPort(new FakeFluidPort("c-tank", 0, Roles.STORAGE, "tank", 8000, water(4000)));
        tank.addFluidPort(new FakeFluidPort("c-tank", 1, Roles.OUTPUT, "out", 1000, null).insertable(false));
        FakeContainer chest = TestData.chest("c-chest", 0, 0, 64, 10, TestData.stack("minecraft:coal", 0, 1, "Coal"));
        gw.add(tank)
            .add(chest);
        ContainerService service = new ContainerService(gw, ItemLookup.empty());

        JsonObject inspect = service.inspect("c-tank", false);
        assertEquals(
            "fluid",
            inspect.get("kind")
                .getAsString());
        JsonArray fluidPorts = inspect.getAsJsonArray("fluidPorts");
        assertEquals(2, fluidPorts.size());
        JsonObject p0 = fluidPorts.get(0)
            .getAsJsonObject();
        assertEquals(
            "c-tank",
            p0.get("owner")
                .getAsString());
        assertEquals(
            0,
            p0.get("index")
                .getAsInt());
        assertEquals(
            "storage",
            p0.get("role")
                .getAsString());
        assertEquals(
            "tank",
            p0.get("label")
                .getAsString());
        assertEquals(
            8000,
            p0.get("capacity")
                .getAsInt());
        assertTrue(
            p0.get("canInsert")
                .getAsBoolean());
        assertTrue(
            p0.get("canExtract")
                .getAsBoolean());
        JsonObject f0 = p0.getAsJsonObject("fluid");
        assertEquals(
            "water",
            f0.get("fluid")
                .getAsString());
        assertEquals(
            4000,
            f0.get("amount")
                .getAsInt());
        assertEquals(
            "Water",
            f0.get("display")
                .getAsString());
        JsonObject p1 = fluidPorts.get(1)
            .getAsJsonObject();
        assertFalse(p1.has("fluid"));
        assertFalse(
            p1.get("canInsert")
                .getAsBoolean());
        assertEquals(
            1,
            p1.get("index")
                .getAsInt());

        JsonObject chestInspect = service.inspect("c-chest", false);
        assertEquals(
            0,
            chestInspect.getAsJsonArray("fluidPorts")
                .size());

        JsonObject fluidSearch = service.search(TestData.json("{\"kind\":\"fluid\"}"));
        JsonArray results = fluidSearch.getAsJsonArray("results");
        assertEquals(1, results.size());
        assertEquals(
            "c-tank",
            results.get(0)
                .getAsJsonObject()
                .get("handle")
                .getAsString());
        assertEquals(
            2,
            service.search(TestData.json("{\"kind\":\"any\"}"))
                .getAsJsonArray("results")
                .size());
        assertEquals(
            1,
            service.search(TestData.json("{\"kind\":\"fluid\",\"name\":\"tank\"}"))
                .getAsJsonArray("results")
                .size());
    }

    @Test
    public void inspectSkipsBrokenFluidPort() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer tank = new FakeContainer("c-broken", "fluid", "Broken", new Pos(0, 1, 1, 1));
        tank.addFluidPort(new FluidPortAccess() {

            @Override
            public String ownerHandle() {
                return "c-broken";
            }

            @Override
            public int index() {
                return 0;
            }

            @Override
            public String role() {
                return Roles.STORAGE;
            }

            @Override
            public String label() {
                return "bad";
            }

            @Override
            public int capacity() {
                throw new RuntimeException("capacity boom");
            }

            @Override
            public boolean canInsert() {
                return true;
            }

            @Override
            public boolean canExtract() {
                return true;
            }

            @Override
            public FluidStackData get() {
                throw new RuntimeException("get boom");
            }

            @Override
            public int fill(FluidStackData fluid, boolean simulate) {
                return 0;
            }

            @Override
            public FluidStackData drain(int maxAmount, boolean simulate) {
                return null;
            }
        });
        tank.addFluidPort(new FakeFluidPort("c-broken", 1, Roles.STORAGE, "ok", 100, water(1)));
        gw.add(tank);
        ContainerService service = new ContainerService(gw, ItemLookup.empty());
        JsonObject inspect = service.inspect("c-broken", false);
        JsonArray fluidPorts = inspect.getAsJsonArray("fluidPorts");
        assertEquals(1, fluidPorts.size());
        assertEquals(
            1,
            fluidPorts.get(0)
                .getAsJsonObject()
                .get("index")
                .getAsInt());
    }

    @Test
    public void jsonParamsLongParsingIsStrict() {
        JsonObject params = TestData.json(
            "{\"ok\":9223372036854775807,\"negative\":-5,\"fraction\":1.5,\"string\":\"12\",\"huge\":99999999999999999999}");
        assertEquals(Long.valueOf(Long.MAX_VALUE), JsonParams.optionalLong(params, "ok", "ok"));
        assertEquals(Long.valueOf(-5L), JsonParams.optionalLong(params, "negative", "negative"));
        assertNull(JsonParams.optionalLong(params, "missing", "missing"));
        assertEquals(Long.MAX_VALUE, JsonParams.requireLong(params, "ok", "ok"));
        assertRpcCode(-32602, () -> JsonParams.requireLong(params, "missing", "missing"));
        assertRpcCode(-32602, () -> JsonParams.optionalLong(params, "fraction", "fraction"));
        assertRpcCode(-32602, () -> JsonParams.optionalLong(params, "string", "string"));
        assertRpcCode(-32602, () -> JsonParams.optionalLong(params, "huge", "huge"));
        assertEquals(42L, JsonParams.asLong(new com.google.gson.JsonPrimitive(42), "x"));
    }
}
