# shellcheck shell=bash
# Sourced by smoke.sh, benchmark.sh and remediation.sh (never run on its own).
# Two helpers: load_env_file and check_env.
# load_env_file: exports the KEY=VALUE lines of <repo>/.env so the Java process can read the API key from its
# environment. Variables already set in the environment win. Values are never printed. Refuses to run when .env is
# tracked by git, because then the key is in the repository history. SECPIPE_NO_ENV_FILE=1 skips the file (tests).
# Needs REPO_ROOT and die() from the calling script.
load_env_file() {
  local file="$REPO_ROOT/.env" line name value
  [ "${SECPIPE_NO_ENV_FILE:-}" != 1 ] && [ -f "$file" ] || return 0
  if git -C "$REPO_ROOT" ls-files --error-unmatch -- .env >/dev/null 2>&1; then
    die ".env is tracked by git, so the key in it is in the repository" \
        "run: git rm --cached .env, commit, then revoke the key and put a new one in .env"
  fi
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    line="${line#export }"
    name="${line%%=*}"
    [ "$name" != "$line" ] && [[ "$name" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] \
      || die "a line in .env is not NAME=VALUE" "each line must look like SECPIPE_API_KEY=... (see .env.example)"
    value="${line#*=}"
    case "$value" in \"*\") value="${value:1:${#value}-2}" ;; \'*\') value="${value:1:${#value}-2}" ;; esac
    [ -n "${!name+x}" ] || export "$name=$value"
  done < "$file"
}

# check_env: checks that $PROVIDER (with $BASE_URL) can run; prints variable names only, never a value.
# Needs PROVIDER, BASE_URL and die() from the calling script.
check_env() {
  case "$PROVIDER" in
    anthropic)
      [ -n "${SECPIPE_API_KEY:-}${ANTHROPIC_API_KEY:-}${SECPIPE_LLM_KEY:-}" ] \
        || die "no API key for provider anthropic in the environment or .env" \
               "set SECPIPE_API_KEY, ANTHROPIC_API_KEY or SECPIPE_LLM_KEY in .env (see .env.example); never pass it as a flag" ;;
    openai)
      [ -n "${SECPIPE_API_KEY:-}${OPENAI_API_KEY:-}${SECPIPE_LLM_KEY:-}" ] \
        || die "no API key for provider openai in the environment or .env" \
               "set SECPIPE_API_KEY, OPENAI_API_KEY or SECPIPE_LLM_KEY in .env (see .env.example); never pass it as a flag" ;;
    openai-compatible)
      [ -n "${SECPIPE_API_KEY:-}${OPENAI_API_KEY:-}${OPENROUTER_API_KEY:-}${SECPIPE_LLM_KEY:-}" ] \
        || die "no API key for provider openai-compatible in the environment or .env" \
               "set SECPIPE_API_KEY, OPENAI_API_KEY, OPENROUTER_API_KEY or SECPIPE_LLM_KEY in .env (see .env.example); never pass it as a flag"
      [ -n "$BASE_URL" ] || die "provider openai-compatible needs a base URL" "pass --llm-base-url URL" ;;
    ollama)
      die "provider ollama is not built" \
          "use --provider openai-compatible --llm-base-url http://localhost:11434/v1 --model <name>" ;;
    none) ;;
    fake)
      [ "${SECPIPE_ALLOW_FAKE_LLM:-}" = "1" ] && [ -n "${SECPIPE_FAKE_LLM_DIR:-}" ] \
        || die "provider fake needs SECPIPE_ALLOW_FAKE_LLM=1 and SECPIPE_FAKE_LLM_DIR" \
               "export SECPIPE_ALLOW_FAKE_LLM=1 and SECPIPE_FAKE_LLM_DIR=<llm-fixtures dir>" ;;
    *) die "unknown provider $PROVIDER" "use one of: anthropic, openai, openai-compatible, none, fake" ;;
  esac
}
