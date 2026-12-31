package com.koracan.tea.ae.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class AePartConfigValidationTest {

    private static void assertError(FakePartConfigAccess fake, String node, String fields, int expectedCode) {
        String params = "{\"node\":\"" + node + "\"" + (fields.isEmpty() ? "" : "," + fields) + "}";
        try {
            new PartConfigServiceAdapter(fake).update(PartConfigFixtures.json(params));
            fail("expected error " + expectedCode + " for " + params);
        } catch (RpcException e) {
            assertEquals("for " + params, expectedCode, e.code);
        } catch (TeaException e) {
            assertEquals("for " + params, expectedCode, e.code);
        }
    }

    private static void assertInvalid(FakePartConfigAccess fake, String node, String fields) {
        assertError(fake, node, fields, -32602);
    }

    private static void assertUnsupported(FakePartConfigAccess fake, String node, String fields) {
        assertError(fake, node, fields, -32002);
    }

    @Test
    public void unsupportedCapabilityFieldsReturnUnsupported() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        String controller = PartConfigFixtures.CONTROLLER;
        assertUnsupported(fake, controller, "\"settings\":{\"BLOCK\":\"YES\"}");
        assertUnsupported(fake, controller, "\"priority\":1");
        assertUnsupported(fake, controller, "\"filterSlots\":[]");
        assertUnsupported(fake, controller, "\"oreFilter\":\"x\"");
        assertUnsupported(fake, controller, "\"levelEmitter\":{\"threshold\":1}");
        assertUnsupported(fake, PartConfigFixtures.INTERFACE, "\"oreFilter\":\"x\"");
        assertUnsupported(fake, PartConfigFixtures.INTERFACE, "\"levelEmitter\":{\"threshold\":1}");
        assertUnsupported(fake, PartConfigFixtures.LEVEL_EMITTER, "\"priority\":3");
        assertUnsupported(fake, PartConfigFixtures.ADVANCED_EMITTER, "\"priority\":3");
        assertUnsupported(fake, PartConfigFixtures.OTHER_DIM, "\"settings\":{\"BLOCK\":\"YES\"}");
        assertUnsupported(fake, PartConfigFixtures.OTHER_DIM, "\"filterSlots\":[]");
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void invalidSettingsPriorityAndOreFilterValuesAreInvalidParams() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        String node = PartConfigFixtures.INTERFACE;
        assertInvalid(fake, node, "\"settings\":\"x\"");
        assertInvalid(fake, node, "\"settings\":{\"UNKNOWN_SETTING\":\"YES\"}");
        assertInvalid(fake, node, "\"settings\":{\"BLOCK\":\"MAYBE\"}");
        assertInvalid(fake, node, "\"settings\":{\"BLOCK\":true}");
        assertInvalid(fake, node, "\"settings\":{\"BLOCK\":\"yes\"}");
        assertInvalid(fake, node, "\"priority\":\"3\"");
        assertInvalid(fake, node, "\"priority\":3.5");
        assertInvalid(fake, node, "\"priority\":true");
        assertInvalid(fake, PartConfigFixtures.STORAGE_BUS, "\"oreFilter\":5");
        assertInvalid(fake, PartConfigFixtures.STORAGE_BUS, "\"oreFilter\":true");
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void invalidFilterSlotShapesAndResourcesAreInvalidParams() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        String sb = PartConfigFixtures.STORAGE_BUS;
        assertInvalid(fake, sb, "\"filterSlots\":{}");
        assertInvalid(fake, sb, "\"filterSlots\":[null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[null,null,null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[\"minecraft:coal\",null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"bogus\",\"item\":\"a\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"meta\":-1},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"meta\":\"x\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"count\":0},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"count\":-1},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"count\":1.5},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"nbt\":\"x\"},null,null]");
        assertInvalid(
            fake,
            sb,
            "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"nbt\":{\"type\":\"bogus\",\"value\":1}},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"item\",\"item\":\"a\",\"nbtDigest\":\"abc\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":0},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":-5},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"kind\":\"fluid\",\"fluid\":\"\",\"amount\":5},null,null]");
        assertInvalid(
            fake,
            sb,
            "\"filterSlots\":[{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":\"x\"},null,null]");
        assertInvalid(fake, sb, "\"filterSlots\":[{\"item\":\"a\",\"fluid\":\"water\"},null,null]");
        assertInvalid(
            fake,
            sb,
            "\"filterSlots\":[null,null,{\"kind\":\"item\",\"item\":\"a\",\"nbt\":{\"type\":\"bogus\",\"value\":1}}]");
        assertInvalid(fake, PartConfigFixtures.LEVEL_EMITTER, "\"filterSlots\":[]");
        assertInvalid(fake, PartConfigFixtures.ADVANCED_EMITTER, "\"filterSlots\":[null]");
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void invalidLevelEmitterPatchesReturnUnsupportedOrInvalidParams() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        String basic = PartConfigFixtures.LEVEL_EMITTER;
        String advanced = PartConfigFixtures.ADVANCED_EMITTER;
        assertInvalid(fake, basic, "\"levelEmitter\":\"x\"");
        assertInvalid(fake, basic, "\"levelEmitter\":{\"threshold\":\"x\"}");
        assertInvalid(fake, basic, "\"levelEmitter\":{\"threshold\":1.5}");
        assertInvalid(fake, basic, "\"levelEmitter\":{\"bogus\":1}");
        assertUnsupported(fake, basic, "\"levelEmitter\":{\"slots\":[]}");
        assertUnsupported(fake, advanced, "\"levelEmitter\":{\"threshold\":5}");
        assertInvalid(fake, advanced, "\"levelEmitter\":\"x\"");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":{}}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[null]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":6,\"threshold\":1}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":-1}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":\"x\"}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0},{\"index\":0}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0,\"active\":\"yes\"}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0,\"inverted\":1}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0,\"threshold\":2.5}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0,\"foo\":1}]}");
        assertInvalid(fake, advanced, "\"levelEmitter\":{\"slots\":[{\"index\":0,\"threshold\":\"x\"}]}");
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void unknownTopLevelFieldsAndMissingNodeAreInvalidParams() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        assertInvalid(fake, PartConfigFixtures.INTERFACE, "\"bogus\":1");
        assertInvalid(fake, PartConfigFixtures.INTERFACE, "\"setings\":{}");
        try {
            new PartConfigServiceAdapter(fake).update(PartConfigFixtures.json("{}"));
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            new PartConfigServiceAdapter(fake).update(PartConfigFixtures.json("{\"node\":\"\"}"));
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            new PartConfigServiceAdapter(fake).update(PartConfigFixtures.json("{\"node\":3}"));
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void invalidPatchNeverAppliesEarlierValidFields() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        assertInvalid(fake, PartConfigFixtures.INTERFACE, "\"priority\":99,\"settings\":{\"BLOCK\":\"BOGUS\"}");
        assertInvalid(
            fake,
            PartConfigFixtures.INTERFACE,
            "\"settings\":{\"BLOCK\":\"YES\"},\"priority\":99,\"filterSlots\":[null]");
        assertUnsupported(fake, PartConfigFixtures.STORAGE_BUS, "\"priority\":44,\"levelEmitter\":{\"threshold\":5}");
        assertEquals(0, fake.appliedPatches.size());
        AePartSnapshot current = fake.current(PartConfigFixtures.INTERFACE);
        assertEquals(Integer.valueOf(3), current.priority);
        assertEquals("NO", current.settings.get("BLOCK"));
        assertEquals(Integer.valueOf(-5), fake.current(PartConfigFixtures.STORAGE_BUS).priority);
    }
}
