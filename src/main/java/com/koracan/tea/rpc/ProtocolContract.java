package com.koracan.tea.rpc;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public final class ProtocolContract {

    public static final String RESOURCE_PATH = "/com/koracan/tea/protocol.json";

    private final int protocolVersion;
    private final Map<String, MethodDef> methods;
    private final boolean enforced;

    private ProtocolContract(int protocolVersion, Map<String, MethodDef> methods, boolean enforced) {
        this.protocolVersion = protocolVersion;
        this.methods = Collections.unmodifiableMap(methods);
        this.enforced = enforced;
    }

    public static ProtocolContract load() {
        InputStream stream = ProtocolContract.class.getResourceAsStream(RESOURCE_PATH);
        if (stream == null) {
            throw new IllegalStateException("Missing protocol contract resource " + RESOURCE_PATH);
        }
        JsonObject root;
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonElement parsed = new JsonParser().parse(reader);
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IllegalStateException("Protocol contract must be a JSON object");
            }
            root = parsed.getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read protocol contract", e);
        }
        JsonElement versionElement = root.get("protocolVersion");
        if (versionElement == null || !versionElement.isJsonPrimitive()
            || !versionElement.getAsJsonPrimitive()
                .isNumber()) {
            throw new IllegalStateException("Protocol contract has no numeric protocolVersion");
        }
        int protocolVersion = versionElement.getAsInt();
        JsonElement methodsElement = root.get("methods");
        if (methodsElement == null || !methodsElement.isJsonArray()) {
            throw new IllegalStateException("Protocol contract has no methods array");
        }
        Map<String, MethodDef> methods = new LinkedHashMap<String, MethodDef>();
        for (JsonElement methodElement : methodsElement.getAsJsonArray()) {
            MethodDef method = parseMethod(methodElement);
            if (methods.put(method.name, method) != null) {
                throw new IllegalStateException("Duplicate protocol method " + method.name);
            }
        }
        return new ProtocolContract(protocolVersion, methods, true);
    }

    public static ProtocolContract permissive() {
        return new ProtocolContract(0, Collections.<String, MethodDef>emptyMap(), false);
    }

    public int protocolVersion() {
        return protocolVersion;
    }

    public boolean isEnforced() {
        return enforced;
    }

    public boolean hasMethod(String name) {
        return name != null && methods.containsKey(name);
    }

    public MethodDef method(String name) {
        return name == null ? null : methods.get(name);
    }

    public Map<String, MethodDef> methods() {
        return methods;
    }

    public Set<String> methodNames() {
        return methods.keySet();
    }

    private static MethodDef parseMethod(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalStateException("Protocol method entry must be an object");
        }
        JsonObject object = element.getAsJsonObject();
        String name = requiredString(object, "name");
        String group = optionalString(object, "group");
        String summary = optionalString(object, "summary");
        String result = optionalString(object, "result");
        List<ParamDef> params = new ArrayList<ParamDef>();
        JsonElement paramsElement = object.get("params");
        if (paramsElement != null && paramsElement.isJsonArray()) {
            Set<String> paramNames = new LinkedHashSet<String>();
            for (JsonElement paramElement : paramsElement.getAsJsonArray()) {
                ParamDef param = parseParam(paramElement);
                if (!paramNames.add(param.name)) {
                    throw new IllegalStateException("Duplicate parameter " + name + "." + param.name);
                }
                params.add(param);
            }
        }
        List<Integer> errors = new ArrayList<Integer>();
        JsonElement errorsElement = object.get("errors");
        if (errorsElement != null && errorsElement.isJsonArray()) {
            for (JsonElement code : errorsElement.getAsJsonArray()) {
                errors.add(Integer.valueOf(code.getAsInt()));
            }
        }
        return new MethodDef(name, group, summary, result, params, errors);
    }

    private static ParamDef parseParam(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalStateException("Protocol parameter entry must be an object");
        }
        JsonObject object = element.getAsJsonObject();
        String name = requiredString(object, "name");
        String type = requiredString(object, "type");
        JsonElement requiredElement = object.get("required");
        boolean required = requiredElement != null && requiredElement.isJsonPrimitive()
            && requiredElement.getAsBoolean();
        String description = optionalString(object, "description");
        JsonElement defaultValue = object.get("default");
        List<String> choices = new ArrayList<String>();
        JsonElement enumElement = object.get("enum");
        if (enumElement != null && enumElement.isJsonArray()) {
            for (JsonElement choice : enumElement.getAsJsonArray()) {
                if (choice != null && choice.isJsonPrimitive()) choices.add(choice.getAsString());
            }
        }
        return new ParamDef(name, type, required, description, defaultValue, choices);
    }

    private static String requiredString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()
            || !value.getAsJsonPrimitive()
                .isString()) {
            throw new IllegalStateException("Protocol entry is missing string field " + key);
        }
        return value.getAsString();
    }

    private static String optionalString(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()) return null;
        return value.getAsString();
    }

    public static final class MethodDef {

        public final String name;
        public final String group;
        public final String summary;
        public final String result;
        public final List<ParamDef> params;
        public final List<Integer> errors;
        private final Set<String> paramNames;

        MethodDef(String name, String group, String summary, String result, List<ParamDef> params,
            List<Integer> errors) {
            this.name = name;
            this.group = group;
            this.summary = summary;
            this.result = result;
            this.params = Collections.unmodifiableList(new ArrayList<ParamDef>(params));
            this.errors = Collections.unmodifiableList(new ArrayList<Integer>(errors));
            Set<String> names = new LinkedHashSet<String>();
            for (ParamDef param : params) names.add(param.name);
            this.paramNames = Collections.unmodifiableSet(names);
        }

        public Set<String> paramNames() {
            return paramNames;
        }

        public boolean hasParam(String name) {
            return name != null && paramNames.contains(name);
        }

        public ParamDef param(String name) {
            if (name == null) return null;
            for (ParamDef param : params) {
                if (param.name.equals(name)) return param;
            }
            return null;
        }
    }

    public static final class ParamDef {

        public final String name;
        public final String type;
        public final boolean required;
        public final String description;
        public final JsonElement defaultValue;
        public final List<String> choices;

        ParamDef(String name, String type, boolean required, String description, JsonElement defaultValue,
            List<String> choices) {
            this.name = name;
            this.type = type;
            this.required = required;
            this.description = description;
            this.defaultValue = defaultValue;
            this.choices = Collections.unmodifiableList(new ArrayList<String>(choices));
        }
    }
}
