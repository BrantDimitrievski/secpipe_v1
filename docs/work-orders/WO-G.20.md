### WO-G.20: Show the disprover the code its verdict turns on
Wave: 21   Depends on: WO-G.18   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: M

Goal (2–3 sentences): The first real Benchmark run (Sonnet 5.5, 2026-12-09) scored TPR 78.3 %, FPR 30.8 %. Its own data show why: 260 of the 273 surviving false positives were kept as `needs_validation` with a blocker like "the body of `Test.doSomething` is not visible", because the disprover is shown only the methods on the trace, and 29 real cases were rejected for two repeatable reasons. Give the disprover the code that decides the case and correct the two catalogue gaps.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverContextBuilder.java`; `secpipe-agents/src/main/resources/disprover/controls/CWE-78.txt`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenContextBuilder.java`.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverContextBuilder.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/prompt/ProjectTypes.java` (new), `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenContextBuilder.java` (reuse of `ProjectTypes` only), `secpipe-agents/src/main/resources/disprover/controls/CWE-78.txt`, `secpipe-agents/src/main/resources/disprover/controls/{CWE-326,CWE-327,CWE-328}.txt` (new), `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/disprover/DisproverContextBuilderTest.java`, `scripts/eval/benchmark.sh`, `docs/work-orders/WO-G.20.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `SourceIndex`   Interfaces produced: `ProjectTypes.usedBy` (shared by the disprover and test-generation context builders); `benchmark.sh --allow-build-extensions` (passed through).

Implementation notes:
- Context, after the trace and evidence ranges and inside the same character cap (raised 24,000 → 40,000): the rest of each traced file when it has at most 300 lines; then, from up to 4 project classes a traced file uses (same package, imported, or fully qualified in the code), the methods it calls by name, or the whole class when it has at most 120 lines. Name-based and deterministic; no type resolution.
- `CWE-78.txt`: request data that reaches only the process environment (`envp`, `ProcessBuilder.environment()`) is still command injection (22 real cases were rejected because "the command itself is fixed").
- `CWE-326/327/328.txt` (new): the finding is the use of the weak algorithm; constant data or a random key is not a refutation (7 real cases).
- `benchmark.sh --allow-build-extensions`: BenchmarkJava declares Maven build extensions, so without it the sandbox stage is refused. The flag is the owner's choice per run.
- Evidence, 200-file Benchmark sample (BenchmarkTest000xx and 018xx, 128 candidates, Sonnet 5.5, same cases scored in both runs):
  - first run: TP 54, FP 28, TN 27, FN 19 (TPR 74 %, FPR 51 %)
  - this build: TP 56, FP 0, TN 55, FN 17 (TPR 77 %, FPR 0 %); no true positive lost; SQL injection 26 FP → 0 with all 21 TP kept.
  - The remaining misses are cases the analyzers never report (CWE-22, CWE-328), not disprover errors.
- Cost: about 7,100 input tokens per call (was 5,200).

Tests to write: a small traced file is shown whole with the helper method it calls in another class, and an uncalled helper method is not shown; a long file keeps the method-and-radius slices; existing tests stay green.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] `bash scripts/eval/benchmark.sh --no-ai --dry-run` output unchanged
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: detection gaps (CWE-22, CWE-328); prompt caching to cut input cost.

Handoff note for next agent: the full Benchmark re-run on this build is the measurement that counts; the sample is 7 % of the cases.
