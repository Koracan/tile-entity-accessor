package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;

public class InspectCompactTest {

    private static FakeSlot emptySlot(String owner, int index, String role, int capacity, boolean canExtract,
        boolean canInsert, String label) {
        return new FakeSlot(owner, index, role, null).capacity(capacity)
            .extractable(canExtract)
            .insertable(canInsert)
            .label(label);
    }

    private static FakeContainer containerWithParts() {
        FakeContainer container = new FakeContainer("m-top", "machine", "Top", new Pos(0, 5, 6, 7));
        container.parts.clear();
        container.addPart(new PartInfo("p-a", "Part A", "part"));
        container.addPart(new PartInfo("p-b", "Part B", "part"));
        return container;
    }

    @Test
    public void compactSlotsOmitDefaultsAndResolveOwnerRefs() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer container = containerWithParts();
        container.addSlot(
            new FakeSlot("p-a", 0, Roles.STORAGE, TestData.stack("minecraft:coal", 2, 1, "Meta Coal")).label("slot 0"));
        container.addSlot(
            new FakeSlot(
                "p-b",
                1,
                Roles.INPUT,
                new ItemStackData("gregtech:gt.metaitem.01", 11305, 5, "Steel Ingot", null, "abc123")).capacity(16)
                    .extractable(false)
                    .label("Custom"));
        container.addSlot(
            new FakeSlot("p-missing", 2, Roles.OUTPUT, TestData.stack("minecraft:coal", 0, 1, "Coal")).capacity(8)
                .insertable(false)
                .extractable(false)
                .label("slot 2"));
        container.addSlot(
            new FakeSlot("m-top", 3, Roles.STORAGE, TestData.stack("minecraft:iron_ingot", 0, 1, "Iron Ingot"))
                .label("slot 3"));
        gw.add(container);
        ContainerApi api = new ContainerApi(gw, ItemLookup.empty());

