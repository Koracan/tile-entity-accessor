package com.koracan.tea.craft;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

final class RecipePoolStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .disableHtmlEscaping()
        .create();

    static final class Snapshot {

        final boolean existed;
        final byte[] content;

        Snapshot(boolean existed, byte[] content) {
            this.existed = existed;
            this.content = content;
        }
    }

    private final File file;

    RecipePoolStore(File file) {
        this.file = file;
    }

    List<String> load() throws IOException {
        List<String> ids = new ArrayList<String>();
        if (file == null || !file.isFile()) return ids;
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonElement root = new JsonParser().parse(reader);
            JsonElement list = root;
            if (root != null && root.isJsonObject()) {
                JsonObject object = root.getAsJsonObject();
                list = object.get("recipes");
            }
            if (list != null && list.isJsonArray()) {
                for (JsonElement element : list.getAsJsonArray()) {
                    if (element == null || !element.isJsonPrimitive()) continue;
                    String id = element.getAsString();
                    if (id != null && !id.trim()
                        .isEmpty()) ids.add(id);
                }
            }
        }
        return ids;
    }

    String render(Collection<String> ids) {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray recipes = new JsonArray();
        if (ids != null) {
            for (String id : ids) recipes.add(new JsonPrimitive(id));
        }
        root.add("recipes", recipes);
        return GSON.toJson(root);
    }

    Snapshot snapshot() {
        if (file == null || !file.isFile()) return new Snapshot(false, null);
        try {
            return new Snapshot(true, Files.readAllBytes(file.toPath()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read recipe pool " + file + ": " + e.getMessage(), e);
        }
    }

    void write(String json) {
        Path target = file.toPath();
        Path parent = target.toAbsolutePath()
            .getParent();
        try {
            if (parent != null) Files.createDirectories(parent);
            Path tempDir = parent != null ? parent
                : target.toAbsolutePath()
                    .getRoot();
            String prefix = file.getName();
            if (prefix.length() < 3) prefix = "pool";
            Path temp = Files.createTempFile(tempDir, prefix, ".tmp");
            try {
                Files.write(temp, json.getBytes(StandardCharsets.UTF_8));
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to save recipe pool " + file + ": " + e.getMessage(), e);
        }
    }

    void restore(Snapshot snapshot) {
        if (snapshot == null) return;
        Path target = file.toPath();
        try {
            if (!snapshot.existed) {
                Files.deleteIfExists(target);
                return;
            }
            Path parent = target.toAbsolutePath()
                .getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.write(target, snapshot.content);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to restore recipe pool " + file + ": " + e.getMessage(), e);
        }
    }
}
