# shellcheck shell=bash
# Sourced by smoke.sh, benchmark.sh and remediation.sh (never run on its own).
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
