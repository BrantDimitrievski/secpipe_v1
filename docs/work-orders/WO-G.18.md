### WO-G.18: Give test generation what it needs: helper classes, sandbox feedback, and a rule for static helpers
Wave: 20   Depends on: WO-G.17   Blocks: none
Milestone: Oral Jan 25
Traces: FR-9 · H
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: M

Goal (2–3 sentences): With valid output (WO-G.17), real models still could not produce a confirming regression test: the generator saw only files on the trace, so it never saw the helper the sink calls (`Db.get()`); a test that failed to compile or was skipped was regenerated blind or not at all; and a static helper that reads environment variables cannot be configured from a test. Close those three gaps so the pipeline reaches `confirmed` and `fixed` with a real model.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenContextBuilder.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/TestEvidenceNode.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/RegressionTestRun.java`; `secpipe-agents/src/main/resources/prompts/testgen.v1.md`; `fixtures/remediation/sqli-fixable/llm/testgen/a-regression.json` (the hand-written test this fixture needs).

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenContextBuilder.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenInput.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/TestEvidenceNode.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/RegressionTestRun.java`, `secpipe-agents/src/main/resources/prompts/testgen.v1.md`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/testgen/TestGenContextBuilderTest.java`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/evidence/TestEvidenceNodeTest.java`, `docs/work-orders/WO-G.18.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `SourceIndex`, `PromptRenderer.untrusted`   Interfaces produced: `TestGenInput.withSandboxFeedback`; none outside the module.

Implementation notes:
- Context: after the trace windows, add the first 120 lines of up to 3 project classes the sink file names (same package, or imported and present under the same source root), sorted by path. Deterministic; still bounded.
- Feedback: a test that does not compile, or is skipped by a setup assumption, is regenerated once (within the existing 2 generations) with a fixed reason plus the compiler or assumption message as a snippet, so it is rendered through `PromptRenderer.untrusted` as data. The old test itself is never shown (CLAUDE.md §6). Compile-error details now carry javac's own `File.java:[line,col]` lines instead of Maven's "COMPILATION ERROR :" banner.
- Behaviour change: a skipped test used to end at once as `needs_validation`; it now costs one more generation and sandbox run before that.
- Prompt rule: when the sink is reached through a static helper the test cannot configure, shadow the helper (replacement source compiled with `javax.tools`, loaded with a child-first `ClassLoader`; `java.net` stays forbidden). This is the technique the fixture's hand-written test uses.
- Evidence (sqli-fixable, Sonnet 5.5 on the owner's Anthropic key, Docker sandbox on Windows): `FAILED_AS_EXPECTED` on the first sandbox run → `confirmed`; remediation attempt 1 → `fixed`, regression test passed, suite passed, rescan clean, adequacy 3/3 changed lines; `secpipe-fixes.patch` replaces the concatenated `Statement` with a `PreparedStatement`. Usage: disprover 1 call, testgen 2 calls (1 rejected by the checker, then accepted with WO-G.16's hint), remediation 1 call.

Tests to write: helper classes named by the sink file are added and an unnamed one is not; a skipped test is regenerated once and the second prompt carries the fixed reason and the message; existing tests stay green.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] Real run on `fixtures/remediation/sqli-fixable`: 1 confirmed, outcome fixed (`[HUMAN]`, done on the owner's laptop)
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0 (CI, incl. `sandbox` and the demo)

Out of scope: raising the 2-generation limit; helper libraries shipped next to the test.

Handoff note for next agent: one real fixture is one data point; the remediation run (E.6) on the two sample apps is the real measure of how often tests confirm.
