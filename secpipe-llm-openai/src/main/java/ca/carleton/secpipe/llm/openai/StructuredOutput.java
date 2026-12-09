package ca.carleton.secpipe.llm.openai;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@code response_format} for an openai-compatible server (WO-L.12): the agent's output schema, read from
 * {@code schemas/<jsonSchemaId>} on the classpath (shipped by secpipe-contracts) with every {@code $ref} into
 * {@code _common.schema.json} inlined, sent as {@code {"type":"json_schema", ...}} so the server constrains decoding
 * to the schema's property names. The model used to see only the schema's id, and a small model guessed fields.
 * Output is still validated by {@code AgentOutputCodec} afterwards, unchanged.
 */
final class StructuredOutput {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String COMMON = "_common.schema.json";
    private static final Map<String, Optional<ObjectNode>> CACHE = new ConcurrentHashMap<>();

    private StructuredOutput() { }

    /** {@code response_format} for {@code schemaId}, or empty when no such schema is on the classpath. */
    static Optional<Map<String, Object>> responseFormat(String schemaId) {
        return schema(schemaId).map(s -> Map.of("type", "json_schema", "json_schema",
                Map.of("name", name(schemaId), "strict", true, "schema", s)));
    }

    static Optional<ObjectNode> schema(String schemaId) {
        return CACHE.computeIfAbsent(schemaId, StructuredOutput::load);
    }

    private static Optional<ObjectNode> load(String schemaId) {
        if (schemaId == null || schemaId.isBlank()) {
            return Optional.empty();
        }
        Optional<JsonNode> root = read(schemaId);
        if (root.isEmpty() || !root.get().isObject()) {
            return Optional.empty();
        }
        String dir = schemaId.contains("/") ? schemaId.substring(0, schemaId.lastIndexOf('/') + 1) : "";
        JsonNode common = read(dir + COMMON).map(c -> c.path("$defs")).orElse(MAPPER.createObjectNode());
        ObjectNode out = (ObjectNode) inline(root.get(), common);
        out.remove("$schema");
        out.remove("$id");
        out.remove("$defs");
        return Optional.of(out);
    }

    private static Optional<JsonNode> read(String path) {
        try (InputStream in = StructuredOutput.class.getResourceAsStream("/schemas/" + path)) {
            return in == null ? Optional.empty() : Optional.of(MAPPER.readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read schema " + path, e);
        }
    }

    /** A copy of {@code node} with {@code _common.schema.json#/$defs/x} and {@code #/$defs/x} refs replaced. */
    private static JsonNode inline(JsonNode node, JsonNode commonDefs) {
        if (node.isObject()) {
            JsonNode ref = node.get("$ref");
            if (ref != null && ref.isString()) {
                String r = ref.asString();
                String name = r.substring(r.lastIndexOf('/') + 1);
                JsonNode target = commonDefs.get(name);
                if ((r.startsWith(COMMON + "#/$defs/") || r.startsWith("#/$defs/")) && target != null) {
                    return inline(target, commonDefs);
                }
                throw new IllegalStateException("cannot inline schema reference " + r);
            }
            ObjectNode copy = MAPPER.createObjectNode();
            node.properties().forEach(e -> copy.set(e.getKey(), inline(e.getValue(), commonDefs)));
            return copy;
        }
        if (node.isArray()) {
            ArrayNode copy = MAPPER.createArrayNode();
            node.forEach(v -> copy.add(inline(v, commonDefs)));
            return copy;
        }
        return node;
    }

    /** "agent/disprover-result.schema.json" becomes "disprover_result". */
    static String name(String schemaId) {
        String base = schemaId.substring(schemaId.lastIndexOf('/') + 1).replace(".schema.json", "");
        return base.replaceAll("[^A-Za-z0-9_]", "_").toLowerCase(Locale.ROOT);
    }
}
