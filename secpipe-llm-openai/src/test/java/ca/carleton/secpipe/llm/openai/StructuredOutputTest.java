package ca.carleton.secpipe.llm.openai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

class StructuredOutputTest {

    private static final List<String> AGENT_SCHEMAS = List.of("agent/critic-result.schema.json",
            "agent/disprover-result.schema.json", "agent/hunter-result.schema.json",
            "agent/record-verifier-result.schema.json", "agent/remediation-result.schema.json",
            "agent/testgen-result.schema.json");

    @Test
    void everyAgentSchemaIsSelfContained() {
        for (String id : AGENT_SCHEMAS) {
            ObjectNode s = StructuredOutput.schema(id).orElseThrow(() -> new AssertionError("missing " + id));
            String json = s.toString();
            assertThat(json).as(id).doesNotContain("$ref").doesNotContain("$id").doesNotContain("$schema");
            assertThat(s.path("type").asString()).as(id).isEqualTo("object");
        }
    }

    @Test
    void disproverFormatNamesTheSchemaAndInlinesCommonDefinitions() {
        String json = StructuredOutput.schema("agent/disprover-result.schema.json").orElseThrow().toString();
        assertThat(json).contains("\"entrypoint_valid\"").contains("\"minLength\":1"); // from _common $defs/text
        assertThat(StructuredOutput.responseFormat("agent/disprover-result.schema.json")).hasValueSatisfying(f ->
                assertThat(f).containsEntry("type", "json_schema"));
        assertThat(StructuredOutput.name("agent/disprover-result.schema.json")).isEqualTo("disprover_result");
    }

    @Test
    void unknownSchemaGivesNoFormat() {
        assertThat(StructuredOutput.responseFormat("agent/nope.schema.json")).isEmpty();
        assertThat(StructuredOutput.responseFormat("")).isEmpty();
    }
}
