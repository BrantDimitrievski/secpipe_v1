### WO-0.4: LF line endings in every checkout (.gitattributes)
Wave: 16   Depends on: WO-0.3   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-6 · S
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): The repo has no `.gitattributes`, and Git for Windows defaults to `core.autocrlf=true`, so Brant's laptop checks out every text file with CRLF. Prompts are then unreadable (`TestGenAgent`: "prompts/testgen.v1.md needs ===SYSTEM=== then ===USER=== sections", so no regression test is ever generated), the prompt hash differs from Linux, and byte-for-byte golden tests fail. Pin LF for every checkout.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/testgen/TestGenAgent.java`; `.gitignore`.

Files you own (create/modify — nothing else): `.gitattributes` (new), `mvnw.cmd` (renormalized only: LF in the index, CRLF on checkout), `docs/work-orders/WO-0.4.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: none   Interfaces produced: none.

Implementation notes:
- `* text=auto eol=lf`; `*.cmd` and `*.bat` keep CRLF on checkout; `secpipe-eval/src/main/resources/mvp/fix-commits.csv` is `-text` because it was committed with CRLF and its bytes stay as they are.
- `git add --renormalize .` changes only `mvnw.cmd` in the index; every other file was already LF in the repository.
- Existing Windows checkouts must refresh once after pulling (delete the CRLF copies and `git checkout -- .` on a clean tree); fresh clones are LF.

Tests to write: none in Java; the evidence is a full `./mvnw -q -B verify` on the Windows laptop after the refresh, and the demo reaching test generation.

Acceptance criteria (all must pass):
- [ ] `git ls-files --eol` shows `w/lf` for every file except `mvnw.cmd`, `*.bat` and the `-text` CSV
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0 (CI, and on the Windows laptop)

Out of scope: making individual parsers tolerate CRLF.

Handoff note for next agent: Windows hosts no longer need special handling for golden or prompt files.
