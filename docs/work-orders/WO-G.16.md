### WO-G.16: Tell the next fresh test generator why the last test was rejected
Wave: 18   Depends on: WO-G.15   Blocks: none
Milestone: Oral Jan 25
Traces: FR-9 · H
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): On `qwen/qwen4-35b-a3b` every generated regression test was rejected (cut-off or badly escaped `source`, class name not matching the source, an assertion used for a setup check, more than 200 lines), and each retry repeated the mistakes because a fresh generator is never told why the previous test was thrown away. Pass the reason to the next attempt, in fixed wording.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenAgent.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/GeneratedTestChecker.java`; `secpipe-agents/src/main/resources/prompts/testgen.v1.md`; `CLAUDE.md` §6.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenAgent.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenInput.java`, `secpipe-agents/src/main/resources/prompts/testgen.v1.md`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/testgen/TestGenAgentTest.java`, `docs/work-orders/WO-G.16.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `GeneratedTestChecker.Rule`, `AgentRunner`   Interfaces produced: `TestGenInput.priorRejections` (new last component; the old constructor stays and means none); prompt variable `{{prior_rejections}}`.

Implementation notes:
- CLAUDE.md §6 holds: every attempt is still a fresh agent, a rejected answer is still discarded whole and never repaired or shown to the next agent. Only a fixed sentence per checker rule (`TestGenAgent.hint`) or the fixed `MALFORMED_HINT` is passed on, so no model or repository text crosses between attempts.
- `generate` now asks `AgentRunner` for one call at a time so a malformed reply also produces a hint for the next attempt. Attempt counts, discard notifications and drop reasons are unchanged.

Tests to write: the second request carries the fixed hint for the rule the first test broke and none of the rejected test's text; a malformed reply is retried with the escaping hint; existing tests stay green.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: feeding sandbox compile errors back (their text comes from the build, so it is untrusted); a test kit that shrinks the task (next order).

Handoff note for next agent: if qwen4 still cannot produce an accepted test, add helper classes (recording JDBC/command/path stubs, fake servlet request) next to the generated test so the model writes far less code.
