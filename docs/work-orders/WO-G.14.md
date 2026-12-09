### WO-G.14: Disprover progress lines, per-candidate resume file, bounded parallel calls
Wave: 16   Depends on: WO-G.4   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-3 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): The AI-on OWASP Benchmark run sends about 1,100 candidates through `DisproverNode.disprove`, a sequential loop with 2-minute request timeouts and retries. On a laptop this takes hours, shows no progress, and a crash or a closed lid loses every paid call, because checkpoints are per node, not per candidate. Log progress, persist each successful result as soon as it arrives so a re-run with the same `-o` resumes, and run a few calls at once while keeping the output byte-stable.

Context to read first (exact paths only): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/AgentRunner.java`; `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/disprover/DisproverNodeTest.java`; `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/spi/LlmClient.java` (`usageSnapshot`, WO-CC.3); `secpipe-contracts/src/main/java/ca/carleton/secpipe/contracts/json/AgentOutputCodec.java`; `secpipe-cli/src/main/java/ca/carleton/secpipe/cli/PipelineAssembly.java` (`WORK_DIR`); `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/{FakeLlmClient,RoutingLlmClient,UsageLedger,CallBudget}.java` (thread safety).

Files you own (create/modify — nothing else): `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/**`, `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/disprover/**`, `secpipe-agents/src/test/resources/ca/carleton/secpipe/agents/disprover/**`, `docs/work-orders/WO-G.14.md` (this file, verbatim).

Files you may read but not modify: everything else; in particular `secpipe-contracts/**`, `secpipe-llm/**`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/runner/**`.

Interfaces consumed: `LlmClient.usageSnapshot()`, `LlmClient.modelFor(AgentRole.DISPROVER)`, `AgentOutputCodec`, `RunContext.workDir()`   Interfaces produced: `<out>/.work/disprover-results.jsonl` (engine-internal scratch, not a contract).

Implementation notes:
- Progress: `log.info` `disprover: <i> of <N> <fingerprint> <outcome>` per candidate (outcome `rejected`, `survives`, `needs_validation`, `dropped` or `unavailable`, plus ` (cached)` on reuse); every 25 candidates and at the end, one line with running totals from `llm.usageSnapshot()`: calls, input tokens, output tokens.
- Resume: each `AgentOutcome.Ok` is appended (file opened, written, closed) to `<workDir>/disprover-results.jsonl` as one JSON line with `key`, `fingerprint`, `agent_id`, `attempts`, `model`, `result` (the `DisproverResult` via `AgentOutputCodec.toTree`). `key` = SHA-256 hex of the disprover model id, the prompt template hash and a stable serialization of the `DisproverInput` (the rendered prompt carries fresh nonces, so it cannot be the key). On start the file is loaded; unreadable lines are skipped with `log.warn` and never repaired; a todo candidate whose key matches reuses the cached result as an `Ok` outcome (`ModelInfo` from `llm.modelFor(DISPROVER)`) without an LLM call. `Dropped` and `Unavailable` are never cached. `disprove(...)` takes the cache path as `Optional<Path>`.
- Parallelism: up to 4 calls at once (a constant marked as a shortcut), one at a time for `ProviderMode.FAKE` (its multi-reply fixtures are served by call order, so parallel calls would make fake runs non-deterministic). Outcomes are collected in fingerprint order on the calling thread, so `records`, `drafts` and log lines are byte-stable. Cache appends are synchronized. AgentRunner and DefaultPromptRenderer use `SecureRandom` (thread-safe); RoutingLlmClient holds only final fields and a thread-safe `HttpClient`; UsageLedger and CallBudget are fully synchronized; ProjectSourceIndex caches in a `ConcurrentHashMap`; inputs are built on the calling thread.

Tests to write: a second `disprove()` over the same cache file makes zero LLM calls and returns an identical delta; a corrupt cache line is skipped with a warning while valid lines are reused; `Dropped` and `Unavailable` are not cached and are retried; with parallel execution (a test client that holds one call until another finishes) records and drafts are in fingerprint order; progress and usage lines appear.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents -am install -DskipTests` → exit 0
- [ ] `./mvnw -q -B -pl secpipe-agents test` → 0 failures, ≥ 5 new tests
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0
- [ ] [HUMAN] an AI-on Benchmark run interrupted part-way and restarted with the same `-o` logs `(cached)` for the finished candidates and makes no calls for them

Out of scope: a CLI flag or config key for the parallelism (contract order); caching other agents; deleting the resume file between runs.

Handoff note for next agent: the resume file lives in `<out>/.work/` and is reused whenever the same `-o` is scanned with the same disprover model and prompt; delete it to force fresh disprover calls.
