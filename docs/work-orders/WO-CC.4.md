### WO-CC.4: Contract change — count discarded outputs and failed LLM calls in run metadata
Wave: 16   Depends on: WO-CC.3   Blocks: none
Milestone: Oral Jan 25
Traces: FR-15, NFR-6 · L, P
Suggested human owner: Brant Dimitrievski (reviewer: Elodie Abdo)
Size: S

Goal (2–3 sentences): `run-metadata.json` reports `discarded_outputs` per role, but it is always 0: `UsageLedger.recordDiscardedOutput` exists and nothing calls it, because `AgentRunner` sees only the contracts `LlmClient` (secpipe-llm is test-scope in secpipe-agents). Failed provider attempts have no field at all. Ponytail review finding 3 (2026-12-09); contract change approved by Brant on 2026-12-09.

Context to read first (exact paths only): `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/spi/LlmClient.java`; `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/run/RunMetadata.java`; `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/json/RunMetadataCodec.java`; `secpipe-contracts/src/main/resources/schemas/run-metadata.schema.json`; `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/{UsageLedger,SecPipeLlmClient}.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/AgentRunner.java`.

Files you own (create/modify — nothing else): `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/spi/LlmClient.java`, `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/run/RunMetadata.java`, `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/json/RunMetadataCodec.java`, `secpipe-contracts/src/main/resources/schemas/run-metadata.schema.json`, `secpipe-contracts/src/test/java/ca/carleton/secpipe/contracts/json/RunMetadataFailedCallsTest.java` (new), `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/UsageLedger.java`, `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/SecPipeLlmClient.java`, `secpipe-llm/src/test/java/ca/carleton/secpipe/llm/UsageSnapshotTest.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/AgentRunner.java`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/runner/AgentRunnerTest.java`, `docs/work-orders/WO-CC.4.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `UsageLedger`   Interfaces produced: `default void LlmClient.recordDiscardedOutput(AgentRole)` (no-op default; `SecPipeLlmClient` forwards it to its ledger); `RunMetadata.Usage.failedCalls` (new last component; the old 7-argument constructor stays and means 0); optional `ai.usage[].failed_calls` in the schema.

Implementation notes:
- `AgentRunner` calls `llm.recordDiscardedOutput(role)` for every discarded reply, before the listener.
- `UsageLedger.recordFailure` counts a failed attempt per role (every attempt that ended in an error, including retries, fallbacks and the refusal stop of WO-L.11).
- `failed_calls` is written only when non-zero, so existing goldens and run metadata without failures stay byte-equal; reading treats it as 0 when absent.
- Branch name starts with `wo-cc.4-` (CI contract guard).

Tests to write: codec round trip with `failed_calls` and its omission at 0; the `LlmClient` default does nothing; `UsageLedger` counts failures and forwarded discards; `AgentRunner` makes `discarded_outputs` 3 after three malformed replies.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-contracts,secpipe-llm,secpipe-agents,secpipe-core,secpipe-report test` → 0 failures
- [ ] `git diff --name-only origin/main...HEAD | grep '^secpipe-contracts/'` → only the four files above and the new test
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: showing these counts in `report.md`; the Benchmark scorecard (WO-E.13 already counts dropped candidates from the findings).

Handoff note for next agent: `AiRunSummary` (WO-E.13) can add `failed_calls` from `ai.usage` once both are merged.
