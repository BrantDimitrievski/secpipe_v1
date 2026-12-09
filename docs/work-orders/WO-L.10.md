### WO-L.10: Load the API key from an untracked env file; accept OPENROUTER_API_KEY
Wave: 15   Depends on: WO-L.9   Blocks: none
Milestone: Oral Jan 25
Traces: FR-11, NFR-5 · L, Q
Suggested human owner: Brant Dimitrievski (reviewer: Clinton Odinamadu)
Size: S

Goal (2–3 sentences): The first real AI-on run uses OpenRouter (`--llm-provider openai-compatible --llm-base-url https://openrouter.ai/api/v1 --model qwen/qwen4-35b-a3b`, owner decision 2026-12-08). The key lives in a file the user creates, `<repo>/.env`, which the eval scripts load; it never goes in a flag, a committed file, CI or chat. `OPENROUTER_API_KEY` is accepted for `openai-compatible`.

Context to read first (exact paths only): `scripts/eval/smoke.sh`; `scripts/eval/remediation.sh`; `scripts/eval/benchmark.sh`; `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/OpenAiCompatibleSupport.java`; `secpipe-llm/src/main/java/ca/carleton/secpipe/llm/Redactor.java`; `secpipe-core/src/main/java/ca/carleton/secpipe/core/setup/ProjectProfiler.java`.

Files you own (create/modify — nothing else): `.env.example` (new), `scripts/eval/env-file.sh` (new), `scripts/eval/smoke.sh`, `scripts/eval/remediation.sh`, `scripts/eval/benchmark.sh`, `secpipe-llm-openai/src/main/java/ca/carleton/secpipe/llm/openai/**`, `secpipe-llm-openai/src/test/java/ca/carleton/secpipe/llm/openai/OpenAiProvidersTest.java`, `secpipe-llm/src/test/java/ca/carleton/secpipe/llm/RedactorTest.java`, `secpipe-core/src/test/java/ca/carleton/secpipe/core/setup/SetupNodeTest.java`, `secpipe-eval/src/test/java/ca/carleton/secpipe/eval/EnvFileScriptTest.java` (new), `secpipe-eval/src/test/java/ca/carleton/secpipe/eval/remediation/RemediationScriptTest.java`, `secpipe-cli/src/main/java/ca/carleton/secpipe/cli/ScanCommand.java` (help text only), `secpipe-cli/src/test/java/ca/carleton/secpipe/cli/ScanCommandTest.java`, `docs/user/guide.md`, `CLAUDE.md`, `docs/work-orders/WO-L.10.md` (this file).

Files you may read but not modify: everything else; `secpipe-contracts/**` (the `ConfigResolver` hint text that lists key variables stays as it is).

Interfaces consumed: `OpenAiCompatibleProviderFactory`, the eval scripts' `check_env`   Interfaces produced: `scripts/eval/env-file.sh` `load_env_file` (sourced); `SECPIPE_NO_ENV_FILE=1` skips the file (tests).

Implementation notes:
- `load_env_file` reads `NAME=VALUE` lines (comments, blank lines, CRLF, `export ` and surrounding quotes allowed), exports them for the Java process, never prints a value, lets variables already set in the environment win, and refuses (exit 2, `hint:`) when `git ls-files` shows `.env` is tracked or a line is not `NAME=VALUE` (the line itself is not echoed).
- `openai-compatible` probe: a non-loopback base URL (e.g. OpenRouter) with no key fails the probe with a hint, instead of running keyless and scoring like AI-off (review finding 2026-12-09). Loopback servers (Ollama, vLLM) still need no key.
- `OpenAiCompatibleSupport.key` takes a list of provider variables: `openai-compatible` reads `OPENAI_API_KEY` then `OPENROUTER_API_KEY`; the official `openai` provider never sends an OpenRouter key to api.openai.com.
- Leak checks confirmed in code: a root `.env` is denied by `**/*.env` (`ProjectProfiler.addGlob` also adds the root form); sandbox specs pass only `EnvAllowlist.DEFAULT` names (`LANG`, `LC_ALL`, `TZ`, `MAVEN_OPTS`, `MAVEN_ARGS`) and `DockerSandboxRunner` refuses any other; `Redactor` scrubs any `*_KEY` variable, so `OPENROUTER_API_KEY` is covered.

Tests to write: `.env` and `config/.env` denied; `Redactor` scrubs an `OPENROUTER_API_KEY` value; `openai-compatible` sends `OPENROUTER_API_KEY` only when no `OPENAI_API_KEY` is set and `openai` never sends it; `EnvFileScriptTest` (copies the scripts into a temp repo): key found via `.env`, missing or skipped file fails, malformed line fails without echo, tracked `.env` refused; script tests set `SECPIPE_NO_ENV_FILE=1` so a developer's own `.env` cannot change their results.

Acceptance criteria (all must pass):
- [ ] `env -i PATH="$PATH" SECPIPE_NO_ENV_FILE=1 OPENROUTER_API_KEY=x bash scripts/eval/smoke.sh --provider openai-compatible --llm-base-url https://openrouter.ai/api/v1 --check-env` → `check-env: ok`
- [ ] `bash scripts/eval/benchmark.sh --dry-run` output unchanged
- [ ] `python3 -B scripts/check-plan.py` → `errors=0`
- [ ] `./mvnw -q -B verify` → exit 0

Out of scope: the other `benchmark.sh` flags (next order); `ConfigResolver` hint text (contract).

Handoff note for next agent: the OpenRouter run needs `--model-tier qwen/qwen4-35b-a3b=standard` (owner decision 2026-12-08) in the run scripts.
