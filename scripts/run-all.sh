#!/usr/bin/env bash
# Run the whole Tournado stack natively (no Docker), equivalent to `docker compose up`:
#   PostgreSQL -> Mailpit -> ai-service -> core -> frontend
#
#   scripts/run-all.sh           build only what is missing, then run
#   scripts/run-all.sh --build   rebuild every component first
#
# Ports and secrets come from .env (or .env.example), same as docker-compose.yml.
# Postgres data, uploads, logs: $TOURNADO_STATE_DIR (default ~/.local/state/tournado).
# If something already listens on the Postgres or Mailpit port it is reused as is.
# Ctrl+C stops everything this script started.

LOG_TAG=run-all
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

SCRIPTS_DIR="$ROOT_DIR/scripts"
force_build=false
[[ "${1:-}" == "--build" ]] && force_build=true

require curl java node
load_env

LOG_DIR="$STATE_DIR/logs"
PG_DATA="$STATE_DIR/pgdata"
PG_SOCKET_DIR="$STATE_DIR/pgsocket"
UPLOADS="$STATE_DIR/uploads"
mkdir -p "$LOG_DIR" "$PG_SOCKET_DIR" "$UPLOADS"

# ---------------------------------------------------------------- shutdown
PIDS=()
NAMES=()
started_pg=false

