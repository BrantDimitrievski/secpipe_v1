### WO-E.12: benchmark.sh runs an openai-compatible provider with an explicit call budget and refuses incomplete scans
Wave: 16   Depends on: WO-E.11, WO-L.10   Blocks: none
Milestone: Oral Jan 25
Traces: NFR-4 · E
Suggested human owner: Brant Dimitrievski (reviewer: Elaine Huang)
Size: S

Goal (2–3 sentences): `scripts/eval/benchmark.sh` accepts only `--provider`, but `openai-compatible` has no default models and needs a base URL, so the planned OpenRouter run cannot start. The default call budget (40/200/800) would also leave most of the ~1,100 Benchmark candidates unverified, which scores like AI-off while looking like AI-on. Pass the scan options through, give an LLM run an explicit budget, and refuse to score a scan that ends `incomplete`.

Context to read first (exact paths only): `scripts/eval/benchmark.sh`; `scripts/eval/smoke.sh`; `scripts/eval/env-file.sh`; `docs/eval/benchmark.md`; `secpipe-agents/src/main/java/ca/carleton/secpipe/agents/disprover/DisproverNode.java`.

Files you own (create/modify — nothing else): `scripts/eval/benchmark.sh`, `scripts/eval/env-file.sh`, `scripts/eval/smoke.sh`, `scripts/eval/remediation.sh`, `secpipe-eval/src/test/java/ca/carleton/secpipe/eval/benchmark/BenchmarkScriptTest.java` (new), `docs/work-orders/WO-E.12.md` (this file).

Files you may read but not modify: everything else; `secpipe-eval/src/main/**` (the scorecard's AI-on section is the next order).

Interfaces consumed: `secpipe scan` flags (PLAN §4.3, unchanged), `env-file.sh`   Interfaces produced: `benchmark.sh` options `--model`, `--llm-base-url`, `--model-tier`, `--max-agent-calls`, `--max-sandbox-runs`, `--profile`, `--enable-fixes` (passed through as given), `--check-env`; `check_env` moves from `smoke.sh`/`remediation.sh` into `env-file.sh` (one copy; `smoke.sh` still refuses `none`).

Implementation notes:
- With an LLM provider and no `--max-agent-calls`, the scan gets `--max-agent-calls 5000`: 3 disprover calls (AgentRunner's fresh attempts) on each of ~1,100 candidates (1,041 reported AI-off) plus test generation, which stops once `--max-sandbox-runs` is used up.
- Budget order needs no `Budget.reserve`: the graph is sequential, so `disprove` spends before `test_evidence` and `remediate`.
- After the scan, `terminal_state: incomplete` in `run-metadata.json` → exit 1 with the reason, no scorecard. Plain `grep` (no `python3`/`jq`, which Windows hosts may lack).
- Before scanning, `$OUT/scan` and the old scorecard files are removed, so a scorecard can never pick up a previous run's findings or metadata (review finding 2026-12-09).
- `--dry-run` output without the new options is unchanged.

Tests to write: `BenchmarkScriptTest` — `--check-env` needs a key and base URL for `openai-compatible` and never prints the key; options reach the scan command; default budget only for an LLM provider and an explicit `--max-agent-calls` wins.

Acceptance criteria (all must pass):
- [ ] `bash scripts/eval/benchmark.sh --dry-run` and `--no-ai --dry-run` output unchanged
- [ ] `bash scripts/eval/benchmark.sh --provider openai-compatible --llm-base-url https://openrouter.ai/api/v1 --model qwen/qwen4-35b-a3b --model-tier qwen/qwen4-35b-a3b=standard --dry-run` shows those flags and `--max-agent-calls 5000`
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: disprover/sandbox counts and the model tier in the scorecard (next order); the real run (`[HUMAN]`, Brant's laptop).

Handoff note for next agent: the scorecard reads tier from `run-metadata.json` `ai.models`, discards from `ai.usage[].discarded_outputs`, and disprover outcomes from `findings.json` (verifier kind and blockers).
