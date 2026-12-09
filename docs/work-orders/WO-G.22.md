### WO-G.22: Compile generated tests against the sandbox's own JUnit, not the target project's
Wave: 24   Depends on: WO-G.18   Blocks: none
Milestone: Oral Jan 25
Traces: FR-9 · H
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): The first real remediation run (E.6, qwen4, 2026-12-09) showed that a generated JUnit 5 regression test only compiles when the target project itself declares JUnit 5: on `fixtures/mvp-samples/shop-samples`, which declares no JUnit, every test that reached the sandbox failed with "package org.junit.jupiter.api does not exist". The sandbox image already has a JUnit jar, used only to run tests. Compile the generated tests against it, so projects on JUnit 4, TestNG or no tests can have findings confirmed.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/RegressionTestRun.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/remediation/AdequacyCheck.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/remediation/SuiteBaseline.java`.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/evidence/RegressionTestRun.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/remediation/AdequacyCheck.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/remediation/SuiteBaseline.java` (the shared `COMPILE_GENERATED` lines only), `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/evidence/TestEvidenceRunClassifyTest.java`, `docs/work-orders/WO-G.22.md` (this file).

Files you may read but not modify: everything else; `secpipe-sandbox/**`.

Interfaces consumed: `MavenWorkspace.offlineCommand`, the runner image's `/opt/junit/junit-platform-console-standalone.jar`   Interfaces produced: `SuiteBaseline.COMPILE_GENERATED` (shell lines shared by the regression-test and adequacy commands).

Implementation notes:
- Both commands now run `mvn -o compile dependency:build-classpath` (was `test-compile`), then `javac` on `src/test/java/secpipe/generated/**` with `target/classes`, the project's test-scope dependencies and the image's JUnit jar on the classpath, into `target/test-classes`. Everything still runs inside the sandbox with all 13 controls (CLAUDE.md §7).
- Side effects: the project's own tests are no longer compiled for these two commands (a project whose own tests do not compile no longer blocks evidence; generated tests cannot use the project's test helpers, which they were never shown). `SuiteBaseline`'s own suite run still uses `test-compile`.
- javac failures are printed as `[ERROR] ...` plus `[ERROR] COMPILATION ERROR :` with exit 90, so they are still classified `COMPILE_ERROR`, and `File.java:12: error: ...` lines are passed to the next generation like Maven's `File.java:[12,3] ...` lines.

Tests to write: the command uses `compile` and the javac step with the image's JUnit jar; javac-style errors are classified `COMPILE_ERROR` with the compiler's line; the Docker-backed tests (`-Psandbox`) still pass.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] `./mvnw -q -B -Psandbox -pl secpipe-agents -am verify` → exit 0 `[DOCKER]`
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0 (CI `ci` and `sandbox`, incl. the demo)

Out of scope: multi-module class paths (unchanged: root `target/classes`); JUnit 4 suites in `SuiteBaseline`.

Handoff note for next agent: re-run `shop-samples`; with qwen4 most survivors there fail earlier, at test generation (checker rejections, cut-off replies).