        JsonObject inspected = api.inspect(TestData.json("{\"handle\":\"m-top\"}"));
        JsonArray slots = inspected.getAsJsonArray("slots");
        assertEquals(4, slots.size());
        assertEquals(
            "{\"i\":0,\"o\":0,\"item\":\"minecraft:coal@2\"}",
            slots.get(0)
                .toString());
        assertEquals(
            "{\"i\":1,\"o\":1,\"role\":\"input\",\"l\":\"Custom\",\"cap\":16,\"io\":\"w\","
                + "\"item\":\":gmi@11305*5!abc123\"}",
            slots.get(1)
                .toString());
        assertEquals(
            "{\"i\":2,\"o\":\"p-missing\",\"role\":\"output\",\"cap\":8,\"io\":\"\"," + "\"item\":\"minecraft:coal\"}",
            slots.get(2)
                .toString());
        assertEquals(
            "{\"i\":3,\"item\":\"minecraft:iron_ingot\"}",
            slots.get(3)
                .toString());
        assertEquals(
            4,
            inspected.get("slotCount")
                .getAsInt());
        assertFalse(inspected.has("empty"));
        assertFalse(inspected.has("nbt"));
        assertEquals(
            "{\"minecraft:coal@2\":\"Meta Coal\",\":gmi@11305\":\"Steel Ingot\","
                + "\"minecraft:coal\":\"Coal\",\"minecraft:iron_ingot\":\"Iron Ingot\"}",
            inspected.getAsJsonObject("names")
                .toString());
    }

    @Test
    public void emptySlotsGroupAndMergeRangesInFirstAppearanceOrder() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer container = containerWithParts();
        container.addSlot(emptySlot("m-top", 4, Roles.STORAGE, 64, true, true, "label a"));
        container.addSlot(emptySlot("p-a", 0, Roles.INPUT, 16, true, false, "label b"));
        container.addSlot(emptySlot("m-top", 0, Roles.STORAGE, 64, true, true, "label c"));
        container.addSlot(emptySlot("p-a", 2, Roles.INPUT, 16, true, false, "label d"));
        container.addSlot(emptySlot("m-top", 1, Roles.STORAGE, 64, true, true, "label e"));
        container.addSlot(emptySlot("p-a", 3, Roles.INPUT, 16, true, false, "label f"));
        container.addSlot(emptySlot("m-top", 2, Roles.STORAGE, 64, true, true, "label g"));
        container.addSlot(emptySlot("p-raw", 7, Roles.OUTPUT, 8, false, false, "label h"));
        container.addSlot(emptySlot("m-top", 5, Roles.STORAGE, 64, true, true, "label i"));
        container.addSlot(new FakeSlot("m-top", 10, Roles.STORAGE, TestData.stack("minecraft:coal", 0, 1, "Coal")));
        gw.add(container);
        ContainerApi api = new ContainerApi(gw, ItemLookup.empty());

        JsonObject inspected = api.inspect(TestData.json("{\"handle\":\"m-top\"}"));
        assertEquals(
            1,
            inspected.getAsJsonArray("slots")
                .size());
        assertEquals(
            "{\"i\":10,\"l\":\"storage 10\",\"item\":\"minecraft:coal\"}",
            inspected.getAsJsonArray("slots")
                .get(0)
                .toString());
        assertEquals(
            10,
            inspected.get("slotCount")
                .getAsInt());
        assertEquals(
            "[[-1,\"storage\",64,\"rw\",[[0,2],[4,5]]],[0,\"input\",16,\"r\",[0,[2,3]]],"
                + "[\"p-raw\",\"output\",8,\"\",[7]]]",
            inspected.getAsJsonArray("empty")
                .toString());
    }

    @Test
    public void fluidPortsAndNamesUseLookupAndNbtMapUsesDigestKey() throws Exception {
        ItemLookup lookup = new ItemLookup(
            ItemNameIndex.parse(
                "Item Name,Item meta,Has NBT,Display Name\n" + "minecraft:coal,0,false,煤炭\n"
                    + "minecraft:coal,1,false,木炭\n"),
            OreDictionaryLookup.NONE,
            ItemRegistryLookup.NONE);
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer container = containerWithParts();
        container.addSlot(new FakeSlot("m-top", 0, Roles.STORAGE, TestData.stack("minecraft:coal", 0, 2, "Coal")));
        container.addSlot(new FakeSlot("m-top", 1, Roles.STORAGE, TestData.stack("minecraft:coal", 1, 1, "Charcoal")));
        container
            .addSlot(new FakeSlot("m-top", 2, Roles.STORAGE, TestData.stack("minecraft:mystery", 0, 1, "Mystery")));
        container
            .addSlot(new FakeSlot("m-top", 3, Roles.STORAGE, TestData.stack("minecraft:coal", 0, 1, "Other Coal")));
        container.addSlot(new FakeSlot("m-top", 4, Roles.STORAGE, TestData.stack("minecraft:stone", 0, 1, "")));
        JsonObject nbt = new JsonObject();
        nbt.addProperty("tag", 1);
        container.addSlot(
            new FakeSlot("m-top", 5, Roles.STORAGE, new ItemStackData("minecraft:coal", 2, 1, "Tagged", nbt, "d9")));
        container.addFluidPort(
            new FakeFluidPort("m-top", 0, Roles.INPUT, "in", 1000, new FluidStackData("water", 400, "水"))
                .extractable(true)
                .insertable(false));
        container
            .addFluidPort(new FakeFluidPort("p-a", 1, Roles.STORAGE, "tank", 8000, new FluidStackData("lava", 1, "")));
        container.addFluidPort(
            new FakeFluidPort("p-x", 2, Roles.OUTPUT, "out", 0, null).extractable(false)
                .insertable(true));
        gw.add(container);
        ContainerApi api = new ContainerApi(gw, lookup);

        JsonObject compact = api.inspect(TestData.json("{\"handle\":\"m-top\"}"));
        assertEquals(
            "minecraft:coal*2",
            compact.getAsJsonArray("slots")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            "{\"minecraft:coal\":\"煤炭\",\"minecraft:coal@1\":\"木炭\","
                + "\"minecraft:mystery\":\"Mystery\",\"minecraft:coal@2\":\"Tagged\",\"~water\":\"水\"}",
            compact.getAsJsonObject("names")
                .toString());
        assertFalse(compact.has("nbt"));
        JsonArray ports = compact.getAsJsonArray("fluidPorts");
        assertEquals(3, ports.size());
        assertEquals(
            "{\"i\":0,\"r\":\"input\",\"l\":\"in\",\"cap\":1000,\"io\":\"r\"," + "\"fluid\":\"~water*400\"}",
            ports.get(0)
                .toString());
        assertEquals(
            "{\"i\":1,\"o\":0,\"r\":\"storage\",\"l\":\"tank\",\"cap\":8000," + "\"fluid\":\"~lava*1\"}",
            ports.get(1)
                .toString());
        assertEquals(
            "{\"i\":2,\"o\":\"p-x\",\"r\":\"output\",\"l\":\"out\",\"cap\":0,\"io\":\"w\"}",
            ports.get(2)
                .toString());

        JsonObject full = api.inspect(TestData.json("{\"handle\":\"m-top\",\"nbt\":true}"));
        assertEquals(
            "{\"minecraft:coal@2!d9\":{\"tag\":1}}",
            full.getAsJsonObject("nbt")
                .toString());
        assertEquals(
            "minecraft:coal@2!d9",
            full.getAsJsonArray("slots")
                .get(5)
                .getAsJsonObject()
                .get("item")
                .getAsString());
    }

    @Test
    public void emptyContainerOmitsOptionalNamesNbtAndEmptyFields() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer noSlots = new FakeContainer("c-none", "chest", "Empty", new Pos(0, 0, 0, 0));
        FakeContainer oneEmpty = new FakeContainer("c-blank", "chest", "Blank", new Pos(0, 1, 0, 0));
        oneEmpty.addSlot(emptySlot("c-blank", 0, Roles.STORAGE, 64, true, true, "slot 0"));
        gw.add(noSlots)
            .add(oneEmpty);
        ContainerApi api = new ContainerApi(gw, ItemLookup.empty());

        JsonObject none = api.inspect(TestData.json("{\"handle\":\"c-none\",\"nbt\":true}"));
        assertEquals(
            0,
            none.getAsJsonArray("slots")
                .size());
        assertFalse(none.has("empty"));
        assertEquals(
            0,
            none.get("slotCount")
                .getAsInt());
        assertFalse(none.has("names"));
        assertFalse(none.has("nbt"));

        JsonObject blank = api.inspect(TestData.json("{\"handle\":\"c-blank\",\"nbt\":true}"));
        assertEquals(
            0,
            blank.getAsJsonArray("slots")
                .size());
        assertEquals(
            "[[-1,\"storage\",64,\"rw\",[0]]]",
            blank.getAsJsonArray("empty")
                .toString());
        assertEquals(
            1,
            blank.get("slotCount")
                .getAsInt());
        assertFalse(blank.has("names"));
        assertFalse(blank.has("nbt"));
        assertTrue(
            blank.getAsJsonArray("fluidPorts")
                .size() == 0);
    }
}
