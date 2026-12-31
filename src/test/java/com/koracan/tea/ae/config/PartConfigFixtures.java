package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.Pos;

/** Shared fake-world fixtures for AE part config service tests. */
final class PartConfigFixtures {

    static final String NETWORK = "n-0000000000000001";
    static final String INTERFACE = "p-int";
    static final String STORAGE_BUS = "p-sb";
    static final String LEVEL_EMITTER = "p-le";
    static final String ADVANCED_EMITTER = "p-adv";
    static final String TILE_INTERFACE = "p-tif";
    static final String OTHER_DIM = "p-other";
    static final String CONTROLLER = "p-ctrl";

    private PartConfigFixtures() {}

    static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    static FakePartConfigAccess fixture() {
        FakePartConfigAccess fake = new FakePartConfigAccess();
        fake.addPart(NETWORK, controller());
        fake.addPart(NETWORK, interfaceNode());
        fake.addPart(NETWORK, storageBus());
        fake.addPart(NETWORK, levelEmitter());
        fake.addPart(NETWORK, advancedEmitter());
        fake.addPart(NETWORK, tileInterface());
        fake.addPart(NETWORK, otherDim());
        return fake;
    }

    private static AePartSnapshot controller() {
        return new AePartSnapshot(
            new AePartIdentity(CONTROLLER, NETWORK, new Pos(0, 10, 64, 23), -1, "TileController", "ME Controller"),
            new AePartCapabilities(false, false, false, false, false, false),
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    }

    private static AePartSnapshot interfaceNode() {
        Map<String, String> settings = new LinkedHashMap<String, String>();
        settings.put("BLOCK", "NO");
        settings.put("SMART_BLOCK", "NO");
        Map<String, List<String>> options = new LinkedHashMap<String, List<String>>();
        options.put("BLOCK", Arrays.asList("YES", "NO"));
        options.put("SMART_BLOCK", Arrays.asList("YES", "NO"));
        List<ResourceStack> filterSlots = new ArrayList<ResourceStack>();
        filterSlots.add(ResourceStack.item("minecraft:coal", 0, 1, null, "", "Coal"));
        for (int i = 1; i < 9; i++) filterSlots.add(null);
        Map<String, Integer> upgrades = new LinkedHashMap<String, Integer>();
        upgrades.put("CRAFTING", Integer.valueOf(1));
        upgrades.put("PATTERN_CAPACITY", Integer.valueOf(2));
        return new AePartSnapshot(
            new AePartIdentity(INTERFACE, NETWORK, new Pos(0, 10, 64, 20), 1, "PartInterface", "ME Interface"),
            new AePartCapabilities(true, true, true, false, false, true),
            settings,
            options,
            Integer.valueOf(3),
            filterSlots,
            null,
            upgrades,
            null);
    }

    private static AePartSnapshot storageBus() {
        Map<String, String> settings = new LinkedHashMap<String, String>();
        settings.put("ACCESS", "READ_WRITE");
        Map<String, List<String>> options = new LinkedHashMap<String, List<String>>();
        options.put("ACCESS", Arrays.asList("READ_WRITE", "READ", "WRITE"));
        List<ResourceStack> filterSlots = new ArrayList<ResourceStack>();
        filterSlots.add(ResourceStack.item("minecraft:iron_ingot", 0, 1, null, "", ""));
        filterSlots.add(null);
        filterSlots.add(ResourceStack.fluid("water", 1000, ""));
        return new AePartSnapshot(
            new AePartIdentity(STORAGE_BUS, NETWORK, new Pos(0, 10, 64, 21), 2, "PartStorageBus", "Storage Bus"),
            new AePartCapabilities(true, true, true, true, false, false),
            settings,
            options,
            Integer.valueOf(-5),
            filterSlots,
            "ingotIron",
            new LinkedHashMap<String, Integer>(),
            null);
    }

    private static AePartSnapshot levelEmitter() {
        Map<String, String> settings = new LinkedHashMap<String, String>();
        settings.put("REDSTONE_EMITTER", "HIGH_SIGNAL");
        Map<String, List<String>> options = new LinkedHashMap<String, List<String>>();
        options.put("REDSTONE_EMITTER", Arrays.asList("HIGH_SIGNAL", "LOW_SIGNAL"));
        List<ResourceStack> filterSlots = new ArrayList<ResourceStack>();
        filterSlots.add(null);
        return new AePartSnapshot(
            new AePartIdentity(LEVEL_EMITTER, NETWORK, new Pos(0, 10, 64, 22), -1, "PartLevelEmitter", "Level Emitter"),
            new AePartCapabilities(true, false, true, false, true, false),
            settings,
            options,
            null,
            filterSlots,
            null,
            null,
            AeLevelEmitterView.basic(64L, 12L));
    }

    private static AePartSnapshot advancedEmitter() {
        Map<String, String> settings = new LinkedHashMap<String, String>();
        settings.put("ADVANCED_LEVEL_EMITTER_LOGIC", "OR");
        Map<String, List<String>> options = new LinkedHashMap<String, List<String>>();
        options.put("ADVANCED_LEVEL_EMITTER_LOGIC", Arrays.asList("AND", "OR"));
        List<ResourceStack> filterSlots = new ArrayList<ResourceStack>();
        for (int i = 0; i < 6; i++) filterSlots.add(null);
        List<AeLevelEmitterView.Slot> slots = new ArrayList<AeLevelEmitterView.Slot>();
        for (int i = 0; i < 6; i++) {
            slots.add(new AeLevelEmitterView.Slot(i, 100L + i, i % 2 == 0, i == 3, i));
        }
        return new AePartSnapshot(
            new AePartIdentity(
                ADVANCED_EMITTER,
                NETWORK,
                new Pos(0, 10, 65, 20),
                0,
                "PartAdvancedLevelEmitter",
                "Advanced Level Emitter"),
            new AePartCapabilities(true, false, true, false, true, false),
            settings,
            options,
            null,
            filterSlots,
            null,
            null,
            AeLevelEmitterView.advancedSlots(slots));
    }

    private static AePartSnapshot tileInterface() {
        Map<String, String> settings = new LinkedHashMap<String, String>();
        settings.put("BLOCK", "NO");
        Map<String, List<String>> options = new LinkedHashMap<String, List<String>>();
        options.put("BLOCK", Arrays.asList("YES", "NO"));
        List<ResourceStack> filterSlots = new ArrayList<ResourceStack>();
        for (int i = 0; i < 9; i++) filterSlots.add(null);
        return new AePartSnapshot(
            new AePartIdentity(TILE_INTERFACE, NETWORK, new Pos(0, 10, 64, 25), -1, "TileInterface", "ME Interface"),
            new AePartCapabilities(true, true, true, false, false, true),
            settings,
            options,
            Integer.valueOf(0),
            filterSlots,
            null,
            null,
            null);
    }

    private static AePartSnapshot otherDim() {
        return new AePartSnapshot(
            new AePartIdentity(OTHER_DIM, NETWORK, new Pos(1, 10, 64, 20), 1, "PartStorageBus", "Storage Bus"),
            new AePartCapabilities(false, true, false, false, false, false),
            null,
            null,
            Integer.valueOf(10),
            null,
            null,
            null,
            null);
    }
}
