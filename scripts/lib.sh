#!/usr/bin/env bash
# Shared helpers for the native (Docker-free) build/run scripts. Sourced, not executed.

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# Runtime state (Postgres data, uploads, logs, pids) lives outside the repo:
# the repo sits on NTFS, where Postgres cannot set the 0700 permissions its data dir needs.
STATE_DIR="${TOURNADO_STATE_DIR:-${XDG_STATE_HOME:-$HOME/.local/state}/tournado}"

log()  { printf '\033[1;34m[%s]\033[0m %s\n' "${LOG_TAG:-tournado}" "$*"; }
warn() { printf '\033[1;33m[%s] WARN:\033[0m %s\n' "${LOG_TAG:-tournado}" "$*" >&2; }
die()  { printf '\033[1;31m[%s] ERROR:\033[0m %s\n' "${LOG_TAG:-tournado}" "$*" >&2; exit 1; }

require() {
  local cmd
  for cmd in "$@"; do
    command -v "$cmd" >/dev/null 2>&1 || die "'$cmd' is not installed or not on PATH"
  done
}

# Load .env (falls back to .env.example) as plain KEY=VALUE lines, exporting each variable
# unless it is already set in the environment, then apply the same defaults docker-compose.yml uses.
load_env() {
  local env_file="$ROOT_DIR/.env" line key value
  [[ -f "$env_file" ]] || env_file="$ROOT_DIR/.env.example"
  if [[ -f "$env_file" ]]; then
    while IFS= read -r line || [[ -n "$line" ]]; do
      line="${line%$'\r'}"
      [[ "$line" =~ ^[[:space:]]*(export[[:space:]]+)?([A-Za-z_][A-Za-z0-9_]*)=(.*)$ ]] || continue
      key="${BASH_REMATCH[2]}"
      value="${BASH_REMATCH[3]}"
      if [[ "$value" =~ ^\"(.*)\"$ || "$value" =~ ^\'(.*)\'$ ]]; then
        value="${BASH_REMATCH[1]}"
      fi
      [[ -n "${!key+x}" ]] || export "$key=$value"
    done <"$env_file"
  fi
  export POSTGRES_DB="${POSTGRES_DB:-tournado}"
  export POSTGRES_USER="${POSTGRES_USER:-tournado_user}"
  export POSTGRES_PASSWORD="${POSTGRES_PASSWORD:-tournado_pass}"
  export POSTGRES_PORT="${POSTGRES_PORT:-5433}"
  export CORE_PORT="${CORE_PORT:-8080}"
  export AI_SERVICE_PORT="${AI_SERVICE_PORT:-8000}"
  export FRONTEND_PORT="${FRONTEND_PORT:-3000}"
  export MAILPIT_UI_PORT="${MAILPIT_UI_PORT:-8025}"
  export MAILPIT_SMTP_PORT="${MAILPIT_SMTP_PORT:-1025}"
  export AI_PROVIDER="${AI_PROVIDER:-mock}"
  export GROQ_MODEL="${GROQ_MODEL:-qwen/qwen3.8-27b}"
  export AI_SERVICE_API_TOKEN="${AI_SERVICE_API_TOKEN:-tournado-local-ai-token}"
  export JWT_SECRET="${JWT_SECRET:-tournado-local-dev-secret-key-min-32-chars-2026}"
  export APP_PUBLIC_BASE_URL="${APP_PUBLIC_BASE_URL:-http://localhost:$FRONTEND_PORT}"
}

port_in_use() {
  (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

# wait_for_http NAME URL TIMEOUT_SECONDS [PID]
wait_for_http() {
  local name="$1" url="$2" timeout="$3" pid="${4:-}" i
  for ((i = 0; i < timeout; i++)); do
    if curl -fsS -o /dev/null "$url" 2>/dev/null; then
      log "$name is up ($url)"
      return 0
    fi
    if [[ -n "$pid" ]] && ! kill -0 "$pid" 2>/dev/null; then
      die "$name exited during startup; see $STATE_DIR/logs/"
    fi
    sleep 1
  done
  die "$name did not become healthy within ${timeout}s ($url); see $STATE_DIR/logs/"
}
