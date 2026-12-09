package ca.carleton.secpipe.eval.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.finding.Finding.VerifierRef;
import ca.carleton.secpipe.contracts.json.RunMetadataCodec;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AiRunSummaryTest {

    private static final VerifierRef LLM = new VerifierRef(VerifierRef.Kind.LLM, Optional.of("disprover-1"),
            Optional.of("openai-compatible"), Optional.of("qwen/qwen4-35b-a3b"),
            Optional.of(VerifierRef.CapabilityTier.STANDARD), Optional.empty());
    private static final VerifierRef REFUTER = new VerifierRef(VerifierRef.Kind.DETERMINISTIC, Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.of("refuter.value_overwritten"));

    @TempDir
    Path tmp;

    private static RunMetadata meta() {
        return RunMetadataCodec.read(BenchmarkScorecardFixtures.resource("run-metadata-ai.json"));
    }

    private static Finding.SecPipeExt ext(Optional<VerifierRef> v, boolean guardrail, List<Finding.TestEvidence> te,
                                          List<Finding.FixAttempt> fixes, Optional<Finding.RemediationStatus> status) {
        return new Finding.SecPipeExt(Finding.Category.CODE, Finding.Origin.TOOL, List.of(), List.of("CWE-89"),
                List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), te, fixes, status,
                Optional.empty(), v.map(r -> new Finding.Verification(Optional.of(r), Optional.empty(), Optional.empty(),
                guardrail)), List.of(), Optional.empty(), Optional.empty());
    }

    private static Finding nv(int i, String blocker, Optional<VerifierRef> v, boolean guardrail,
                              List<Finding.TestEvidence> te) {
        return new Finding.NeedsValidation("code:CWE-89:" + i, "t", "d", "c", List.of(new Finding.TraceStep(
                Finding.TraceKind.SINK, "A.java", 1, "m", "s")), List.of(), List.of(blocker),
                new Finding.ValidationPlan(Optional.empty(), Optional.empty()), ext(v, guardrail, te, List.of(),
                Optional.empty()));
    }

    private static Finding rejected(int i, VerifierRef v) {
        return new Finding.Rejected("code:CWE-89:" + i, "t", "d", "c", List.of(), List.of(), "refuted",
                ext(Optional.of(v), false, List.of(), List.of(), Optional.empty()));
    }

    private static Finding.TestEvidence run(String id) {
        return new Finding.TestEvidence(id, Finding.TestEvidence.Phase.PRE_FIX, Optional.empty(), Optional.empty(),
                Finding.TestEvidence.Outcome.PASSED, 1, Optional.empty(), Optional.of("passed"), Optional.empty());
    }

    private static List<Finding> findings() {
        List<Finding> out = new ArrayList<>();
        out.add(rejected(1, LLM));
        out.add(rejected(2, LLM));
        out.add(rejected(3, REFUTER));
        out.add(nv(4, "regression test passed on the unpatched code", Optional.of(LLM), false,
                List.of(run("te-4-1"), run("te-4-2"))));
        out.add(nv(5, "sandbox run budget exhausted (--max-sandbox-runs=10)", Optional.of(LLM), false, List.of()));
        out.add(nv(6, "a small-tier disprover refuted this tool-flagged candidate", Optional.of(LLM), true,
                List.of()));
        out.add(nv(7, AiRunSummary.NO_CONTROL, Optional.of(LLM), false, List.of()));
        out.add(nv(8, "disprover output invalid after 3 fresh attempts", Optional.empty(), false, List.of()));
        out.add(nv(9, "disprover unavailable: call budget exhausted", Optional.empty(), false, List.of()));
        Finding.FixAttempt fix = new Finding.FixAttempt(1, Optional.empty(), Optional.empty(),
                Finding.FixAttempt.Outcome.FIXED, Optional.of(true), Optional.of(true), Optional.of(true), List.of(),
                Optional.empty());
        Finding c = BenchmarkScorecardFixtures.confirmed(10, "CWE-89");
        Finding.Confirmed base = (Finding.Confirmed) c;
        out.add(new Finding.Confirmed(base.fingerprint(), base.title(), base.description(), base.rootCause(),
                base.intendedBehavior(), base.trace(), base.evidence(), base.conditions(), base.execution(),
                base.remediation(), base.severity(), base.confidence(), ext(Optional.of(LLM), false,
                List.of(run("te-10-1")), List.of(fix), Optional.of(Finding.RemediationStatus.FIXED))));
        return out;
    }

    @Test
    void countsEveryDisproverOutcomeSandboxUseAndFixes() {
        AiRunSummary s = AiRunSummary.of(findings(), meta());

        assertThat(s.disproverModel()).isEqualTo("qwen/qwen4-35b-a3b");
        assertThat(s.disproverTier()).isEqualTo("standard");
        assertThat(s.discardedOutputs()).isEqualTo(1);
        assertThat(s.rejectedByDisprover()).isEqualTo(2);
        assertThat(s.rejectedDeterministic()).isEqualTo(1);
        assertThat(s.survived()).isEqualTo(3); // 4, 5 and the confirmed 10
        assertThat(s.guardrail()).isEqualTo(1);
        assertThat(s.noControl()).isEqualTo(1);
        assertThat(s.dropped()).isEqualTo(1);
        assertThat(s.unavailable()).isEqualTo(1);
        assertThat(s.sent()).isEqualTo(9);
        assertThat(s.testRuns()).isEqualTo(3);
        assertThat(s.confirmed()).isEqualTo(1);
        assertThat(s.unverifiedSandboxBudget()).isEqualTo(1);
        assertThat(s.fixesAttempted()).isEqualTo(1);
        assertThat(s.fixed()).isEqualTo(1);
        assertThat(s.valid()).as("2 of 9 lost is above 5 %%").isFalse();
        assertThat(s.validity()).startsWith("invalid: 2 of 9");
    }

    @Test
    void validWhenFewAreLostAndInvalidWhenNothingReachedTheDisprover() {
        List<Finding> many = new ArrayList<>(findings().subList(0, 7));
        for (int i = 20; i < 60; i++) {
            many.add(rejected(i, LLM));
        }
        assertThat(AiRunSummary.of(many, meta()).valid()).isTrue();
        AiRunSummary none = AiRunSummary.of(List.of(rejected(1, REFUTER)), meta());
        assertThat(none.valid()).isFalse();
        assertThat(none.validity()).contains("no candidate reached the disprover");
    }

    @Test
    void blockerTextsMatchTheAgentsThatWriteThem() throws Exception {
        Path agents = Path.of("").toAbsolutePath();
        while (agents != null && !Files.isDirectory(agents.resolve("secpipe-agents"))) {
            agents = agents.getParent();
        }
        Path src = agents.resolve("secpipe-agents/src/main/java/ca/carleton/secpipe/agents");
        String disprover = Files.readString(src.resolve("disprover/DisproverNode.java"));
        String evidence = Files.readString(src.resolve("evidence/TestEvidenceNode.java"));
        assertThat(disprover).contains("\"" + AiRunSummary.DROPPED + " after \"")
                .contains("\"" + AiRunSummary.UNAVAILABLE + ": \"").contains(AiRunSummary.NO_CONTROL);
        assertThat(evidence).contains("\"" + AiRunSummary.SANDBOX_BUDGET + " (--max-sandbox-runs=\"");
    }

    @Test
    void scorecardCliAddsTheAiSectionOnlyWithMetadata() throws Exception {
        Path csv = tmp.resolve("expected.csv");
        Files.writeString(csv, BenchmarkScorecardFixtures.resource("expected-mini.csv"));
        Path findings = tmp.resolve("findings.json");
        Files.writeString(findings, ca.carleton.secpipe.contracts.json.ContractJson.writeFindings(
                BenchmarkScorecardFixtures.findings()));
        Path meta = tmp.resolve("run-metadata.json");
        Files.writeString(meta, BenchmarkScorecardFixtures.resource("run-metadata-ai.json"));

        assertThat(BenchmarkScorecard.run(new String[] {"--expected", csv.toString(), "--findings",
                findings.toString(), "--metadata", meta.toString(), "--out", tmp.resolve("ai").toString()})).isZero();
        assertThat(Files.readString(tmp.resolve("ai/scorecard.md"))).contains("## AI run (invalid: no candidate")
                .contains("tier **standard**");
        assertThat(Files.readString(tmp.resolve("ai/scorecard.json"))).contains("\"ai_run\"")
                .containsPattern("\"disprover_tier\" ?: ?\"standard\"");

        assertThat(BenchmarkScorecard.run(new String[] {"--expected", csv.toString(), "--findings",
                findings.toString(), "--out", tmp.resolve("plain").toString()})).isZero();
        assertThat(Files.readString(tmp.resolve("plain/scorecard.json"))).doesNotContain("ai_run");
        assertThat(BenchmarkScorecard.run(new String[] {"--expected", csv.toString(), "--metadata", meta.toString(),
                "--sarif", findings.toString(), "--out", tmp.toString()})).as("--metadata needs --findings")
                .isEqualTo(2);
    }
}
