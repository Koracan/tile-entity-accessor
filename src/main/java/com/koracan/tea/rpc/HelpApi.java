package com.koracan.tea.rpc;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ErrorCodes;

public final class HelpApi implements ApiModule {

    private final ProtocolContract contract;

    public HelpApi(ProtocolContract contract) {
        if (contract == null) {
            throw new NullPointerException("contract");
        }
        this.contract = contract;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("help.list", (params, ctx) -> listResult(Params.of(params)));
        registry.register("help.get", (params, ctx) -> getResult(Params.of(params)));
    }

    private JsonObject listResult(Params params) {
        boolean details = params.optionalBoolean("details", false);
        JsonObject out = new JsonObject();
        out.addProperty("protocolVersion", contract.protocolVersion());

        JsonArray groups = new JsonArray();
        for (ProtocolContract.GroupDef group : contract.groups()
            .values()) {
            JsonArray item = new JsonArray();
            item.add(new JsonPrimitive(group.id));
            item.add(new JsonPrimitive(safe(group.title)));
            groups.add(item);
        }
        out.add("groups", groups);

        JsonArray methods = new JsonArray();
        for (ProtocolContract.MethodDef method : contract.methods()
            .values()) {
            JsonArray item = new JsonArray();
            item.add(new JsonPrimitive(method.name));
            item.add(new JsonPrimitive(method.group));
            item.add(new JsonPrimitive(brief(method.summary)));
            methods.add(item);
        }
        out.add("methods", methods);

        JsonArray types = new JsonArray();
        for (ProtocolContract.TypeDef type : contract.types()
            .values()) {
            if (details) {
                JsonArray item = new JsonArray();
                item.add(new JsonPrimitive(type.name));
                item.add(new JsonPrimitive(safe(type.description)));
                types.add(item);
            } else {
                types.add(new JsonPrimitive(type.name));
            }
        }
        out.add("types", types);

        JsonArray concepts = new JsonArray();
        for (ProtocolContract.ConceptDef concept : contract.concepts()
            .values()) {
            JsonArray item = new JsonArray();
            item.add(new JsonPrimitive(concept.id));
            item.add(new JsonPrimitive(safe(concept.title)));
            concepts.add(item);
        }
        out.add("concepts", concepts);

        JsonArray errors = new JsonArray();
        for (ProtocolContract.ErrorDef error : contract.errors()
            .values()) {
            JsonArray item = new JsonArray();
            item.add(new JsonPrimitive(error.code));
            item.add(new JsonPrimitive(error.name));
            if (details) item.add(new JsonPrimitive(safe(error.description)));
            errors.add(item);
        }
        out.add("errors", errors);
        return out;
    }

    private JsonObject getResult(Params params) {
        String name = params.requireNonEmptyString("name")
            .trim();
        if (name.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter 'name' must not be empty");
        }
        boolean includeTypes = params.optionalBoolean("includeTypes", false);
        ProtocolContract.MethodDef method = contract.method(name);
        if (method != null) return encodeMethod(method, includeTypes);
        ProtocolContract.TypeDef type = contract.type(name);
        if (type != null) return encodeType(type, includeTypes);
        ProtocolContract.ConceptDef concept = contract.concept(name);
        if (concept != null) return encodeConcept(concept);
        throw ErrorCodes
            .rpcError(ErrorCodes.NOT_FOUND, "Unknown help entry: " + name + " (use help.list to list names)");
    }

    private JsonObject encodeMethod(ProtocolContract.MethodDef method, boolean includeTypes) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", "method");
        out.addProperty("name", method.name);
        out.addProperty("group", method.group);
        ProtocolContract.GroupDef group = contract.group(method.group);
        out.addProperty("groupTitle", group == null ? null : safe(group.title));
        out.addProperty("summary", safe(method.summary));

        JsonArray params = new JsonArray();
        for (ProtocolContract.ParamDef param : method.params) {
            params.add(
                encodeField(
                    param.name,
                    param.type,
                    param.required,
                    param.description,
                    param.defaultValue,
                    param.choices));
        }
        out.add("params", params);
        out.addProperty("result", safe(method.result));
        out.add("notes", stringArray(method.notes));

        JsonArray errors = new JsonArray();
        for (Integer code : method.errors) {
            ProtocolContract.ErrorDef error = contract.error(code.intValue());
            JsonObject item = new JsonObject();
            item.addProperty("code", code.intValue());
            if (error != null) {
                item.addProperty("name", error.name);
                item.addProperty("description", safe(error.description));
            }
            errors.add(item);
        }
        out.add("errors", errors);

        Set<String> typeNames = new LinkedHashSet<String>();
        for (ProtocolContract.ParamDef param : method.params) {
            collectTypeNames(param.type, typeNames);
        }
        collectTypeNamesInText(method.result, typeNames);
        for (String note : method.notes) {
            collectTypeNamesInText(note, typeNames);
        }
        if (includeTypes) {
            JsonArray referenced = encodeReferencedTypes(typeNames, null);
            if (referenced.size() > 0) out.add("types", referenced);
        }

