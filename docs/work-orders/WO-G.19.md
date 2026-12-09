### WO-G.19: Disprover runs 50 calls at once
Wave: 21   Depends on: WO-G.18   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-3 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): With 4 parallel calls (WO-G.14) the first real Benchmark run processed about 15 candidates a minute, well over an hour for 1,189. The owner asked for more parallelism mid-run; with 16 the same run did about 64 a minute with no rate-limit or failed calls. Make 16 the constant.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`; `docs/work-orders/WO-G.14.md`.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`, `docs/work-orders/WO-G.19.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: none   Interfaces produced: none.

Implementation notes:
- `PARALLELISM` 4 → 50 (16 was measured; the owner then asked for 50 on 2026-12-09); still a `// shortcut:` constant (a run option would be a contract order). The fake provider stays at 1; results are still applied in fingerprint order.
- Evidence (2026-12-09, Sonnet 5.5 on the owner's Anthropic key, account limits 13,000 requests and 10M input tokens a minute): 891 candidates in about 14 minutes, 0 failed calls, 0 unavailable.
- A key with low rate limits will see 429s; `RoutingLlmClient` already backs off and retries.

Tests to write: none new; `DisproverResumeTest` covers ordering under parallel completion for any pool size.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: making parallelism configurable.

Handoff note for next agent: test generation and remediation are still sequential.
