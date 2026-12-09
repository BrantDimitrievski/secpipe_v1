### WO-L.11: Readable OpenRouter failures in OpenAiChatClient; stop calling a provider that refused the key or credits
Wave: 16   Depends on: WO-L.10   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11, NFR-5 · L
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): On OpenRouter, an upstream failure can arrive as an `error` object in an HTTP 200 body, a reasoning model can spend all of `max_tokens` and return empty content with `finish_reason: length`, and a 402 (no credits) or 401 (bad key) repeats for every one of ~1,000 candidates. Today all of these surface as "malformed provider response" or one failure per candidate. Give each a readable message and stop calling the provider after the first 401/402.

Context to read first (exact paths only): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`; `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/RoutingLlmClient.java`; `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/ProviderStatusException.java`; OpenRouter docs: reasoning tokens and API overview (checked 2026-12-09).

Files you own (create/modify — nothing else): `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiChatClient.java`, `secpipe-llm-openai/src/test/java/ca/carleton/secpipe/llm/openai/OpenAiProvidersTest.java`, `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/RoutingLlmClient.java`, `secpipe-llm/src/test/java/ca/carleton/secpipe/llm/RoutingLlmClientTest.java`, `docs/work-orders/WO-L.11.md` (this file).

Files you may read but not modify: everything else; `secpipe-contracts/**`.

Interfaces consumed: `ProviderClient`, `ProviderStatusException`   Interfaces produced: none (messages only).

Implementation notes:
- `error` object at the top level or on `choices[0]` → `ProviderStatusException` with the error's HTTP-like code (else 502, so it is retried) and its message (cut to 200 characters; `RoutingLlmClient` redacts before logging).
- Empty or null content with `finish_reason: length` → non-retryable, with a hint that reasoning may have used the output budget. Other missing content names the finish reason.
- 402 → "out of credits" with a hint. After a 401 or 402, `RoutingLlmClient` throws `LlmUnavailableException` for every later request without calling the provider or taking budget. A 403 keeps today's behaviour (OpenRouter also uses it for one request's moderation).
- Not in this order (contract): a reasoning on/off option, and JSON-schema `response_format`. OpenRouter takes `reasoning: {"enabled": false}` or `{"effort": "none"}`; reasoning counts against `max_tokens`. Decide after the smoke and demo runs show whether truncation or discards actually happen.

Tests to write: stubbed HTTP (WireMock) for error-in-200 (top level and on the choice), empty content with `length`, null content with `stop`, 402 message without the key; `RoutingLlmClient` stops after 401/402 (one provider call, one budget call, no fallback) and still falls back after a 403.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-llm,secpipe-llm-openai install` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: the reasoning option and schema-constrained output (contract, owner decision); ending the whole run on a refusal (the run finishes with every candidate `unavailable`, which WO-E.13 marks invalid).

Handoff note for next agent: if the demo shows `finish_reason length` failures, propose a WO-CC for a provider option that sends `reasoning: {"enabled": false}` on openai-compatible.
