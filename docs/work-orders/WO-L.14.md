### WO-L.14: A reply cut off by max_tokens is a discarded answer, not a provider outage
Wave: 22   Depends on: WO-L.12, WO-G.20   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11, NFR-4 · L
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): On `qwen/qwen4-35b-a3b` (OpenRouter), 7 of 128 Benchmark candidates were reported "unavailable" because the model's reasoning used the whole 16,000-token output cap. WO-L.11 raised that empty reply as a provider error, which ends the candidate with no second try, and the sample scorecard was invalid (8 of 128 lost, limit 5 %). Treat it as a bad answer: discard it and let a fresh agent retry, and give the disprover more room.

Context to read first (exact paths only): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/AgentRunner.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverAgent.java`.

Files you own (create/modify — nothing else): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`, `secpipe-llm-openai/src/test/java/ca/carleton/secpipe/llm/openai/OpenAiProvidersTest.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/AgentRunner.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverAgent.java`, `docs/work-orders/WO-L.14.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `ProviderClient`, `AgentRunner`   Interfaces produced: none.

Implementation notes:
- `OpenAiChatClient`: empty content with `finish_reason: length` returns an empty completion (tokens counted) instead of throwing. `AgentRunner` discards an empty or blank reply with the reason "empty reply (a reasoning model may have used all of max_tokens)" and a fresh agent retries, up to the usual 3 attempts. Nothing is repaired.
- `DisproverAgent.MAX_OUTPUT_TOKENS` 16,000 → 32,000 (owner rule 2026-12-09: raise caps, do not lower reasoning).
- Evidence, 200-file Benchmark sample on qwen4 (128 candidates): before, 7 unavailable + 1 dropped, scorecard invalid; after, 0 unavailable + 3 dropped, valid, TP 56, FP 1, FN 17 (Sonnet 5.5 on the same sample: TP 56, FP 0, FN 17).

Tests to write: the client returns an empty completion with the token counts for `finish_reason: length`; existing agent-runner tests stay green.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-llm-openai,secpipe-agents install` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: the same handling in the Anthropic client (Sonnet did not hit its cap in 1,300 calls).

Handoff note for next agent: qwen4 still has about 20 % of replies discarded for schema slips before a valid one; most candidates succeed within 3 attempts.
