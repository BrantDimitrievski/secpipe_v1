package ca.carleton.secpipe.eval.benchmark;

import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What the AI half of a scan actually did, so an AI-on score can be trusted (WO-E.13): the disprover's model and tier,
 * how many candidates it saw and what became of them, and how far the sandbox budget reached.
 *
 * <p>Disprover outcomes are read from each code finding's verifier and blockers (the texts written by
 * {@code DisproverNode} and {@code TestEvidenceNode}; secpipe-eval does not depend on secpipe-agents). The summary is
 * {@link #valid} only when a provider answered and at most {@value #MAX_LOST_PERCENT} % of the candidates sent to the
 * disprover came back dropped (invalid output) or unavailable (budget or provider).
 */
public record AiRunSummary(String provider, String disproverModel, String disproverTier, int callsUsed,
        int maxAgentCalls, boolean budgetExhausted, int discardedOutputs, int sent, int rejectedByDisprover,
        int rejectedDeterministic, int survived, int guardrail, int noControl, int dropped, int unavailable,
        int testRuns, int maxSandboxRuns, int confirmed, int unverifiedSandboxBudget, int fixesAttempted,
        int fixed, boolean valid, String validity) {

    public static final int MAX_LOST_PERCENT = 5;

    // Blocker texts from secpipe-agents (DisproverNode, TestEvidenceNode); kept in step by AiRunSummaryTest.
    static final String DROPPED = "disprover output invalid";
    static final String UNAVAILABLE = "disprover unavailable";
    static final String NO_CONTROL = "the disprover refuted this candidate without citing an effective control";
    static final String SANDBOX_BUDGET = "sandbox run budget exhausted";

    public static AiRunSummary of(List<Finding> findings, RunMetadata meta) {
        int rejectedLlm = 0;
        int rejectedDet = 0;
        int survived = 0;
        int guardrail = 0;
        int noControl = 0;
        int dropped = 0;
        int unavailable = 0;
        int confirmed = 0;
        int sandboxBudget = 0;
        int attempted = 0;
        int fixed = 0;
        int testRuns = 0;
        for (Finding f : findings) {
            if (f.secpipe().category() != Finding.Category.CODE) {
                continue;
            }
            List<String> blockers = f instanceof Finding.NeedsValidation nv ? nv.blockers() : List.of();
            Optional<Finding.VerifierRef> disprover =
                    f.secpipe().verification().flatMap(Finding.Verification::disprover);
            boolean llm = disprover.map(r -> r.kind() == Finding.VerifierRef.Kind.LLM).orElse(false);
            boolean guarded = f.secpipe().verification().map(Finding.Verification::guardrailApplied).orElse(false);
            if (f instanceof Finding.Rejected) {
                if (llm) {
                    rejectedLlm++;
                } else {
                    rejectedDet++;
                }
            } else if (startsWith(blockers, DROPPED)) {
                dropped++;
            } else if (startsWith(blockers, UNAVAILABLE)) {
                unavailable++;
            } else if (guarded) {
                guardrail++;
            } else if (startsWith(blockers, NO_CONTROL)) {
                noControl++;
            } else if (llm) {
                survived++;
            }
            if (f instanceof Finding.Confirmed) {
                confirmed++;
            }
            if (startsWith(blockers, SANDBOX_BUDGET)) {
                sandboxBudget++;
            }
            // run-metadata's sandbox_runs_used is always 0 today, so count the test runs from the evidence itself.
            testRuns += f.secpipe().testEvidence().stream()
                    .filter(t -> t.phase() == Finding.TestEvidence.Phase.PRE_FIX).mapToInt(Finding.TestEvidence::runs)
                    .sum();
            if (!f.secpipe().fixAttempts().isEmpty()) {
                attempted++;
            }
            if (f.secpipe().remediationStatus().filter(s -> s == Finding.RemediationStatus.FIXED).isPresent()) {
                fixed++;
            }
        }
        int sent = rejectedLlm + survived + guardrail + noControl + dropped + unavailable;
        Optional<RunMetadata.ModelAssignment> model = meta.ai().models().stream()
                .filter(m -> m.role() == AgentRole.DISPROVER).findFirst();
        int discarded = meta.ai().usage().stream().mapToInt(RunMetadata.Usage::discardedOutputs).sum();
        String provider = lower(meta.ai().effectiveMode().name());
        String validity;
        if (sent == 0) {
            validity = "invalid: no candidate reached the disprover (provider " + provider + ")";
        } else if ((dropped + unavailable) * 100 > sent * MAX_LOST_PERCENT) {
            validity = "invalid: %d of %d disprover candidates were dropped or unavailable (limit %d %%)"
                    .formatted(dropped + unavailable, sent, MAX_LOST_PERCENT);
        } else {
            validity = "valid";
        }
        return new AiRunSummary(provider, model.map(RunMetadata.ModelAssignment::model).orElse("none"),
                model.map(m -> lower(m.tier().name())).orElse("none"), meta.budget().used(),
                meta.budget().maxAgentCalls(), meta.budget().exhausted(), discarded, sent, rejectedLlm, rejectedDet,
                survived, guardrail, noControl, dropped, unavailable, testRuns,
                meta.budget().maxSandboxRuns(), confirmed, sandboxBudget, attempted, fixed, sent > 0
                && validity.equals("valid"), validity);
    }

    private static boolean startsWith(List<String> blockers, String prefix) {
        return blockers.stream().anyMatch(b -> b.startsWith(prefix));
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** The {@code ai_run} object of {@code scorecard.json}. */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new TreeMap<>();
        m.put("provider", provider);
        m.put("disprover_model", disproverModel);
        m.put("disprover_tier", disproverTier);
        m.put("calls_used", callsUsed);
        m.put("max_agent_calls", maxAgentCalls);
        m.put("budget_exhausted", budgetExhausted);
        m.put("discarded_outputs", discardedOutputs);
        m.put("disprover_sent", sent);
        m.put("disprover_rejected", rejectedByDisprover);
        m.put("refuter_rejected", rejectedDeterministic);
        m.put("disprover_survived", survived);
        m.put("disprover_guardrail", guardrail);
        m.put("disprover_no_control", noControl);
        m.put("disprover_dropped", dropped);
        m.put("disprover_unavailable", unavailable);
        m.put("regression_test_runs", testRuns);
        m.put("max_sandbox_runs", maxSandboxRuns);
        m.put("confirmed", confirmed);
        m.put("unverified_sandbox_budget", unverifiedSandboxBudget);
        m.put("fixes_attempted", fixesAttempted);
        m.put("fixed", fixed);
        m.put("valid", valid);
        m.put("validity", validity);
        return m;
    }

    /** The "AI run" section of {@code scorecard.md}. */
    public String toMarkdown() {
        return """

                ## AI run (%s)

                Disprover: `%s` via %s, tier **%s**. LLM calls %d of %d%s; %d outputs discarded.

                | Disprover | Count |
                |---|---|
                | Sent to the disprover | %d |
                | Rejected | %d |
                | Survived | %d |
                | Kept by the small-tier guardrail | %d |
                | Refuted without an effective control (kept) | %d |
                | Dropped (invalid output) | %d |
                | Unavailable (budget or provider) | %d |
                | Rejected earlier by the deterministic refuter | %d |

                Regression-test sandbox runs %d (limit %d; fixes have their own %d); confirmed %d; left unverified \
                by the sandbox budget %d. Fixes attempted %d, fixed %d.
                """.formatted(validity, disproverModel, provider, disproverTier, callsUsed, maxAgentCalls,
                budgetExhausted ? " (budget exhausted)" : "", discardedOutputs, sent, rejectedByDisprover, survived,
                guardrail, noControl, dropped, unavailable, rejectedDeterministic, testRuns, maxSandboxRuns,
                maxSandboxRuns, confirmed, unverifiedSandboxBudget, fixesAttempted, fixed);
    }
}
