package ca.carleton.secpipe.agents.disprover;

import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.SOURCES;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.fake;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.fp;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.toolCandidate;
import static org.assertj.core.api.Assertions.assertThat;

import ca.carleton.secpipe.agents.prompt.DefaultPromptRenderer;
import ca.carleton.secpipe.agents.runner.AgentRunner;
import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.config.ProviderMode;
import ca.carleton.secpipe.contracts.finding.Candidate;
import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.pipeline.PipelineState;
import ca.carleton.secpipe.contracts.pipeline.RunContext;
import ca.carleton.secpipe.contracts.pipeline.StateDelta;
import ca.carleton.secpipe.contracts.spi.LlmClient;
import ca.carleton.secpipe.llm.FakeLlmClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** WO-G.14: per-candidate resume file, progress lines and bounded parallel calls in fingerprint order. */
class DisproverResumeTest {

    @TempDir
    Path dir;

    private static final class Log implements RunContext.RunLog {
        final List<String> lines = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void info(String msg) {
            lines.add("info " + msg);
        }

        @Override
        public void warn(String msg) {
            lines.add("warn " + msg);
        }

        @Override
        public void debug(String msg) {
            lines.add("debug " + msg);
        }
    }

    private static PipelineState state(List<Candidate> candidates) {
        return new PipelineState("run-1", null, Optional.empty(), Optional.empty(), List.of(), List.of(), candidates,
                Map.of(), Map.of(), List.of(), Map.of(), 0, 0, false, Map.of(), Optional.empty(), List.of(),
                Optional.empty());
    }

    private StateDelta run(LlmClient llm, Log log, Candidate... candidates) {
        AgentRunner runner = new AgentRunner(llm, new DefaultPromptRenderer(), AgentRunner.DiscardListener.NONE);
        return DisproverNode.disprove(state(List.of(candidates)), llm, runner, SOURCES, Optional.empty(), log,
                Optional.of(cacheFile()));
    }

    private Path cacheFile() {
        return dir.resolve(DisproverResultCache.FILE_NAME);
    }

    private List<String> cacheLines() throws Exception {
        return Files.isRegularFile(cacheFile()) ? Files.readAllLines(cacheFile(), StandardCharsets.UTF_8) : List.of();
    }

    @Test
    void secondRunOverTheSameCacheMakesNoLlmCallsAndGivesIdenticalRecords() throws Exception {
        Candidate[] cs = {toolCandidate(3, "CASE_SURVIVES"), toolCandidate(1, "CASE_REFUTED")};
        FakeLlmClient first = fake();
        StateDelta d1 = run(first, new Log(), cs);
        assertThat(first.calls()).hasSize(2);
        assertThat(cacheLines()).hasSize(2);

        FakeLlmClient second = fake();
        Log log = new Log();
        StateDelta d2 = run(second, log, cs);

        assertThat(second.calls()).isEmpty();
        assertThat(d2).isEqualTo(d1);
        assertThat(log.lines).contains("info disprover: 1 of 2 " + fp(1) + " rejected (cached)",
                "info disprover: 2 of 2 " + fp(3) + " survives (cached)");
        assertThat(cacheLines()).hasSize(2);
    }

    @Test
    void corruptCacheLineIsSkippedWithAWarningAndTheRestIsReused() throws Exception {
        run(fake(), new Log(), toolCandidate(1, "CASE_REFUTED"));
        List<String> lines = new ArrayList<>(cacheLines());
        lines.add(0, "{not json");
        lines.add("{\"key\":\"x\",\"result\":{\"verdict\":\"nonsense\"}}");
        Files.write(cacheFile(), lines, StandardCharsets.UTF_8);

        FakeLlmClient llm = fake();
        Log log = new Log();
        StateDelta d = run(llm, log, toolCandidate(1, "CASE_REFUTED"));

        assertThat(llm.calls()).isEmpty();
        assertThat(d.putRecords()).singleElement().isInstanceOf(Finding.Rejected.class);
        assertThat(log.lines).filteredOn(l -> l.startsWith("warn disprover cache: skipping unreadable line"))
                .hasSize(2);
    }

    @Test
    void droppedAndUnavailableOutcomesAreNotCachedAndAreRetried() throws Exception {
        Candidate[] cs = {toolCandidate(2, "CASE_UNGROUNDED"), toolCandidate(5, "CASE_OUTAGE")};
        FakeLlmClient first = fake();
        run(first, new Log(), cs);
        assertThat(cacheLines()).isEmpty();

        FakeLlmClient second = fake();
        Log log = new Log();
        run(second, log, cs);
        assertThat(second.calls()).hasSameSizeAs(first.calls()).isNotEmpty();
        assertThat(log.lines).contains("info disprover: 1 of 2 " + fp(2) + " dropped",
                "info disprover: 2 of 2 " + fp(5) + " unavailable");
    }

    @Test
    void progressLinesAndUsageTotalsAreLogged() {
        Log log = new Log();
        run(fake(), log, toolCandidate(3, "CASE_SURVIVES"), toolCandidate(1, "CASE_REFUTED"));

        assertThat(log.lines).contains("info disprover: 1 of 2 " + fp(1) + " rejected",
                "info disprover: 2 of 2 " + fp(3) + " survives");
        assertThat(log.lines).filteredOn(l -> l.startsWith("info disprover: llm usage so far: 2 calls, "))
                .hasSize(1);
    }

    @Test
    void parallelCallsCompletingOutOfOrderStillGiveRecordsInFingerprintOrder() {
        Delayed llm = new Delayed(fake(), fp(1));
        StateDelta d = run(llm, new Log(), toolCandidate(3, "CASE_SURVIVES"), toolCandidate(1, "CASE_REFUTED"));

        // fp(1)'s call waited until fp(3)'s had finished; run one at a time, fp(3) would not have started yet
        assertThat(llm.completed).containsExactly(fp(3), fp(1));
        assertThat(d.putRecords()).extracting(Finding::fingerprint).containsExactly(fp(1), fp(3));
        assertThat(d.putRecords().get(0)).isInstanceOf(Finding.Rejected.class);
        assertThat(d.putSurvivorDrafts()).containsOnlyKeys(fp(3));
    }

    /** Reports a real provider mode (so calls run in parallel) and holds the {@code slow} call until another ends. */
    private static final class Delayed implements LlmClient {
        final FakeLlmClient inner;
        final String slow;
        final CountDownLatch otherDone = new CountDownLatch(1);
        final List<String> completed = Collections.synchronizedList(new ArrayList<>());

        Delayed(FakeLlmClient inner, String slow) {
            this.inner = inner;
            this.slow = slow;
        }

        @Override
        public ProviderMode mode() {
            return ProviderMode.ANTHROPIC;
        }

        @Override
        public ModelInfo modelFor(AgentRole role) {
            return inner.modelFor(role);
        }

        @Override
        public Response complete(AgentRole role, Request request)
                throws LlmUnavailableException, BudgetExhaustedException {
            String user = request.userPrompt();
            String fp = List.of(fp(1), fp(3)).stream().filter(user::contains).findFirst().orElseThrow();
            if (fp.equals(slow)) {
                try {
                    otherDone.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Response r = inner.complete(role, request);
            completed.add(fp);
            if (!fp.equals(slow)) {
                otherDone.countDown();
            }
            return r;
        }
    }
}
