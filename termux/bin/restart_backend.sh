#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PORT="${1:-8443}"

"${SCRIPT_DIR}/stop_backend.sh"
sleep 1
"${SCRIPT_DIR}/start_backend.sh" "${PORT}"
