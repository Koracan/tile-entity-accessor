package com.koracan.tea.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ItemStackData;

/** Shared helpers for core unit tests. */
final class TestData {

    private TestData() {}

    static ItemStackData stack(String item, int count) {
        return new ItemStackData(item, 0, count, "", null, "");
    }

    static ItemStackData stack(String item, int meta, int count, String display) {
        return new ItemStackData(item, meta, count, display, null, "");
    }

    static ItemStackData nbtStack(String item, int count, String display, String digest) {
        JsonObject nbt = new JsonObject();
        nbt.addProperty("level", 3);
        return new ItemStackData(item, 0, count, display, nbt, digest);
    }

    static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    static FakeContainer chest(String handle, int dim, int x, int y, int z, ItemStackData... contents) {
        FakeContainer container = new FakeContainer(
            handle,
            "chest",
            "Chest",
            new com.koracan.tea.model.Pos(dim, x, y, z));
        for (int i = 0; i < contents.length; i++) {
            container.addSlot(new FakeSlot(handle, i, com.koracan.tea.model.Roles.STORAGE, contents[i]));
        }
        return container;
    }
}
