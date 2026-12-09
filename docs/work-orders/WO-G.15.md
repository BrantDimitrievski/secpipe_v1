### WO-G.15: Spell out the disprover's fields per verdict; output caps that fit a reasoning model
Wave: 17   Depends on: WO-G.14   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): On `qwen/qwen4-35b-a3b` the disprover's replies broke the schema's verdict rules (a `confirmed` reply also carried `blockers` or `reason`), so they were discarded, and reasoning used up the 4,000/8,000-token output caps (`finish_reason: length`, empty or truncated content). List the exact fields per verdict in the prompt and raise the caps so full reasoning plus the answer fits.

Context to read first (exact paths only): `secpipe-agents/src/main/resources/prompts/disprover.v1.md`; `secpipe-agents/src/main/resources/prompts/common/output-contract.v1.md`; `secpipe-contracts/src/main/resources/schemas/agent/disprover-result.schema.json`.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/resources/prompts/disprover.v1.md`, `secpipe-agents/src/main/resources/prompts/common/output-contract.v1.md`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverAgent.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenAgent.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/remediation/RemediationAgent.java`, `docs/work-orders/WO-G.15.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: none   Interfaces produced: none (prompt text and `max_tokens` only; prompt hashes change, as they should).

Implementation notes:
- `disprover.v1.md`: a "fields per verdict" block that mirrors the schema's `if/then` rules (including what must be left out). `output-contract.v1.md`: optional properties that do not apply are omitted, never sent as null or empty.
- `MAX_OUTPUT_TOKENS`: disprover 4,000 → 16,000; test generation and remediation 8,000 → 24,000. Owner decision 2026-12-09: keep full reasoning and raise the caps rather than lower reasoning effort; cost is not a concern.

Tests to write: none new; the existing prompt and agent tests (hashes are computed, not pinned) must stay green.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] Real run on `fixtures/remediation/sqli-fixable` with qwen4: the disprover answers without a discard (`[HUMAN]`, done on Brant's laptop)
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: test-generation prompt quality on small models.

Handoff note for next agent: qwen4 test generation still fails checks (wrong class name, unparsable source); options are a stronger model for `testgen`/`remediation` via `--model-for` (owner choice) or a test-generation prompt pass.