        JsonArray concepts = new JsonArray();
        for (String id : method.concepts) {
            ProtocolContract.ConceptDef concept = contract.concept(id);
            if (concept == null) continue;
            JsonObject item = new JsonObject();
            item.addProperty("id", concept.id);
            item.addProperty("title", safe(concept.title));
            concepts.add(item);
        }
        out.add("concepts", concepts);
        return out;
    }

    private JsonObject encodeType(ProtocolContract.TypeDef type, boolean includeTypes) {
        JsonObject out = encodeTypeBody(type);
        JsonObject withKind = new JsonObject();
        withKind.addProperty("kind", "type");
        for (Map.Entry<String, JsonElement> entry : out.entrySet()) {
            withKind.add(entry.getKey(), entry.getValue());
        }
        if (includeTypes) {
            Set<String> typeNames = new LinkedHashSet<String>();
            for (ProtocolContract.FieldDef field : type.fields) {
                collectTypeNames(field.type, typeNames);
            }
            JsonArray referenced = encodeReferencedTypes(typeNames, type.name);
            if (referenced.size() > 0) withKind.add("types", referenced);
        }
        return withKind;
    }

    private JsonObject encodeConcept(ProtocolContract.ConceptDef concept) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", "concept");
        out.addProperty("id", concept.id);
        out.addProperty("title", safe(concept.title));
        out.add("markdown", stringArray(concept.markdown));
        return out;
    }

    private JsonObject encodeTypeBody(ProtocolContract.TypeDef type) {
        JsonObject out = new JsonObject();
        out.addProperty("name", type.name);
        out.addProperty("description", safe(type.description));
        JsonArray fields = new JsonArray();
        for (ProtocolContract.FieldDef field : type.fields) {
            fields.add(
                encodeField(
                    field.name,
                    field.type,
                    field.required,
                    field.description,
                    field.defaultValue,
                    field.choices));
        }
        out.add("fields", fields);
        return out;
    }

    private static JsonObject encodeField(String name, String type, boolean required, String description,
        JsonElement defaultValue, List<String> choices) {
        JsonObject out = new JsonObject();
        out.addProperty("name", name);
        out.addProperty("type", type);
        out.addProperty("required", required);
        out.addProperty("description", safe(description));
        if (defaultValue != null) out.add("default", defaultValue);
        if (choices != null && !choices.isEmpty()) {
            JsonArray values = new JsonArray();
            for (String choice : choices) values.add(new JsonPrimitive(choice));
            out.add("enum", values);
        }
        return out;
    }

    private JsonArray encodeReferencedTypes(Set<String> initialTypeNames, String excludeName) {
        LinkedHashMap<String, ProtocolContract.TypeDef> resolved = new LinkedHashMap<String, ProtocolContract.TypeDef>();
        Deque<String> queue = new ArrayDeque<String>();
        for (String name : initialTypeNames) {
            ProtocolContract.TypeDef type = contract.type(name);
            if (type == null || name.equals(excludeName) || resolved.containsKey(name)) continue;
            resolved.put(name, type);
            queue.add(name);
        }
        while (!queue.isEmpty()) {
            ProtocolContract.TypeDef type = resolved.get(queue.removeFirst());
            for (ProtocolContract.FieldDef field : type.fields) {
                Set<String> nested = new LinkedHashSet<String>();
                collectTypeNames(field.type, nested);
                for (String name : nested) {
                    if (name.equals(excludeName) || resolved.containsKey(name)) continue;
                    ProtocolContract.TypeDef nestedType = contract.type(name);
                    if (nestedType == null) continue;
                    resolved.put(name, nestedType);
                    queue.add(name);
                }
            }
        }
        JsonArray out = new JsonArray();
        for (ProtocolContract.TypeDef type : resolved.values()) {
            out.add(encodeTypeBody(type));
        }
        return out;
    }

    private void collectTypeNames(String typeExpression, Set<String> out) {
        if (typeExpression == null) return;
        for (String part : typeExpression.split("\\|")) {
            String name = part.trim();
            if (!name.isEmpty() && contract.type(name) != null) out.add(name);
        }
    }

    private void collectTypeNamesInText(String text, Set<String> out) {
        if (text == null || text.isEmpty()) return;
        for (String name : contract.types()
            .keySet()) {
            int from = 0;
            while (true) {
                int index = text.indexOf(name, from);
                if (index < 0) break;
                int end = index + name.length();
                boolean before = index == 0 || !isIdentifierChar(text.charAt(index - 1));
                boolean after = end >= text.length() || !isIdentifierChar(text.charAt(end));
                if (before && after) {
                    out.add(name);
                    break;
                }
                from = index + 1;
            }
        }
    }

    private static boolean isIdentifierChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    private static String brief(String summary) {
        if (summary == null) return "";
        String text = summary.trim();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\uFF0C' || c == '\uFF1B' || c == '\u3002' || c == '\uFF1A') {
                return text.substring(0, i)
                    .trim();
            }
        }
        return text;
    }

    private static JsonArray stringArray(List<String> values) {
        JsonArray out = new JsonArray();
        for (String value : values) out.add(new JsonPrimitive(safe(value)));
        return out;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
