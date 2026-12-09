### WO-P.9: Close the built-in analyzers' Benchmark detection gaps
Wave: 23   Depends on: WO-P.2   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · B
Suggested human owner: Brant Dimitrievski (reviewer: Elaine Huang)
Size: M

Goal (2–3 sentences): With AI off, the built-in rules miss 115 vulnerable OWASP Benchmark v1.2 cases (CWE-22 62, CWE-328 40, CWE-78 13), and no later stage can recover a case that is never reported. Each miss group is a general source, propagation or sink pattern the rules do not model. Model those patterns, without Benchmark-specific names, and accept the extra false-positive candidates that the disprover removes later.

Context to read first (exact paths only): `secpipe-adapter-builtin/src/main/java/ca/carleton/secpipe/adapter/builtin/TaintTracker.java`; `secpipe-adapter-builtin/src/main/java/ca/carleton/secpipe/adapter/builtin/WeakCryptoRule.java`; `secpipe-adapter-builtin/src/main/java/ca/carleton/secpipe/adapter/builtin/BuiltinRulesAdapter.java`.

Files you own (create/modify — nothing else): `secpipe-adapter-builtin/src/main/**`, `secpipe-adapter-builtin/src/test/**`, `docs/work-orders/WO-P.9.md` (this file).

Files you may read but not modify: everything else.

Interfaces consumed: `AnalyzerAdapter`   Interfaces produced: `RuleContext.projectProperty` and a `BuiltinRulesAdapter.analyzeFile` overload taking the project's properties (module-internal).

Implementation notes:
- CWE-328/327: an algorithm argument that is `getProperty("key", "default")`, directly or through the one local variable it was assigned to, resolves `key` from the project's `.properties` files (path order, first definition wins, `target/`, `build/`, `node_modules/` and hidden directories skipped), else the default literal. The existing weak lists decide.
- CWE-78: `pb.command(...)` on a variable declared as `ProcessBuilder` (or on `new ProcessBuilder()`) is a sink with the same evaluation as `new ProcessBuilder(...)`.
- Taint sources and propagation (all rules): `getHeaderNames()` and `getParameterNames()` are request sources; a for-each variable takes the taint of its iterable; storing a value with `add`/`put`/`set`/`offer`/`push` (and their variants) taints the collection; on an object built as `new X(request)` from an `HttpServletRequest` parameter, accessors named `get*Parameter*`, `get*Header*`, `get*Cookie*` or `get*QueryString*` are request sources.
- CWE-22: `java.nio.file.Paths.get(...)` written fully qualified matches like `Paths.get(...)`.
- Evidence, full Benchmark v1.2, `benchmark.sh --no-ai`:
  - before: TP 675, FP 366, TN 349, FN 115 (average TPR 82.4 %, FPR 43.1 %)
  - after: TP 790, FP 431, TN 284, FN 0 (average TPR 100.0 %, FPR 52.9 %); CWE-89, CWE-327 unchanged; +51 FP CWE-22, +14 FP CWE-78.
  - CWE-22 misses by cause: request cookies read in a for-each loop 16, header names 14, parameter names 11, request-wrapper accessors 15, values passed through a collection 4, qualified `Paths.get` 2 (plus 3 that also needed one of the others).

Tests to write: a hash/cipher name resolved from a properties file (weak value flagged, strong value not, default used when the key is absent, `target/` ignored); `ProcessBuilder.command` with a list holding request input; request input through a cookie loop, a header name, a map, a request wrapper and a qualified `Paths.get`, with a safe wrapper accessor not flagged.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-adapter-builtin -am verify` → exit 0
- [ ] `bash scripts/eval/benchmark.sh --no-ai` → no CWE loses a true positive and CWE-327/328 keep 0 FP
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: key-sensitive collection taint (a value stored under one key and read under another is still flagged); inter-procedural taint; `java.net.URI` as a sink (a `File(URI)` built from tainted input is already caught).

Handoff note for next agent: the extra candidates are safe cases the old rules never reached (the same blind spots as the existing false positives); re-run the full Benchmark with the disprover to confirm they are rejected.
