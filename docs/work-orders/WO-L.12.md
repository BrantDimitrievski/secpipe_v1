### WO-L.12: 10-minute request timeout for reasoning models; keep json_object (schema-constrained output measured and rejected)
Wave: 17   Depends on: WO-L.11   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11 · L
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): With the larger output caps of WO-G.15 (16,000 and 24,000 tokens, full reasoning), a reply can take several minutes, and the 2-minute request timeout cuts it off. Raise the timeout. This order also tried the work list's idea of schema-constrained output (`response_format: json_schema`) and measured it; it is not adopted.

Context to read first (exact paths only): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`.

Files you own (create/modify — nothing else): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`, `docs/work-orders/WO-L.12.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: none   Interfaces produced: none.

Implementation notes:
- `REQUEST_TIMEOUT` 2 → 10 minutes.
- Measurement (2026-12-09, `qwen/qwen4-35b-a3b` on OpenRouter, the real disprover prompt with WO-G.15's field list, temperature 0, ten direct calls recording the `provider` field):
  - `json_schema` (strict, the agent's schema with `_common` refs inlined): provider Alibaba 2 of 2 full, correct answers; provider Makora 4 of 4 filler (`"description": "d"`, wrong field sets). One fixture scan hit Makora three times and dropped the candidate.
  - `json_object`: 4 of 4 full answers with exactly the right fields (Makora 1, PrimeIntellect 3).
  - Conclusion: the prompt's field list fixes the field errors; the schema constraint adds a provider-dependent failure that can pass validation with empty content. `response_format` stays `json_object`. The `StructuredOutput` class written for the experiment is removed.
- Reasoning stays on (owner decision 2026-12-09).

Tests to write: none (a constant; existing WireMock tests cover the request body).

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-llm-openai install` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: pinning OpenRouter providers (an account setting, or a contract order for a request option).

Handoff note for next agent: if schema-constrained output is tried again, test it per provider and check the content, not only schema validity.
