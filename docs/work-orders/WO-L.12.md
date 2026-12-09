### WO-L.12: Send the agent's JSON schema to openai-compatible servers; 10-minute request timeout
Wave: 17   Depends on: WO-L.11   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11 · L
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): The first real runs on `qwen/qwen4-35b-a3b` (OpenRouter) discarded every disprover reply: the prompt names only the schema id, so the model invented fields (`cwe`) and left out required ones (`entrypoint_valid`). `LlmClient.Request` already carries `jsonSchemaId` "for providers that support structured output"; send that schema as `response_format` to openai-compatible servers. Reasoning replies with the larger caps (WO-G.15) also take longer than the old 2-minute timeout.

Context to read first (exact paths only): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`; `secpipe-contracts/src/main/resources/schemas/agent/_common.schema.json`; `secpipe-contracts/src/main/resources/schemas/agent/disprover-result.schema.json`.

Files you own (create/modify — nothing else): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`, `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/StructuredOutput.java` (new), `secpipe-llm-openai/src/test/java/ca/carleton/secpipe/llm/openai/StructuredOutputTest.java` (new), `secpipe-llm-openai/src/test/java/ca/carleton/secpipe/llm/openai/OpenAiProvidersTest.java`, `docs/work-orders/WO-L.12.md` (this file).

Files you may read but not modify: everything else; `secpipe-contracts/**` (schemas are read from the classpath, unchanged).

Interfaces consumed: `LlmClient.Request.jsonSchemaId`   Interfaces produced: none (request body only).

Implementation notes:
- `StructuredOutput` loads `schemas/<jsonSchemaId>`, inlines every `_common.schema.json#/$defs/x` and `#/$defs/x` reference, drops `$schema`/`$id`/`$defs`, and sends `{"type":"json_schema","json_schema":{"name":"disprover_result","strict":true,"schema":...}}`. Unknown ids keep `json_object`. The official `openai` provider keeps `json_object` (its strict mode rejects our conditionals).
- Replies are still validated by `AgentOutputCodec`, unchanged, and never repaired. Grammar-constrained decoding cannot enforce the schema's `if/then` verdict rules; WO-G.15's prompt lists those fields.
- Reasoning is left on (owner decision 2026-12-09: do not lower model quality; raise the caps instead). `REQUEST_TIMEOUT` 2 → 10 minutes.
- Evidence (sqli-fixable, qwen4 via OpenRouter): before, 3 of 3 disprover replies discarded; after this order plus WO-G.15, the disprover answers validly on the first call.

Tests to write: every agent schema inlines to a self-contained object; the disprover format has the right name and inlined `_common` definitions; unknown ids give no format; WireMock: openai-compatible sends `json_schema`, official OpenAI sends `json_object`.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-llm-openai install` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: a reasoning on/off option (owner declined); prompt changes (WO-G.15).

Handoff note for next agent: test generation on qwen4 still produces invalid tests; see the PR.
