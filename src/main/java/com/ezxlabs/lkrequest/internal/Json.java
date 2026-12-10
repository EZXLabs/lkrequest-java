package com.ezxlabs.lkrequest.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reader for the small JSON documents native returns (cookie snapshots, diagnostics, attempt summaries, preset
 * names, TLS profile extractions), and writer for the small settings documents it accepts (trust anchor policy and
 * bindings) and for the profile documents passed back to it unchanged.
 *
 * <p>This is the only place that touches Jackson, and it hands out only the tree model: no Jackson type appears in
 * the public API, so swapping the library later means changing this class alone. Fields are read one by one rather
 * than bound by reflection, which keeps the mapping independent of the Jackson version a consumer pins and ignores
 * fields a newer native library may add. Malformed or unexpected documents throw {@link IllegalStateException}:
 * native always produces well-formed JSON, so a failure here means a binding/library mismatch.
 */
public final class Json {

    /** Rejects trailing garbage after the document, which Jackson tolerates by default. */
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private Json() {
    }

    /** Parses a document whose root must be a JSON object. */
    public static JsonNode parseObject(String json) {
        JsonNode root = parse(json);
        if (!root.isObject()) {
            throw invalid("expected a JSON object but got " + root.getNodeType());
        }
        return root;
    }

    /** Parses a document whose root must be a JSON array. */
    public static JsonNode parseArray(String json) {
        JsonNode root = parse(json);
        if (!root.isArray()) {
            throw invalid("expected a JSON array but got " + root.getNodeType());
        }
        return root;
    }

    /** Reads a required string field. */
    public static String text(JsonNode object, String field) {
        return optText(object, field)
                .orElseThrow(() -> invalid("field '" + field + "' is missing or null"));
    }

    /** Reads a string field that may be absent or {@code null}. */
    public static Optional<String> optText(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            return Optional.empty();
        }
        if (!value.isTextual()) {
            throw invalid("field '" + field + "' must be a string but is " + value.getNodeType());
        }
        return Optional.of(value.textValue());
    }

    /** Reads a required boolean field. */
    public static boolean bool(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            throw invalid("field '" + field + "' is missing or null");
        }
        if (!value.isBoolean()) {
            throw invalid("field '" + field + "' must be a boolean but is " + value.getNodeType());
        }
        return value.booleanValue();
    }

    /** Reads a required integer field. */
    public static long integer(JsonNode object, String field) {
        return optLong(object, field)
                .orElseThrow(() -> invalid("field '" + field + "' is missing or null"));
    }

    /** Reads an integer field that may be absent or {@code null}. */
    public static Optional<Long> optLong(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            return Optional.empty();
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw invalid("field '" + field + "' must be an integer but is " + value);
        }
        return Optional.of(value.longValue());
    }

    /** Reads a nested object field that may be absent or {@code null}. */
    public static Optional<JsonNode> optObject(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            return Optional.empty();
        }
        if (!value.isObject()) {
            throw invalid("field '" + field + "' must be an object but is " + value.getNodeType());
        }
        return Optional.of(value);
    }

    /** Reads a required array of strings as an immutable list. */
    public static List<String> textList(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            throw invalid("field '" + field + "' is missing or null");
        }
        if (!value.isArray()) {
            throw invalid("field '" + field + "' must be an array but is " + value.getNodeType());
        }
        List<String> items = new ArrayList<>(value.size());
        for (JsonNode item : value) {
            if (!item.isTextual()) {
                throw invalid("field '" + field + "' must hold strings but holds " + item.getNodeType());
            }
            items.add(item.textValue());
        }
        return List.copyOf(items);
    }

    /** Reads a required array of objects as an immutable list. */
    public static List<JsonNode> objectList(JsonNode object, String field) {
        JsonNode value = member(object, field);
        if (value == null) {
            throw invalid("field '" + field + "' is missing or null");
        }
        if (!value.isArray()) {
            throw invalid("field '" + field + "' must be an array but is " + value.getNodeType());
        }
        List<JsonNode> items = new ArrayList<>(value.size());
        for (JsonNode item : value) {
            if (!item.isObject()) {
                throw invalid("field '" + field + "' must hold objects but holds " + item.getNodeType());
            }
            items.add(item);
        }
        return List.copyOf(items);
    }

    /** Reads a required object field as JSON text, for a document handed back to native as it is. */
    public static String objectText(JsonNode object, String field) {
        return write(optObject(object, field)
                .orElseThrow(() -> invalid("field '" + field + "' is missing or null")));
    }

    /** Writes string fields as a JSON object; Jackson escapes the values, so any string is safe to pass. */
    public static String object(Map<String, String> fields) {
        ObjectNode object = MAPPER.createObjectNode();
        fields.forEach(object::put);
        return write(object);
    }

    /** Serializes a tree; it came from parsing or holds only strings, so writing cannot fail. */
    private static String write(JsonNode node) {
        try {
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot write JSON: " + e.getOriginalMessage(), e);
        }
    }

    /** Builds the exception for a document that does not have the expected shape. */
    public static IllegalStateException invalid(String detail) {
        return new IllegalStateException("invalid JSON from native: " + detail);
    }

    /** Parses any document; an empty one is rejected because native never returns it. */
    private static JsonNode parse(String json) {
        try {
            JsonNode root = MAPPER.readTree(json);
            if (root == null || root.isMissingNode()) {
                throw invalid("empty document");
            }
            return root;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("invalid JSON from native: " + e.getOriginalMessage(), e);
        }
    }

    /** Returns the member of {@code object}, or {@code null} when it is absent or JSON {@code null}. */
    private static JsonNode member(JsonNode object, String field) {
        if (!object.isObject()) {
            throw invalid("expected a JSON object but got " + object.getNodeType());
        }
        JsonNode value = object.get(field);
        return value == null || value.isNull() ? null : value;
    }
}
