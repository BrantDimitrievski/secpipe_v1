### WO-E.13: AI-run section in the Benchmark scorecard (tier, disprover outcomes, sandbox, fixes)
Wave: 17   Depends on: WO-E.12   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · E
Suggested human owner: Brant Dimitrievski (reviewer: Elaine Huang)
Size: S

Goal (2–3 sentences): An AI-on Benchmark score is only meaningful if the disprover actually saw the candidates. When the budget or provider fails, `DisproverNode` writes `needs_validation`, which `ReportedSet` counts as reported, so a broken run scores like AI-off. The scorecard must say what the AI did and mark the run invalid when too many candidates were lost.

Context to read first (exact paths only): `secpipe-eval/src/main/java/ca/carleton/secpipe/eval/benchmark/BenchmarkScorecard.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/TestEvidenceNode.java`; `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/run/RunMetadata.java`.

Files you own (create/modify — nothing else): `secpipe-eval/src/main/java/ca/carleton/secpipe/eval/benchmark/AiRunSummary.java` (new), `secpipe-eval/src/main/java/ca/carleton/secpipe/eval/benchmark/BenchmarkScorecard.java`, `secpipe-eval/src/test/java/ca/carleton/secpipe/eval/benchmark/AiRunSummaryTest.java` (new), `secpipe-eval/src/test/resources/ca/carleton/secpipe/eval/benchmark/run-metadata-ai.json` (new), `scripts/eval/benchmark.sh`, `docs/work-orders/WO-E.13.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `findings.json`, `run-metadata.json` (`ai.models`, `ai.usage`, `budget`)   Interfaces produced: `BenchmarkScorecard --metadata FILE` (needs `--findings`); `scorecard.json` key `ai_run`; `scorecard.md` section "AI run (valid|invalid: ...)". Without `--metadata` both outputs are unchanged.

Implementation notes:
- Disprover outcome per code finding: rejected by LLM / by the deterministic refuter (verifier kind), dropped ("disprover output invalid"), unavailable ("disprover unavailable"), small-tier guardrail, refuted without an effective control, survived (LLM verifier, none of the above). Sent = all LLM outcomes plus dropped and unavailable.
- Invalid when nothing reached the disprover, or dropped + unavailable > 5 % of sent.
- `run-metadata.json` `budget.sandbox_runs_used` is always 0 (`RunMetadataBuilder` hardcodes it; `Budget` has no getter, a contract), so regression-test runs are counted from `test_evidence[].runs` (`pre_fix`). `test_evidence` and `remediate` each have their own `--max-sandbox-runs` allowance (separate counters).
- `benchmark.sh` passes `--metadata` only for an LLM provider, so the AI-off scorecard stays as it is.

Tests to write: every outcome counted; valid/invalid thresholds; blocker texts still match `DisproverNode`/`TestEvidenceNode` source; CLI adds the section only with `--metadata` and refuses `--metadata` without `--findings`.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-eval test -Dtest='AiRunSummaryTest,BenchmarkScorecard*Test'` → pass
- [ ] `bash scripts/eval/benchmark.sh --no-ai --dry-run` output unchanged
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: fixing `sandbox_runs_used` in run metadata (needs a `Budget` getter: contract order); changing how many survivors get a sandbox test.

Handoff note for next agent: with the default `--max-sandbox-runs 25`, at most 25 survivors (13 if every test needs a second generation) are tested; report "confirmed of at most 25 tested", not as precision.
