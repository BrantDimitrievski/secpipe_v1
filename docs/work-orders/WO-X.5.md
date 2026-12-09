### WO-X.5: Docker sandbox works from native Windows Java (quote docker argv for the Windows command line)
Wave: 16   Depends on: WO-X.1   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-2 · F
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): On Brant's Windows laptop the sandbox probe reported 12 of 13 controls unenforceable, so every regression test was refused and nothing could be confirmed. Cause: on Windows, `ProcessBuilder` joins argv into one command line without escaping embedded quotes, so the multi-line `sh -c` probe script (and every `bash -c` test command) reached the container cut off at its first quote. Quote each argument for the Windows command line in `DockerCli`'s process runner.

Context to read first (exact paths only): `secpipe-sandbox/src/main/java/ca/carleton/secpipe/sandbox/DockerCli.java`; `secpipe-sandbox/src/main/java/ca/carleton/secpipe/sandbox/ControlProbe.java`.

Files you own (create/modify — nothing else): `secpipe-sandbox/src/main/java/ca/carleton/secpipe/sandbox/DockerCli.java`, `secpipe-sandbox/src/test/java/ca/carleton/secpipe/sandbox/DockerCliWindowsArgTest.java` (new), `docs/work-orders/WO-X.5.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `ProcessBuilder`   Interfaces produced: none (behaviour on Windows only; Linux and macOS argv are unchanged).

Implementation notes:
- `DockerCli.windowsArg` applies the C runtime / `CommandLineToArgvW` rules: arguments with no space, tab, newline or quote pass as they are; others are wrapped in quotes, embedded quotes escaped, backslashes doubled only before a quote or the closing quote. Used only when `os.name` starts with "Windows".
- Evidence (Windows 11, Docker Desktop 29.x): before, `ControlProbe` enforced only `WALL_CLOCK_LIMIT`; after, all 13 controls are enforced.

Tests to write: `DockerCliWindowsArgTest` (pure function: plain, empty, spaces, newlines, quotes, backslash runs). The real check is the probe on a Windows host (`[HUMAN]`; CI runs Linux).

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-sandbox test -Dtest=DockerCliWindowsArgTest` → pass
- [ ] On Windows with Docker Desktop: `DockerSandboxRunner.probe()` enforces all 13 controls
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0 (CI `ci` and `sandbox` green)

Out of scope: `scripts/spike/sandbox-probe.sh` on Git Bash (its own path rewriting; the `.ps1` port exists).

Handoff note for next agent: Windows hosts can now run the AI-on Benchmark natively; WSL is not required.
