### WO-L.13: Anthropic client works with the Claude 5 models (no temperature) and reports the API's error message
Wave: 16   Depends on: WO-L.9   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11 · L
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): The first real call to the `anthropic` provider failed: `claude-sonnet-5-5` and `claude-opus-5-5` answer HTTP 400 "`temperature` is deprecated for this model", and SecPipe always sends `temperature`. The client also hid the reason ("provider returned HTTP 400"). Owner decision 2026-12-09: the real runs use Sonnet 5.5 on the owner's Anthropic key for every role.

Context to read first (exact paths only): `secpipe-llm-anthropic/src/main/java/ca/carleton/secpipe/llm/anthropic/AnthropicMessagesClient.java`.

Files you own (create/modify — nothing else): `secpipe-llm-anthropic/src/main/java/ca/carleton/secpipe/llm/anthropic/AnthropicMessagesClient.java`, `secpipe-llm-anthropic/src/test/java/ca/carleton/secpipe/llm/anthropic/AnthropicProviderTest.java`, `docs/work-orders/WO-L.13.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `ProviderClient`   Interfaces produced: none (request body and error text only).

Implementation notes:
- Do not send `temperature`. `LlmClient.Request.temperature` stays in the contract and is still used by the openai-compatible client.
- Non-2xx responses append the API's `error.message` (cut to 200 characters; `RoutingLlmClient` redacts before logging).
- Evidence (2026-12-09, direct call with the owner's key): with `temperature` → 400 as quoted above; without → 200.

Tests to write: the request body has no `temperature`; a 400 carries the API message and is not retryable.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-llm-anthropic install` → exit 0
- [ ] `bash scripts/eval/smoke.sh --provider anthropic --model claude-sonnet-5-5` → `smoke: OK` (`[HUMAN]`, owner's laptop)
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: extended thinking options; prompt caching.

Handoff note for next agent: `--llm-provider anthropic` defaults to Opus 5.5 for the strong roles; pass `--model claude-sonnet-5-5` to use Sonnet for every role.
