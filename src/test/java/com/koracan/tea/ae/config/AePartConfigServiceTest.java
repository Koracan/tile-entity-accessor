package com.koracan.tea.ae.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

public class AePartConfigServiceTest {

    private static AePartConfigService service(FakePartConfigAccess fake) {
        return new AePartConfigService(fake);
    }

    private static JsonObject update(FakePartConfigAccess fake, String paramsJson) {
        return service(fake).update(PartConfigFixtures.json(paramsJson));
    }

    @Test
    public void settingsUpdateAppliesAndReturnsFreshView() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.INTERFACE + "\",\"settings\":{\"BLOCK\":\"YES\"}}");
        assertEquals(
            "YES",
            result.getAsJsonObject("settings")
                .get("BLOCK")
                .getAsString());
        assertEquals(
            "NO",
            result.getAsJsonObject("settings")
                .get("SMART_BLOCK")
                .getAsString());
        assertEquals(1, fake.appliedPatches.size());
        assertEquals("YES", fake.lastPatch().settings.get("BLOCK"));
        assertEquals("YES", fake.current(PartConfigFixtures.INTERFACE).settings.get("BLOCK"));
        assertEquals(
            3,
            result.get("priority")
                .getAsInt());

        update(fake, "{\"node\":\"" + PartConfigFixtures.INTERFACE + "\",\"settings\":{}}");
        assertEquals(1, fake.appliedPatches.size());
    }

    @Test
    public void priorityUpdateAppliesAndReturnsFreshValue() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(fake, "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\",\"priority\":-12}");
        assertEquals(
            -12,
            result.get("priority")
                .getAsInt());
        assertEquals(1, fake.appliedPatches.size());
        assertEquals(Integer.valueOf(-12), fake.lastPatch().priority);
        assertEquals(Integer.valueOf(-12), fake.current(PartConfigFixtures.STORAGE_BUS).priority);
    }

    @Test
    public void filterSlotsFullReplacementAppliesItemsAndFluids() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS
                + "\",\"filterSlots\":[{\"item\":\"minecraft:coal\",\"meta\":2,\"count\":5},null,"
                + "{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":1500}]}");
        JsonArray slots = result.getAsJsonArray("filterSlots");
        assertEquals(3, slots.size());
        JsonObject item = slots.get(0)
            .getAsJsonObject();
        assertEquals(
            "item",
            item.get("kind")
                .getAsString());
        assertEquals(
            "minecraft:coal",
            item.get("item")
                .getAsString());
        assertEquals(
            2,
            item.get("meta")
                .getAsInt());
        assertEquals(
            5L,
            item.get("count")
                .getAsLong());
        assertTrue(
            slots.get(1)
                .isJsonNull());
        JsonObject fluid = slots.get(2)
            .getAsJsonObject();
        assertEquals(
            "fluid",
            fluid.get("kind")
                .getAsString());
        assertEquals(
            "water",
            fluid.get("fluid")
                .getAsString());
        assertEquals(
            1500L,
            fluid.get("amount")
                .getAsLong());

        assertEquals(1, fake.appliedPatches.size());
        AePartConfigPatch patch = fake.lastPatch();
        assertTrue(patch.hasFilterSlots);
        assertEquals(3, patch.filterSlots.size());
        assertEquals("filterSlots[0]", patch.filterSlots.get(0).path);
        assertEquals(
            "minecraft:coal",
            patch.filterSlots.get(0).spec.get("item")
                .getAsString());
        assertEquals(null, patch.filterSlots.get(1));
        assertEquals("filterSlots[2]", patch.filterSlots.get(2).path);
    }

    @Test
    public void filterSlotItemNbtRoundtripsIntoTypedResourceJson() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("v", 1);
        JsonObject nbt = NbtJson.toJson(tag);
        String digest = NbtJson.digest(nbt);
        JsonObject spec = new JsonObject();
        spec.addProperty("item", "minecraft:coal");
        spec.addProperty("meta", 2);
        spec.add("nbt", nbt);
        JsonArray slots = new JsonArray();
        slots.add(spec);
        slots.add(JsonNull.INSTANCE);
        slots.add(JsonNull.INSTANCE);
        JsonObject params = new JsonObject();
        params.addProperty("node", PartConfigFixtures.STORAGE_BUS);
        params.add("filterSlots", slots);

        JsonObject result = service(fake).update(params);
        JsonObject slot0 = result.getAsJsonArray("filterSlots")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "item",
            slot0.get("kind")
                .getAsString());
        assertEquals(
            "minecraft:coal",
            slot0.get("item")
                .getAsString());
        assertEquals(
            2,
            slot0.get("meta")
                .getAsInt());
        assertEquals(
            1L,
            slot0.get("count")
                .getAsLong());
        assertEquals(nbt, slot0.get("nbt"));
        assertEquals(
            digest,
            slot0.get("nbtDigest")
                .getAsString());
        assertTrue(
            result.getAsJsonArray("filterSlots")
                .get(1)
                .isJsonNull());
    }

    @Test
    public void oreFilterUpdateAndClear() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject updated = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\",\"oreFilter\":\"ingotGold\"}");
        assertEquals(
            "ingotGold",
            updated.get("oreFilter")
                .getAsString());
        assertTrue(fake.lastPatch().hasOreFilter);
        assertEquals("ingotGold", fake.lastPatch().oreFilter);

        JsonObject cleared = update(fake, "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\",\"oreFilter\":\"\"}");
        assertEquals(
            "",
            cleared.get("oreFilter")
                .getAsString());
        assertEquals(2, fake.appliedPatches.size());
    }

    @Test
    public void basicLevelEmitterThresholdUpdateKeepsStoredValue() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.LEVEL_EMITTER + "\",\"levelEmitter\":{\"threshold\":256}}");
        JsonObject emitter = result.getAsJsonObject("levelEmitter");
        assertEquals(
            256L,
            emitter.get("threshold")
                .getAsLong());
        assertEquals(
            12L,
            emitter.get("stored")
                .getAsLong());
        assertFalse(emitter.has("slots"));
        assertFalse(fake.lastPatch().levelEmitter.advanced);
        assertEquals(Long.valueOf(256L), fake.lastPatch().levelEmitter.threshold);
    }

    @Test
    public void advancedLevelEmitterSlotsUpdateOnlyRequestedFields() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.ADVANCED_EMITTER
                + "\",\"levelEmitter\":{\"slots\":[{\"index\":1,\"threshold\":55,\"active\":false,"
                + "\"inverted\":true}]}}");
        JsonArray slots = result.getAsJsonObject("levelEmitter")
            .getAsJsonArray("slots");
        assertEquals(6, slots.size());
        JsonObject slot0 = slots.get(0)
            .getAsJsonObject();
        assertEquals(
            100L,
            slot0.get("threshold")
                .getAsLong());
        assertTrue(
            slot0.get("active")
                .getAsBoolean());
        assertFalse(
            slot0.get("inverted")
                .getAsBoolean());
        JsonObject slot1 = slots.get(1)
            .getAsJsonObject();
        assertEquals(
            1,
            slot1.get("index")
                .getAsInt());
        assertEquals(
            55L,
            slot1.get("threshold")
                .getAsLong());
        assertFalse(
            slot1.get("active")
                .getAsBoolean());
        assertTrue(
            slot1.get("inverted")
                .getAsBoolean());
        assertEquals(
            1L,
            slot1.get("stored")
                .getAsLong());
        assertTrue(fake.lastPatch().levelEmitter.advanced);
        assertEquals(1, fake.lastPatch().levelEmitter.slots.size());
        AeLevelEmitterPatch.Slot change = fake.lastPatch().levelEmitter.slots.get(0);
        assertEquals(1, change.index);
        assertEquals(Long.valueOf(55L), change.threshold);
        assertEquals(Boolean.FALSE, change.active);
        assertEquals(Boolean.TRUE, change.inverted);
    }

    @Test
    public void noOpUpdateDoesNotApplyAndReturnsCurrentView() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(fake, "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\"}");
        assertEquals(
            "ingotIron",
            result.get("oreFilter")
                .getAsString());
        assertEquals(
            -5,
            result.get("priority")
                .getAsInt());
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void updateUnknownNodeThrowsUnknownHandleAndAppliesNothing() {
        final FakePartConfigAccess fake = PartConfigFixtures.fixture();
        try {
            update(fake, "{\"node\":\"p-missing\",\"priority\":1}");
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
        assertEquals(0, fake.appliedPatches.size());
    }

    @Test
    public void combinedPatchAppliesAllFieldsAndReturnsFreshSnapshot() {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        JsonObject result = update(
            fake,
            "{\"node\":\"" + PartConfigFixtures.STORAGE_BUS
                + "\",\"settings\":{\"ACCESS\":\"READ\"},\"priority\":20,"
                + "\"filterSlots\":[null,null,{\"kind\":\"fluid\",\"fluid\":\"lava\",\"amount\":10}],"
                + "\"oreFilter\":\"dust\"}");
        assertEquals(
            "READ",
            result.getAsJsonObject("settings")
                .get("ACCESS")
                .getAsString());
        assertEquals(
            20,
            result.get("priority")
                .getAsInt());
        assertEquals(
            "dust",
            result.get("oreFilter")
                .getAsString());
        assertTrue(
            result.getAsJsonArray("filterSlots")
                .get(0)
                .isJsonNull());
        assertEquals(
            "lava",
            result.getAsJsonArray("filterSlots")
                .get(2)
                .getAsJsonObject()
                .get("fluid")
                .getAsString());
        assertEquals(1, fake.appliedPatches.size());
        AePartConfigPatch patch = fake.lastPatch();
        assertNotNull(patch.settings);
        assertEquals("READ", patch.settings.get("ACCESS"));
        assertEquals(Integer.valueOf(20), patch.priority);
        assertEquals("dust", patch.oreFilter);
    }
}
