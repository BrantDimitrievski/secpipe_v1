### WO-G.21: Tell the next fresh disprover why the last answer was discarded
Wave: 23   Depends on: WO-L.14, WO-G.20   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): After WO-G.20 the full Benchmark run on `qwen/qwen4-35b-a3b` left 10 false positives; 9 of them were candidates whose three disprover answers all failed the schema (a missing required property, `proposed_severity` without `impact`, an empty reply), so the candidate was dropped and reported by default. Each retry was blind. Give the next fresh disprover a fixed hint about what was wrong, as WO-G.16 does for test generation.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverAgent.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenAgent.java` (WO-G.16); `CLAUDE.md` §6.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverInput.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverAgent.java`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/disprover/DisproverNodeTest.java`, `scripts/eval/benchmark.sh` (`--no-sandbox` passed through), `docs/work-orders/WO-G.21.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `AgentRunner`   Interfaces produced: `DisproverInput.priorRejections` (new last component; the old constructor stays and means none); `benchmark.sh --no-sandbox`.

Implementation notes:
- `DisproverNode.runWithHints`: up to `AgentRunner.MAX_ATTEMPTS` fresh disprovers, one call each; a discarded answer is thrown away whole and never repaired (CLAUDE.md §6). `hint(reason)` maps the discard reason to fixed wording and echoes only what the schema itself defines: a required property name (`[a-z_]+`), a JSON pointer of schema property names and indexes, or a JSON type. A property name invented by the model is never echoed.
- The resume key is still computed from the first input (no hints), so a resumed run reuses results as before. Outcome texts and attempt counts are unchanged.
- `benchmark.sh --no-sandbox`: BenchmarkJava's own build runs `spotless-maven-plugin:apply`, which fails in the offline sandbox, so every regression-test run there ends `ERROR (build failed ...)`; the Benchmark score does not depend on the sandbox stage.

Tests to write: the second request carries the hint block and the first does not; `hint` for each reason class, including that an invented property name is not echoed.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test -Dtest='Disprover*'` → exit 0
- [ ] `bash scripts/eval/benchmark.sh --no-ai --dry-run` output unchanged
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: making the sandbox build of BenchmarkJava work (skipping its formatter plugin needs a build option the sandbox spec does not carry).

Handoff note for next agent: the next full Benchmark run measures the effect on dropped candidates.
