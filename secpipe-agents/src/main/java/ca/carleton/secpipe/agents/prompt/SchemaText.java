package ca.carleton.secpipe.agents.prompt;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * An agent output schema as prompt text (WO-G.17): {@code schemas/<schemaId>} from the classpath (shipped by
 * secpipe-contracts) with every {@code $ref} into {@code _common.schema.json} inlined and the {@code $schema},
 * {@code $id} and {@code $defs} keys dropped, as compact JSON. The prompt used to name only the schema's id, so every
 * model (qwen4 and Claude Sonnet 5.5 alike) had to guess the nested shapes and its replies were discarded.
 */
final class SchemaText {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String COMMON = "_common.schema.json";
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();

    private SchemaText() { }

    /** The self-contained schema for {@code schemaId}; an unknown id is a programming error. */
    static String of(String schemaId) {
        return CACHE.computeIfAbsent(schemaId, SchemaText::load);
    }

    private static String load(String schemaId) {
        JsonNode root = read(schemaId);
        String dir = schemaId.contains("/") ? schemaId.substring(0, schemaId.lastIndexOf('/') + 1) : "";
        ObjectNode out = (ObjectNode) inline(root, read(dir + COMMON).path("$defs"));
        out.remove("$schema");
        out.remove("$id");
        out.remove("$defs");
        return out.toString();
    }

    private static JsonNode read(String path) {
        try (InputStream in = SchemaText.class.getResourceAsStream("/schemas/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("no schema " + path + " on the classpath");
            }
            return MAPPER.readTree(in);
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
                JsonNode target = commonDefs.get(r.substring(r.lastIndexOf('/') + 1));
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
}
