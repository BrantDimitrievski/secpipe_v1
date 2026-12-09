package ca.carleton.secpipe.agents.disprover;

import ca.carleton.secpipe.agents.prompt.DefaultPromptRenderer;
import ca.carleton.secpipe.agents.runner.AgentOutcome;
import ca.carleton.secpipe.agents.runner.AgentRunner;
import ca.carleton.secpipe.agents.runner.GroundingContext;
import ca.carleton.secpipe.contracts.agent.AgentOutputs.ControlExamined;
import ca.carleton.secpipe.contracts.agent.AgentOutputs.DisproverResult;
import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.config.ProviderMode;
import ca.carleton.secpipe.contracts.finding.Candidate;
import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.finding.Finding.VerifierRef;
import ca.carleton.secpipe.contracts.finding.Finding.VerifierRef.CapabilityTier;
import ca.carleton.secpipe.contracts.json.ReconFactsCodec;
import ca.carleton.secpipe.contracts.pipeline.PipelineNode;
import ca.carleton.secpipe.contracts.pipeline.PipelineState;
import ca.carleton.secpipe.contracts.pipeline.RunContext;
import ca.carleton.secpipe.contracts.pipeline.StateDelta;
import ca.carleton.secpipe.contracts.recon.ReconFacts;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import ca.carleton.secpipe.contracts.spi.LlmClient;
import ca.carleton.secpipe.contracts.spi.SourceIndex;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pipeline node {@code disprove} (WO-G.4, PLAN Part 5 §A7). Runs after the deterministic refuter.
 *
 * <p>For every normalized code candidate that has no {@code rejected} or {@code confirmed} record yet, in fingerprint
 * order, it runs one fresh {@link DisproverAgent} through {@link AgentRunner} (no shared conversation state) and maps
 * the outcome:
 * <ul>
 *   <li>{@code Ok} + {@code rejected} with at least one effective, grounded control: a {@code rejected} record,
 *       unless the routed tier is {@code small} and the candidate is tool-flagged, in which case the guardrail
 *       makes it {@code needs_validation} (a small model is never the sole reason a tool finding is rejected);</li>
 *   <li>{@code Ok} + {@code rejected} citing no effective control: {@code needs_validation};</li>
 *   <li>{@code Ok} + {@code confirmed}/{@code needs_validation} (survives): the result goes to
 *       {@code StateDelta.putSurvivorDrafts} for test generation (WO-G.7), and a {@code needs_validation} record
 *       with blocker {@value #SURVIVOR_BLOCKER} is written from the survivor's result (PLAN §4.2), so a survivor
 *       is never lost when test evidence is skipped; WO-G.7 later replaces that record;</li>
 *   <li>{@code Dropped} (invalid or ungrounded output on every fresh attempt) or {@code Unavailable}:
 *       {@code needs_validation} with the reason as blocker.</li>
 * </ul>
 * With AI off ({@code mode()==NONE}) the node changes nothing.
 */
public final class DisproverNode implements PipelineNode {

    public static final String ID = "disprove";

    static final String GUARDRAIL_BLOCKER = "a small-tier disprover refuted this tool-flagged candidate; a small model "
            + "alone never rejects a tool finding, so it needs a strong/standard or deterministic second verifier";
    static final String SURVIVOR_BLOCKER = "awaiting regression test evidence";
    // shortcut: fixed parallelism of 50 (owner decision; 4 took over an hour on the Benchmark); a key with low rate
    // limits will see 429s and back off. Configurable only via a contract order.
    static final int PARALLELISM = 50;
    static final int PROGRESS_EVERY = 25;
    static final String NO_CONTROL_BLOCKER = "the disprover refuted this candidate without citing an effective control";

    public DisproverNode() {
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean requiresLlm() {
        return true;
    }

    @Override
    public boolean usesSandbox() {
        return false;
    }

    @Override
    public Result apply(PipelineState state, RunContext ctx) {
        if (ctx.llm().mode() == ProviderMode.NONE) {
            return Result.next(StateDelta.empty());
        }
        Path factsFile = ctx.workDir().resolve(ReconFactsCodec.FILE_NAME);
        Optional<ReconFacts> facts = Files.isRegularFile(factsFile)
                ? Optional.of(ReconFactsCodec.read(factsFile)) : Optional.empty();
        AgentRunner runner = new AgentRunner(ctx.llm(), new DefaultPromptRenderer(),
                (role, agentId, attempt, reason) -> ctx.log().warn("discarded " + agentId + " output (attempt "
                        + attempt + "): " + reason));
        return Result.next(disprove(state, ctx.llm(), runner, ProjectSourceIndex.of(state), facts, ctx.log(),
                Optional.of(ctx.workDir().resolve(DisproverResultCache.FILE_NAME))));
    }

    /** The node's work with its collaborators passed in (used by {@link #apply} and by tests). */
    static StateDelta disprove(PipelineState state, LlmClient llm, AgentRunner runner, SourceIndex sources,
                               Optional<ReconFacts> facts, RunContext.RunLog log) {
        return disprove(state, llm, runner, sources, facts, log, Optional.empty());
    }

    /**
     * As above, resuming from and appending to {@code cacheFile} (WO-G.14): a todo candidate whose resume key is
     * cached reuses that {@code Ok} result without an LLM call. Calls run {@link #PARALLELISM} at a time (one at a
     * time for the fake provider, whose multi-reply fixtures depend on call order); records and drafts are still
     * built in fingerprint order, so output is byte-stable.
     */
    static StateDelta disprove(PipelineState state, LlmClient llm, AgentRunner runner, SourceIndex sources,
                               Optional<ReconFacts> facts, RunContext.RunLog log, Optional<Path> cacheFile) {
        if (llm.mode() == ProviderMode.NONE) {
            return StateDelta.empty();
        }
        DisproverContextBuilder builder = new DisproverContextBuilder(sources, facts);
        List<Candidate> todo = new ArrayList<>();
        for (Candidate c : state.candidates()) {
            if (c.fingerprint().isEmpty() || c.category() != Finding.Category.CODE || c.trace().isEmpty()) {
                continue;
            }
            Finding prior = state.records().get(c.fingerprint().get());
            if (prior != null && prior.verdict() != Finding.Verdict.NEEDS_VALIDATION) {
                continue;
            }
            todo.add(c);
        }
        todo.sort(Comparator.comparing(c -> c.fingerprint().get()));

        DisproverResultCache cache = DisproverResultCache.load(cacheFile, log);
        LlmClient.ModelInfo model = llm.modelFor(AgentRole.DISPROVER);
        int parallelism = llm.mode() == ProviderMode.FAKE ? 1 : PARALLELISM;
        List<Future<AgentOutcome<DisproverResult>>> outcomes = new ArrayList<>();
        List<Boolean> fromCache = new ArrayList<>();
        List<Finding> records = new ArrayList<>();
        Map<String, DisproverResult> drafts = new TreeMap<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(parallelism)) {
            for (Candidate c : todo) {
                String fp = c.fingerprint().get();
                DisproverInput input = builder.build(c);
                String key = DisproverResultCache.key(model.modelId(), input);
                Optional<DisproverResultCache.Entry> hit = cache.get(key);
                fromCache.add(hit.isPresent());
                if (hit.isPresent()) {
                    DisproverResultCache.Entry e = hit.get();
                    outcomes.add(CompletableFuture.completedFuture(
                            new AgentOutcome.Ok<>(e.result(), e.attempts(), e.agentId(), model)));
                    continue;
                }
                outcomes.add(pool.submit(() -> {
                    AgentOutcome<DisproverResult> o = runWithHints(runner, input,
                            GroundingContext.of(sources, Set.of(fp)));
                    if (o instanceof AgentOutcome.Ok<DisproverResult> ok) {
                        cache.append(key, fp, ok);
                    }
                    return o;
                }));
            }
            // Collected in fingerprint order on this thread, so records, drafts and log lines are deterministic.
            for (int i = 0; i < todo.size(); i++) {
                Candidate c = todo.get(i);
                String fp = c.fingerprint().get();
                AgentOutcome<DisproverResult> outcome = await(outcomes.get(i));
                String shown = switch (outcome) {
                    case AgentOutcome.Ok<DisproverResult> ok -> {
                        DisproverResult r = ok.value();
                        if (r.verdict() != Finding.Verdict.REJECTED) {
                            drafts.put(fp, r);
                            records.add(survivor(c, r, ok));
                            log.info("disprover: " + fp + " survives (" + lower(r.verdict().name()) + ")");
                            yield "survives";
                        }
                        Finding f = refuted(c, r, ok);
                        records.add(f);
                        yield lower(f.verdict().name());
                    }
                    case AgentOutcome.Dropped<DisproverResult> d -> {
                        log.warn("disprover: " + fp + " dropped: " + d.reason());
                        records.add(needsValidation(c, "disprover output invalid after " + d.attempts()
                                + " fresh attempts", Optional.empty(), false));
                        yield "dropped";
                    }
                    case AgentOutcome.Unavailable<DisproverResult> u -> {
                        log.warn("disprover: " + fp + " not verified: " + u.reason());
                        records.add(needsValidation(c, "disprover unavailable: " + u.reason(), Optional.empty(),
                                false));
                        yield "unavailable";
                    }
                };
                log.info("disprover: " + (i + 1) + " of " + todo.size() + " " + fp + " " + shown
                        + (fromCache.get(i) ? " (cached)" : ""));
                if ((i + 1) % PROGRESS_EVERY == 0 || i + 1 == todo.size()) {
                    logUsage(llm, log);
                }
            }
        }
        if (records.isEmpty() && drafts.isEmpty()) {
            return StateDelta.empty();
        }
        StateDelta e = StateDelta.empty();
        return new StateDelta(e.environment(), e.profile(), e.diffScope(), e.newLedgerUnits(), e.ledgerUpdates(),
                e.replaceCandidates(), e.addCandidates(), List.copyOf(records), Map.copyOf(drafts), e.toolRuns(),
                e.timingsMs(), e.hunterWave(), e.criticPasses(), e.criticSaysStop(), e.fixAttemptsByFingerprint(),
                e.prior(), e.notes(), e.incompleteReason());
    }

    /**
     * Up to {@link AgentRunner#MAX_ATTEMPTS} fresh disprovers, one call each. A discarded answer is still thrown away
     * whole and never repaired; the next disprover is only told why, in fixed wording (WO-G.21). On qwen4, 9 of the
     * 10 false positives left on the Benchmark were candidates whose three blind attempts all slipped on the schema.
     */
    static AgentOutcome<DisproverResult> runWithHints(AgentRunner runner, DisproverInput input,
                                                      GroundingContext grounding) {
        Set<String> hints = new LinkedHashSet<>();
        String last = "";
        for (int attempt = 1; attempt <= AgentRunner.MAX_ATTEMPTS; attempt++) {
            AgentOutcome<DisproverResult> o = runner.run(new DisproverAgent(),
                    input.withPriorRejections(List.copyOf(hints)), grounding, 1);
            switch (o) {
                case AgentOutcome.Ok<DisproverResult> ok -> {
                    return new AgentOutcome.Ok<>(ok.value(), attempt, ok.agentId(), ok.model());
                }
                case AgentOutcome.Unavailable<DisproverResult> u -> {
                    return new AgentOutcome.Unavailable<>(u.reason(), attempt);
                }
                case AgentOutcome.Dropped<DisproverResult> d -> {
                    last = d.reason();
                    hints.add(hint(d.reason()));
                }
            }
        }
        return new AgentOutcome.Dropped<>("agent output invalid " + AgentRunner.MAX_ATTEMPTS + " times; last: "
                + last.replaceFirst("^agent output invalid 1 times; last: ", ""), AgentRunner.MAX_ATTEMPTS);
    }

    private static final Pattern MISSING = Pattern.compile("(/[a-z_0-9/]*): violates \\S+: required property "
            + "'([a-z_]+)' not found");
    private static final Pattern WRONG_TYPE = Pattern.compile("(/[a-z_0-9/]*): violates \\S+: [a-z]+ found, "
            + "([a-z]+) expected");

    /** Fixed guidance for one discard reason. Only schema property names and JSON types are echoed. */
    static String hint(String reason) {
        Matcher missing = MISSING.matcher(reason);
        if (missing.find()) {
            return "an earlier answer left out the required property `" + missing.group(2) + "`"
                    + (missing.group(1).length() > 1 ? " inside `" + missing.group(1) + "`" : "");
        }
        Matcher type = WRONG_TYPE.matcher(reason);
        if (type.find()) {
            return "an earlier answer used the wrong JSON type at `" + type.group(1) + "`: the schema wants "
                    + (type.group(2).equals("object") ? "an object" : type.group(2)) + " there";
        }
        if (reason.contains("empty reply")) {
            return "an earlier answer was empty: reason briefly, then write the JSON object";
        }
        if (reason.contains("malformed JSON")) {
            return "an earlier answer was not one complete JSON object: check quotes, commas and closing brackets";
        }
        if (reason.contains("is not defined in the schema")) {
            return "an earlier answer added a property the schema does not define: use only the schema's property "
                    + "names";
        }
        if (reason.contains("must not be valid")) {
            return "an earlier answer mixed fields from different verdicts: include exactly the fields listed for "
                    + "your verdict and leave the others out";
        }
        if (reason.contains("ungrounded output")) {
            return "an earlier answer cited a file or line that is not in the data blocks: cite only lines shown";
        }
        return "an earlier answer did not validate against the schema: follow it exactly";
    }

    private static AgentOutcome<DisproverResult> await(Future<AgentOutcome<DisproverResult>> f) {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the disprover", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            if (e.getCause() instanceof Error err) {
                throw err;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private static void logUsage(LlmClient llm, RunContext.RunLog log) {
        long calls = 0;
        long in = 0;
        long out = 0;
        for (RunMetadata.Usage u : llm.usageSnapshot().usage()) {
            calls += u.calls();
            in += u.inputTokens();
            out += u.outputTokens();
        }
        log.info("disprover: llm usage so far: " + calls + " calls, " + in + " input tokens, " + out
                + " output tokens");
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** Whether a tool reported this candidate (alone or merged with a hunter). */
    static boolean toolFlagged(Candidate c) {
        return c.origin() == Finding.Origin.TOOL || !c.toolSources().isEmpty();
    }

    private static VerifierRef ref(AgentOutcome.Ok<DisproverResult> ok) {
        return new VerifierRef(VerifierRef.Kind.LLM, Optional.of(ok.agentId()),
                Optional.of(ok.model().provider().cliName()), Optional.of(ok.model().modelId()),
                Optional.ofNullable(ok.model().tier()), Optional.empty());
    }

    /**
     * The {@code needs_validation} record for a survivor (PLAN §4.2), built from the disprover's result: its root
     * cause, trace and evidence, falling back to the candidate's when the result lacks them (or its trace does not
     * end at a sink, F2). No severity (F5); the candidate's {@code tool_severity_hint} is kept.
     */
    private static Finding survivor(Candidate c, DisproverResult r, AgentOutcome.Ok<DisproverResult> ok) {
        String rootCause = r.rootCause().filter(s -> !s.isBlank()).orElse(rootCause(c));
        List<Finding.TraceStep> trace = r.trace().stream()
                .map(s -> new Finding.TraceStep(s.kind(), s.file(), s.line(), s.scope(), s.description()))
                .toList();
        if (trace.isEmpty() || trace.get(trace.size() - 1).kind() != Finding.TraceKind.SINK) {
            trace = c.trace();
        }
        List<Finding.Evidence> evidence = r.evidence().stream()
                .map(e -> new Finding.Evidence(e.file(), e.line(), nonBlank(e.description(), "evidence")))
                .toList();
        if (evidence.isEmpty()) {
            evidence = evidence(c);
        }
        Finding.ValidationPlan plan = r.validationPlan().orElse(new Finding.ValidationPlan(Optional.of(
                "Generate and run a failing regression test for the cited trace (test evidence)."), Optional.empty()));
        return new Finding.NeedsValidation(c.fingerprint().get(), title(c), description(c), rootCause, trace,
                evidence, List.of(SURVIVOR_BLOCKER), plan, ext(c, Optional.of(ref(ok)), false, false));
    }

    private static Finding refuted(Candidate c, DisproverResult r, AgentOutcome.Ok<DisproverResult> ok) {
        VerifierRef ref = ref(ok);
        boolean effectiveControl = r.controlsExamined().stream().anyMatch(ControlExamined::effective);
        if (!effectiveControl) {
            return needsValidation(c, NO_CONTROL_BLOCKER, Optional.of(ref), false);
        }
        if (ok.model().tier() == CapabilityTier.SMALL && toolFlagged(c)) {
            return needsValidation(c, GUARDRAIL_BLOCKER, Optional.of(ref), true);
        }
        String reason = r.reason().filter(s -> !s.isBlank()).orElse("refuted by the disprover");
        return new Finding.Rejected(c.fingerprint().get(), title(c), description(c), rootCause(c), c.trace(),
                evidence(c), reason, ext(c, Optional.of(ref), false, true));
    }

    private static Finding needsValidation(Candidate c, String blocker, Optional<VerifierRef> ref, boolean guardrail) {
        Finding.ValidationPlan plan = new Finding.ValidationPlan(Optional.of("Review the cited trace by hand, or "
                + "re-run SecPipe with a strong or standard disprover model."), Optional.empty());
        return new Finding.NeedsValidation(c.fingerprint().get(), title(c), description(c), rootCause(c), c.trace(),
                evidence(c), List.of(blocker), plan, ext(c, ref, guardrail, false));
    }

    private static Finding.SecPipeExt ext(Candidate c, Optional<VerifierRef> ref, boolean guardrail,
                                          boolean rejected) {
        Optional<Finding.Verification> verification = ref.map(r ->
                new Finding.Verification(Optional.of(r), Optional.empty(), Optional.empty(), guardrail));
        // F5: tool_severity_hint is allowed only on needs_validation records.
        Optional<Finding.Score5> hint = rejected ? Optional.empty() : c.toolSeverityHint();
        return new Finding.SecPipeExt(c.category(), c.origin(), c.toolSources(), c.cwe(), c.cve(), Optional.empty(),
                c.dependency(), hint, c.confidenceHint(), List.of(), List.of(), Optional.empty(),
                Optional.empty(), verification, c.ledgerUnits(), Optional.empty(), Optional.empty());
    }

    private static String title(Candidate c) {
        return nonBlank(c.title(), "candidate " + c.fingerprint().get());
    }

    private static String description(Candidate c) {
        return nonBlank(c.message(), title(c));
    }

    private static String rootCause(Candidate c) {
        return nonBlank(c.claimedRootCause(), description(c));
    }

    private static List<Finding.Evidence> evidence(Candidate c) {
        if (!c.evidence().isEmpty()) {
            return c.evidence();
        }
        Finding.TraceStep sink = c.trace().get(c.trace().size() - 1);
        return List.of(new Finding.Evidence(sink.file(), sink.line(), nonBlank(sink.description(), "sink")));
    }

    private static String nonBlank(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }
}
