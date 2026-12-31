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
    private final String title;
    private final String intro;
    private final Map<String, MethodDef> methods;
    private final Map<String, TypeDef> types;
    private final Map<String, ConceptDef> concepts;
    private final Map<String, GroupDef> groups;
    private final Map<Integer, ErrorDef> errors;
    private final boolean enforced;

    private ProtocolContract(int protocolVersion, String title, String intro, Map<String, MethodDef> methods,
        Map<String, TypeDef> types, Map<String, ConceptDef> concepts, Map<String, GroupDef> groups,
        Map<Integer, ErrorDef> errors, boolean enforced) {
        this.protocolVersion = protocolVersion;
        this.title = title;
        this.intro = intro;
        this.methods = Collections.unmodifiableMap(methods);
        this.types = Collections.unmodifiableMap(types);
        this.concepts = Collections.unmodifiableMap(concepts);
        this.groups = Collections.unmodifiableMap(groups);
        this.errors = Collections.unmodifiableMap(errors);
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
        String title = requiredString(root, "title");
        String intro = requiredString(root, "intro");

        Map<Integer, ErrorDef> errors = new LinkedHashMap<Integer, ErrorDef>();
        JsonElement errorsElement = root.get("errors");
        if (errorsElement != null && errorsElement.isJsonArray()) {
            for (JsonElement errorElement : errorsElement.getAsJsonArray()) {
                if (errorElement == null || !errorElement.isJsonObject()) {
                    throw new IllegalStateException("Protocol error entry must be an object");
                }
                JsonObject object = errorElement.getAsJsonObject();
                int code = requiredInt(object, "code");
                ErrorDef def = new ErrorDef(
                    code,
                    requiredString(object, "name"),
                    optionalString(object, "description"));
                if (errors.put(Integer.valueOf(code), def) != null) {
                    throw new IllegalStateException("Duplicate protocol error code " + code);
                }
            }
        }

        Map<String, TypeDef> types = new LinkedHashMap<String, TypeDef>();
        JsonElement typesElement = root.get("types");
        if (typesElement != null && typesElement.isJsonArray()) {
            for (JsonElement typeElement : typesElement.getAsJsonArray()) {
                if (typeElement == null || !typeElement.isJsonObject()) {
                    throw new IllegalStateException("Protocol type entry must be an object");
                }
                JsonObject object = typeElement.getAsJsonObject();
                String name = requiredString(object, "name");
                TypeDef def = new TypeDef(name, optionalString(object, "description"), parseFields(object, name));
                if (types.put(name, def) != null) {
                    throw new IllegalStateException("Duplicate protocol type " + name);
                }
            }
        }

        Map<String, GroupDef> groups = new LinkedHashMap<String, GroupDef>();
        JsonElement groupsElement = root.get("groups");
        if (groupsElement != null && groupsElement.isJsonArray()) {
            for (JsonElement groupElement : groupsElement.getAsJsonArray()) {
                if (groupElement == null || !groupElement.isJsonObject()) {
                    throw new IllegalStateException("Protocol group entry must be an object");
                }
                JsonObject object = groupElement.getAsJsonObject();
                String id = requiredString(object, "id");
                GroupDef def = new GroupDef(id, requiredString(object, "title"));
                if (groups.put(id, def) != null) {
                    throw new IllegalStateException("Duplicate protocol group " + id);
                }
            }
        }

        Map<String, ConceptDef> concepts = new LinkedHashMap<String, ConceptDef>();
        JsonElement conceptsElement = root.get("concepts");
        if (conceptsElement != null && conceptsElement.isJsonArray()) {
            for (JsonElement conceptElement : conceptsElement.getAsJsonArray()) {
                if (conceptElement == null || !conceptElement.isJsonObject()) {
                    throw new IllegalStateException("Protocol concept entry must be an object");
                }
                JsonObject object = conceptElement.getAsJsonObject();
                String id = requiredString(object, "id");
                ConceptDef def = new ConceptDef(
                    id,
                    requiredString(object, "title"),
                    parseStringList(object.get("markdown"), "concept " + id + ".markdown"));
                if (concepts.put(id, def) != null) {
                    throw new IllegalStateException("Duplicate protocol concept " + id);
                }
            }
        }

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
        for (MethodDef method : methods.values()) {
            if (method.group != null && !groups.containsKey(method.group)) {
                throw new IllegalStateException(
                    "Protocol method " + method.name + " references unknown group " + method.group);
            }
            for (String concept : method.concepts) {
                if (!concepts.containsKey(concept)) {
                    throw new IllegalStateException(
                        "Protocol method " + method.name + " references unknown concept " + concept);
                }
            }
        }
        return new ProtocolContract(protocolVersion, title, intro, methods, types, concepts, groups, errors, true);
    }

    public static ProtocolContract permissive() {
        return new ProtocolContract(
            0,
            "",
            "",
            Collections.<String, MethodDef>emptyMap(),
            Collections.<String, TypeDef>emptyMap(),
            Collections.<String, ConceptDef>emptyMap(),
            Collections.<String, GroupDef>emptyMap(),
            Collections.<Integer, ErrorDef>emptyMap(),
            false);
    }

    public int protocolVersion() {
        return protocolVersion;
    }

    public String title() {
        return title;
    }

    public String intro() {
        return intro;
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

    public Map<String, TypeDef> types() {
        return types;
    }

    public TypeDef type(String name) {
        return name == null ? null : types.get(name);
    }

    public Map<String, ConceptDef> concepts() {
        return concepts;
    }

    public ConceptDef concept(String id) {
        return id == null ? null : concepts.get(id);
    }

    public Map<String, GroupDef> groups() {
        return groups;
    }

    public GroupDef group(String id) {
        return id == null ? null : groups.get(id);
    }

    public Map<Integer, ErrorDef> errors() {
        return errors;
    }

    public ErrorDef error(int code) {
        return errors.get(Integer.valueOf(code));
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
        List<String> notes = parseStringList(object.get("notes"), "method " + name + ".notes");
        List<String> concepts = parseStringList(object.get("concepts"), "method " + name + ".concepts");
        return new MethodDef(name, group, summary, result, params, errors, notes, concepts);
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

    private static List<FieldDef> parseFields(JsonObject typeObject, String typeName) {
        List<FieldDef> fields = new ArrayList<FieldDef>();
        JsonElement fieldsElement = typeObject.get("fields");
        if (fieldsElement == null || !fieldsElement.isJsonArray()) return fields;
        Set<String> fieldNames = new LinkedHashSet<String>();
        for (JsonElement fieldElement : fieldsElement.getAsJsonArray()) {
            if (fieldElement == null || !fieldElement.isJsonObject()) {
                throw new IllegalStateException("Protocol type field must be an object: " + typeName);
            }
            JsonObject object = fieldElement.getAsJsonObject();
            String name = requiredString(object, "name");
            if (!fieldNames.add(name)) {
                throw new IllegalStateException("Duplicate field " + typeName + "." + name);
            }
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
            fields.add(new FieldDef(name, type, required, description, defaultValue, choices));
        }
        return fields;
    }

    private static List<String> parseStringList(JsonElement element, String label) {
        List<String> out = new ArrayList<String>();
        if (element == null || !element.isJsonArray()) return out;
        for (JsonElement item : element.getAsJsonArray()) {
            if (item == null || !item.isJsonPrimitive()
                || !item.getAsJsonPrimitive()
                    .isString()) {
                throw new IllegalStateException("Protocol " + label + " must contain strings");
            }
            out.add(item.getAsString());
        }
        return out;
    }

    private static int requiredInt(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()
            || !value.getAsJsonPrimitive()
                .isNumber()) {
            throw new IllegalStateException("Protocol entry is missing integer field " + key);
        }
        return value.getAsInt();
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
        public final List<String> notes;
        public final List<String> concepts;
        private final Set<String> paramNames;

        MethodDef(String name, String group, String summary, String result, List<ParamDef> params, List<Integer> errors,
            List<String> notes, List<String> concepts) {
            this.name = name;
            this.group = group;
            this.summary = summary;
            this.result = result;
            this.params = Collections.unmodifiableList(new ArrayList<ParamDef>(params));
            this.errors = Collections.unmodifiableList(new ArrayList<Integer>(errors));
            this.notes = Collections.unmodifiableList(new ArrayList<String>(notes));
            this.concepts = Collections.unmodifiableList(new ArrayList<String>(concepts));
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

    public static final class FieldDef {

        public final String name;
        public final String type;
        public final boolean required;
        public final String description;
        public final JsonElement defaultValue;
        public final List<String> choices;

        FieldDef(String name, String type, boolean required, String description, JsonElement defaultValue,
            List<String> choices) {
            this.name = name;
            this.type = type;
            this.required = required;
            this.description = description;
            this.defaultValue = defaultValue;
            this.choices = Collections.unmodifiableList(new ArrayList<String>(choices));
        }
    }

    public static final class TypeDef {

        public final String name;
        public final String description;
        public final List<FieldDef> fields;

        TypeDef(String name, String description, List<FieldDef> fields) {
            this.name = name;
            this.description = description;
            this.fields = Collections.unmodifiableList(new ArrayList<FieldDef>(fields));
        }
    }

    public static final class ConceptDef {

        public final String id;
        public final String title;
        public final List<String> markdown;

        ConceptDef(String id, String title, List<String> markdown) {
            this.id = id;
            this.title = title;
            this.markdown = Collections.unmodifiableList(new ArrayList<String>(markdown));
        }
    }

    public static final class GroupDef {

        public final String id;
        public final String title;

        GroupDef(String id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    public static final class ErrorDef {

        public final int code;
        public final String name;
        public final String description;

        ErrorDef(int code, String name, String description) {
            this.code = code;
            this.name = name;
            this.description = description;
        }
    }
}
