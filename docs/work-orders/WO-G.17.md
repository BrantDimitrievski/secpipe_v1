### WO-G.17: Put the agent's JSON schema in the prompt
Wave: 19   Depends on: WO-G.16   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11, NFR-4 · G
Suggested human owner: Brant Dimitrievski (reviewer: Abdul Babatunde)
Size: S

Goal (2–3 sentences): The output contract told every agent to "validate against the schema `<id>`" but never showed the schema, so a model had to guess nested shapes. On real runs both `qwen/qwen4-35b-a3b` and Claude Sonnet 5.5 sent `conditions` as a list of strings (the schema wants objects), three times in a row, and the candidate was dropped. Show the schema.

Context to read first (exact paths only): `secpipe-agents/src/main/resources/prompts/common/output-contract.v1.md`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/prompt/DefaultPromptRenderer.java`; `secpipe-contracts/src/main/resources/schemas/agent/_common.schema.json`.

Files you own (create/modify — nothing else): `secpipe-agents/src/main/resources/prompts/common/output-contract.v1.md`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/prompt/DefaultPromptRenderer.java`, `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/prompt/SchemaText.java` (new), `secpipe-agents/src/test/java/ca/carleton/secpipe/agents/prompt/DefaultPromptRendererTest.java`, `docs/work-orders/WO-G.17.md` (this file).

Files you may read but not modify: everything else; `secpipe-contracts/**` (schemas are read from the classpath, unchanged).

Interfaces consumed: the agent schemas on the classpath   Interfaces produced: template variable `{{schema}}`, filled by `DefaultPromptRenderer` from `schema_id` (callers are unchanged).

Implementation notes:
- `SchemaText.of(id)`: `schemas/<id>` with every `_common.schema.json#/$defs/x` and `#/$defs/x` reference inlined, `$schema`/`$id`/`$defs` dropped, compact JSON. It is SecPipe's own text, not repository content, so it needs no untrusted block.
- About 1,200 extra input tokens per disprover call.
- Evidence (sqli-fixable, Sonnet 5.5 on the owner's Anthropic key): before, disprover 3 calls, 3 discarded, candidate dropped; after, disprover 1 call, 0 discarded, and test generation 2 calls, 0 discarded.
- This replaces the provider-side `json_schema` idea measured and rejected in WO-L.12.

Tests to write: the output contract for the disprover, testgen and remediation schemas contains the inlined schema (no `$ref`, no unfilled placeholder) and the `conditions` array shape.

Acceptance criteria (all must pass):
- [ ] `./mvnw -q -B -pl secpipe-agents test` → exit 0
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: what test generation is shown of the target project (next order).

Handoff note for next agent: with valid output, the remaining test-generation failures are about context: the generator is not shown collaborator classes such as a static `Db` helper, and compile errors are not passed to the second generation.
