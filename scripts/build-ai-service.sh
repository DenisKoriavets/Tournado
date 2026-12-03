#!/usr/bin/env bash
# Rebuild the FastAPI AI service (mirrors ai-service/Dockerfile): fresh virtualenv in ai-service/.venv
# with the project and its dependencies installed.
#
#   scripts/build-ai-service.sh         runtime dependencies only
#   scripts/build-ai-service.sh --dev   also installs test dependencies (pytest)

LOG_TAG=build-ai-service
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

target="."
[[ "${1:-}" == "--dev" ]] && target=".[dev]"

cd "$ROOT_DIR/ai-service"
rm -rf .venv build

if command -v uv >/dev/null 2>&1; then
  # Same interpreter as the Docker image (python:3.12); uv downloads it if missing.
  log "creating .venv with uv (Python 3.12)"
  uv venv --python 3.12 .venv
  log "installing $target"
  uv pip install --python .venv/bin/python "$target"
else
  require python3
  python3 -c 'import sys; sys.exit(sys.version_info < (3, 12))' || die "Python 3.12+ required"
  log "creating .venv with $(python3 --version)"
  python3 -m venv .venv
  .venv/bin/pip install --upgrade pip
  log "installing $target"
  .venv/bin/pip install "$target"
fi

log "built ai-service/.venv"
