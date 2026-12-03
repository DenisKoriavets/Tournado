#!/usr/bin/env bash
# Rebuild the React/Vite frontend (mirrors frontend/Dockerfile build stage): produces frontend/dist/

LOG_TAG=build-frontend
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

require node npm

cd "$ROOT_DIR/frontend"
if [[ -f package-lock.json ]]; then
  log "npm ci"
  npm ci
else
  log "npm install"
  npm install
fi

rm -rf dist
log "npm run build"
npm run build
log "built frontend/dist/"
