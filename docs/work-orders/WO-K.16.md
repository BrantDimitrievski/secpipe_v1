### WO-K.16: An AI run that used up its call budget ends incomplete
Wave: 16   Depends on: WO-K.13   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · O
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): When `--max-agent-calls` runs out, the remaining candidates are reported `needs_validation` ("disprover unavailable: agent-call budget exhausted") and the run still ends `complete`, so a budget-starved AI run looks finished and scores almost like AI-off (Ponytail review finding, 2026-12-09). Make `finalize` record the run as `incomplete` with the budget as the reason.

Context to read first (exact paths only): `secpipe-core/src/main/java/ca/carleton/secpipe/core/finalize/FinalizeNode.java`; `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/spi/Budget.java`.

Files you own (create/modify — nothing else): `secpipe-core/src/main/java/ca/carleton/secpipe/core/finalize/FinalizeNode.java`, `secpipe-core/src/test/java/ca/carleton/secpipe/core/finalize/FinalizeNodeAiTest.java`, `docs/work-orders/WO-K.16.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `RunContext.budget()`, `RunContext.llm().mode()`   Interfaces produced: `incomplete_reason` text "agent-call budget exhausted (U/M calls); raise --max-agent-calls".

Implementation notes:
- Only when the LLM mode is not `none` (an AI-off context's placeholder budget always reports exhausted).
- `Budget` cannot say whether a call was actually refused, so using the budget up exactly also counts. That errs toward `incomplete`, which is the safe side for scoring.
- `scripts/eval/benchmark.sh` (WO-E.12) already refuses to score an incomplete scan.
- Not here (needs a contract order): counting discarded agent outputs in `run-metadata.json`. `UsageLedger.recordDiscardedOutput` exists but nothing calls it; `AgentRunner` sees only the `LlmClient` contract (secpipe-llm is a test-scope dependency of secpipe-agents), so it needs a default `LlmClient` method such as `recordDiscardedOutput(AgentRole)`. Failed and truncated calls likewise have no field in the `ai.usage` schema.

Tests to write: AI run with `used == max` → `incomplete` with the reason; `used < max` → `complete`; AI off with a zero budget → `complete`.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-core test -Dtest='FinalizeNode*Test'` → pass
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: the discard and failure counters above (WO-CC, owner approval).

Handoff note for next agent: propose WO-CC.4 for `LlmClient.recordDiscardedOutput` plus failed-call counts in `ai.usage`.
