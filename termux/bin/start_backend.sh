#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

POCKETNODE_HOME="${HOME}/.pocketnode"
BIN_DIR="${POCKETNODE_HOME}/bin"
RUN_DIR="${POCKETNODE_HOME}/run"
ENV_FILE="${POCKETNODE_HOME}/.env"
BACKEND_DIR="${POCKETNODE_HOME}/backend"
STORAGE_ROOT="${POCKETNODE_ROOT:-/storage/emulated/0/PocketNode}"
PORT="${1:-8443}"

mkdir -p "${RUN_DIR}" "${STORAGE_ROOT}/logs"

if [ -f "${ENV_FILE}" ]; then
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  set +a
fi

export POCKETNODE_ROOT="${POCKETNODE_ROOT:-${STORAGE_ROOT}}"
export POCKETNODE_PORT="${PORT}"

if [ -f "${RUN_DIR}/backend.pid" ]; then
  OLD_PID="$(cat "${RUN_DIR}/backend.pid" || true)"
  if [ -n "${OLD_PID}" ] && kill -0 "${OLD_PID}" 2>/dev/null; then
    echo "PocketNode backend already running (PID ${OLD_PID})."
    exit 0
  fi
fi

# Acquire Termux wake-lock so Android 11 Doze does not suspend Python immediately
if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock || true
fi

cd "${BACKEND_DIR}"
if [ -x "${BACKEND_DIR}/.venv/bin/python" ]; then
  PY="${BACKEND_DIR}/.venv/bin/python"
else
  PY="$(command -v python3 || command -v python)"
fi

"${PY}" -m alembic upgrade head >> "${POCKETNODE_ROOT}/logs/uvicorn.log" 2>&1

nohup "${PY}" -m uvicorn app.main:app \
  --host "${POCKETNODE_HOST:-0.0.0.0}" \
  --port "${PORT}" \
  --workers 1 \
  --no-access-log \
  >> "${POCKETNODE_ROOT}/logs/uvicorn.log" 2>&1 &

NEW_PID=$!
echo "${NEW_PID}" > "${RUN_DIR}/backend.pid"
echo "PocketNode backend started (PID ${NEW_PID}, port ${PORT})."
