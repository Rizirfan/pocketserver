#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

POCKETNODE_HOME="${HOME}/.pocketnode"
PID_FILE="${POCKETNODE_HOME}/run/backend.pid"
PORT="${1:-8443}"

if [ -f "${PID_FILE}" ]; then
  PID="$(cat "${PID_FILE}" || true)"
  if [ -n "${PID}" ] && kill -0 "${PID}" 2>/dev/null; then
    echo "RUNNING PID=${PID}"
  else
    echo "STALE_PID"
  fi
else
  echo "STOPPED"
fi

if command -v curl >/dev/null 2>&1; then
  curl -sf "http://127.0.0.1:${PORT}/api/v1/health" || echo "HEALTH_UNREACHABLE"
fi
