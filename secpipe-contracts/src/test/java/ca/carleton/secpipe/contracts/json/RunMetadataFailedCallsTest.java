package ca.carleton.secpipe.contracts.json;

import static org.assertj.core.api.Assertions.assertThat;

import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.config.ProviderMode;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import ca.carleton.secpipe.contracts.spi.LlmClient;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** WO-CC.4: {@code ai.usage[].failed_calls} and the {@code LlmClient.recordDiscardedOutput} default. */
class RunMetadataFailedCallsTest {

    private static String example() throws IOException {
        try (InputStream in = RunMetadataFailedCallsTest.class.getResourceAsStream(
                "/examples/run-metadata-complete.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static RunMetadata withUsage(RunMetadata m, RunMetadata.Usage u) {
        RunMetadata.Ai a = m.ai();
        RunMetadata.Ai ai = new RunMetadata.Ai(a.requestedMode(), a.effectiveMode(), a.fallbacks(), a.models(),
                List.of(u), a.guardrailDowngrades(), a.promptsHash());
        return new RunMetadata(m.schemaVersion(), m.runId(), m.secpipeVersion(), m.startedAt(), m.finishedAt(),
                m.terminalState(), m.incompleteReason(), m.profile(), m.scope(), m.target(), ai, m.budget(), m.tools(),
                m.stageTimingsMs(), m.sandbox(), m.priorRun(), m.counts(), m.validators());
    }

    @Test
    void failedCallsRoundTripAndAreWrittenOnlyWhenNonZero() throws Exception {
        RunMetadata base = RunMetadataCodec.read(example());
        RunMetadata failed = withUsage(base, new RunMetadata.Usage(AgentRole.DISPROVER, 9, 2, 1, 900, 90,
                Optional.empty(), 4));
        String json = RunMetadataCodec.write(failed);
        assertThat(json).containsPattern("\"failed_calls\" ?: ?4");
        assertThat(RunMetadataCodec.read(json).ai().usage().get(0).failedCalls()).isEqualTo(4);

        String none = RunMetadataCodec.write(withUsage(base, new RunMetadata.Usage(AgentRole.DISPROVER, 9, 2, 1,
                900, 90, Optional.empty())));
        assertThat(none).doesNotContain("failed_calls");
        assertThat(RunMetadataCodec.read(none).ai().usage().get(0).failedCalls()).isZero();
    }

    @Test
    void recordDiscardedOutputDefaultsToDoingNothing() {
        LlmClient client = new LlmClient() {
            @Override public ProviderMode mode() { return ProviderMode.NONE; }
            @Override public ModelInfo modelFor(AgentRole role) { throw new UnsupportedOperationException(); }
            @Override public Response complete(AgentRole role, Request request) {
                throw new UnsupportedOperationException();
            }
        };
        client.recordDiscardedOutput(AgentRole.HUNTER);
        assertThat(client.usageSnapshot().usage()).isEmpty();
    }
}