cleanup() {
  trap - INT TERM EXIT
  echo
  log "stopping..."
  [[ -n "${TAIL_PID:-}" ]] && kill "$TAIL_PID" 2>/dev/null || true
  local i
  for ((i = ${#PIDS[@]} - 1; i >= 0; i--)); do
    if kill -0 "${PIDS[i]}" 2>/dev/null; then
      log "stopping ${NAMES[i]} (pid ${PIDS[i]})"
      kill "${PIDS[i]}" 2>/dev/null || true
      wait "${PIDS[i]}" 2>/dev/null || true
    fi
  done
  if $started_pg; then
    log "stopping postgres"
    pg_ctl -D "$PG_DATA" -m fast stop >/dev/null || true
  fi
  log "stopped"
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# start NAME LOGFILE CMD... (runs in background, remembers pid)
start() {
  local name="$1" logfile="$2"
  shift 2
  "$@" >"$logfile" 2>&1 &
  PIDS+=("$!")
  NAMES+=("$name")
}

# ---------------------------------------------------------------- preflight
for p in "$AI_SERVICE_PORT:ai-service" "$CORE_PORT:core" "$FRONTEND_PORT:frontend"; do
  if port_in_use "${p%%:*}"; then
    die "port ${p%%:*} (${p#*:}) is already in use; stop the other instance first (e.g. 'docker compose down')"
  fi
done

# ---------------------------------------------------------------- build
core_jar() { ls -t "$ROOT_DIR"/core/target/*.jar 2>/dev/null | grep -v '\.original$' | head -1 || true; }

if $force_build || [[ ! -x "$ROOT_DIR/ai-service/.venv/bin/uvicorn" ]]; then
  "$SCRIPTS_DIR/build-ai-service.sh"
fi
if $force_build || [[ -z "$(core_jar)" ]]; then
  "$SCRIPTS_DIR/build-core.sh"
fi
if $force_build || [[ ! -f "$ROOT_DIR/frontend/dist/index.html" ]]; then
  "$SCRIPTS_DIR/build-frontend.sh"
fi

# ---------------------------------------------------------------- postgres
if port_in_use "$POSTGRES_PORT"; then
  log "port $POSTGRES_PORT is already in use, reusing that Postgres (db '$POSTGRES_DB', user '$POSTGRES_USER')"
else
  require initdb pg_ctl pg_isready psql
  if [[ ! -s "$PG_DATA/PG_VERSION" ]]; then
    log "initialising Postgres cluster in $PG_DATA"
    pwfile="$(mktemp)"
    printf '%s\n' "$POSTGRES_PASSWORD" >"$pwfile"
    initdb -D "$PG_DATA" -U "$POSTGRES_USER" --pwfile="$pwfile" \
      --auth-local=trust --auth-host=scram-sha-256 -E UTF8 >"$LOG_DIR/initdb.log" 2>&1 \
      || { rm -f "$pwfile"; die "initdb failed; see $LOG_DIR/initdb.log"; }
    rm -f "$pwfile"
  fi
  log "starting Postgres on port $POSTGRES_PORT"
  pg_ctl -D "$PG_DATA" -l "$LOG_DIR/postgres.log" -w -t 30 \
    -o "-p $POSTGRES_PORT -k $PG_SOCKET_DIR -c listen_addresses=localhost" start >/dev/null \
    || die "Postgres failed to start; see $LOG_DIR/postgres.log"
  started_pg=true
  if ! psql -h "$PG_SOCKET_DIR" -p "$POSTGRES_PORT" -U "$POSTGRES_USER" -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname = '$POSTGRES_DB'" | grep -q 1; then
    log "creating database $POSTGRES_DB"
    psql -h "$PG_SOCKET_DIR" -p "$POSTGRES_PORT" -U "$POSTGRES_USER" -d postgres -q \
      -c "CREATE DATABASE \"$POSTGRES_DB\" OWNER \"$POSTGRES_USER\""
  fi
fi

# ---------------------------------------------------------------- mailpit
if port_in_use "$MAILPIT_SMTP_PORT"; then
  log "port $MAILPIT_SMTP_PORT is already in use, reusing that SMTP server"
elif command -v mailpit >/dev/null 2>&1; then
  log "starting Mailpit (SMTP $MAILPIT_SMTP_PORT, UI $MAILPIT_UI_PORT)"
  start mailpit "$LOG_DIR/mailpit.log" \
    mailpit --smtp "127.0.0.1:$MAILPIT_SMTP_PORT" --listen "127.0.0.1:$MAILPIT_UI_PORT" --webroot "/mailpit/"
    #mailpit --smtp "127.0.0.1:$MAILPIT_SMTP_PORT" --listen "127.0.0.1:$MAILPIT_UI_PORT"
else
  warn "mailpit not found: email magic links will fail to send."
  warn "install it from https://github.com/axllent/mailpit/releases (single binary) and put it on PATH"
fi

# ---------------------------------------------------------------- ai-service
log "starting ai-service on port $AI_SERVICE_PORT (AI_PROVIDER=$AI_PROVIDER)"
cd "$ROOT_DIR/ai-service"
start ai-service "$LOG_DIR/ai-service.log" \
  .venv/bin/uvicorn app.main:app --host 127.0.0.1 --port "$AI_SERVICE_PORT"
wait_for_http ai-service "http://localhost:$AI_SERVICE_PORT/api/v1/ai/health" 60 "${PIDS[-1]}"

# ---------------------------------------------------------------- core
log "starting core on port $CORE_PORT"
cd "$ROOT_DIR/core"
SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:$POSTGRES_PORT/$POSTGRES_DB" \
SPRING_DATASOURCE_USERNAME="$POSTGRES_USER" \
SPRING_DATASOURCE_PASSWORD="$POSTGRES_PASSWORD" \
AI_SERVICE_URL="http://localhost:$AI_SERVICE_PORT" \
UPLOADS_DIR="$UPLOADS" \
SPRING_MAIL_HOST=localhost \
SPRING_MAIL_PORT="$MAILPIT_SMTP_PORT" \
SPRING_FLYWAY_LOCATIONS="classpath:db/migration,classpath:db/presentation" \
WS_ALLOWED_ORIGIN_PATTERNS="https://heartncore.duckdns.org:8446" \
LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_MESSAGING=DEBUG \
LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_WEB_SOCKET=DEBUG \
  start core "$LOG_DIR/core.log" java -jar "$(core_jar)"
wait_for_http core "http://localhost:$CORE_PORT/api/health" 180 "${PIDS[-1]}"

# ---------------------------------------------------------------- frontend
# `vite preview` serves frontend/dist and reuses the /api and /ws proxy from vite.config.ts
# (which targets localhost:8080), standing in for the nginx container.
[[ "$CORE_PORT" == 8080 ]] || warn "frontend proxy targets localhost:8080 (vite.config.ts) but CORE_PORT=$CORE_PORT"
log "starting frontend on port $FRONTEND_PORT"
cd "$ROOT_DIR/frontend"
start frontend "$LOG_DIR/frontend.log" \
  node_modules/.bin/vite preview --port "$FRONTEND_PORT" --strictPort
wait_for_http frontend "http://localhost:$FRONTEND_PORT/" 60 "${PIDS[-1]}"

# ---------------------------------------------------------------- running
cat <<EOF

  Tournado is running (Ctrl+C to stop)
    Frontend     http://localhost:$FRONTEND_PORT
    Core API     http://localhost:$CORE_PORT/api/v1
    AI service   http://localhost:$AI_SERVICE_PORT
    Mailpit      http://localhost:$MAILPIT_UI_PORT
    Postgres     localhost:$POSTGRES_PORT (db $POSTGRES_DB)
    Logs         $LOG_DIR

EOF

tail -n 0 -F "$LOG_DIR"/{ai-service,core,frontend}.log 2>/dev/null &
TAIL_PID=$!

while true; do
  for i in "${!PIDS[@]}"; do
    if ! kill -0 "${PIDS[i]}" 2>/dev/null; then
      die "${NAMES[i]} exited unexpectedly; see $LOG_DIR/${NAMES[i]}.log"
    fi
  done
  sleep 2
done
