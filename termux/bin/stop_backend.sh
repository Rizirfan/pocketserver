#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

POCKETNODE_HOME="${HOME}/.pocketnode"
PID_FILE="${POCKETNODE_HOME}/run/backend.pid"

if [ ! -f "${PID_FILE}" ]; then
  echo "PocketNode backend is not running (no PID file)."
  exit 0
fi

PID="$(cat "${PID_FILE}" || true)"
if [ -n "${PID}" ] && kill -0 "${PID}" 2>/dev/null; then
  kill -TERM "${PID}" 2>/dev/null || true
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    if ! kill -0 "${PID}" 2>/dev/null; then
      break
    fi
    sleep 0.5
  done
  if kill -0 "${PID}" 2>/dev/null; then
    kill -KILL "${PID}" 2>/dev/null || true
  fi
  echo "Stopped PocketNode backend (PID ${PID})."
fi

rm -f "${PID_FILE}"
if command -v termux-wake-unlock >/dev/null 2>&1; then
  termux-wake-unlock || true
fi
