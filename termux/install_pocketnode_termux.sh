#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

# PocketNode Termux Installer for Oppo A73 5G (Android 11, non-rooted)
# Run inside Termux after cloning/copying the PocketNode repo.

REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
POCKETNODE_HOME="${HOME}/.pocketnode"
STORAGE_ROOT="/storage/emulated/0/PocketNode"

echo "[1/6] Updating Termux packages..."
pkg update -y
pkg install -y python sqlite openssl curl rust build-essential pkg-config

echo "[2/6] Setting up Android shared storage access..."
if [ ! -d "${HOME}/storage/shared" ]; then
  termux-setup-storage || true
fi

mkdir -p "${POCKETNODE_HOME}/bin" "${POCKETNODE_HOME}/run" "${POCKETNODE_HOME}/config" "${STORAGE_ROOT}"
cp -r "${REPO_DIR}/backend" "${POCKETNODE_HOME}/"
cp "${REPO_DIR}/termux/bin/"*.sh "${POCKETNODE_HOME}/bin/"
chmod 700 "${POCKETNODE_HOME}/bin/"*.sh

echo "[3/6] Creating Python virtual environment and installing dependencies..."
export ANDROID_API_LEVEL=24
export CC=clang
export CXX=clang++
python -m venv "${POCKETNODE_HOME}/backend/.venv"
"${POCKETNODE_HOME}/backend/.venv/bin/pip" install --upgrade pip
"${POCKETNODE_HOME}/backend/.venv/bin/pip" install -r "${POCKETNODE_HOME}/backend/requirements.txt"

echo "[4/6] Configuring environment..."
if [ ! -f "${POCKETNODE_HOME}/.env" ]; then
  cat > "${POCKETNODE_HOME}/.env" <<EOF
POCKETNODE_APP_NAME=PocketNode
POCKETNODE_ENV=production
POCKETNODE_HOST=0.0.0.0
POCKETNODE_PORT=8443
POCKETNODE_ROOT=${STORAGE_ROOT}
POCKETNODE_DATABASE_URL=sqlite:///${POCKETNODE_HOME}/config/pocketnode.db
POCKETNODE_SD_ROOT=
POCKETNODE_CORS_ORIGINS=*
EOF
  chmod 600 "${POCKETNODE_HOME}/.env"
fi

echo "[5/6] Configuring restricted Termux RUN_COMMAND bridge..."
mkdir -p "${HOME}/.termux"
TERMUX_PROPS="${HOME}/.termux/termux.properties"
touch "${TERMUX_PROPS}"
if ! grep -q "^allow-external-apps" "${TERMUX_PROPS}"; then
  echo "allow-external-apps=true" >> "${TERMUX_PROPS}"
fi

echo "[6/6] Optional Termux:Boot script..."
mkdir -p "${HOME}/.termux/boot"
cat > "${HOME}/.termux/boot/start_pocketnode.sh" <<'EOF'
#!/data/data/com.termux/files/usr/bin/bash
"${HOME}/.pocketnode/bin/start_backend.sh" 8443
EOF
chmod 700 "${HOME}/.termux/boot/start_pocketnode.sh"

echo "PocketNode Termux setup complete."
echo "Start manually with: ${POCKETNODE_HOME}/bin/start_backend.sh 8443"
echo "Or use the PocketNode Agent app after granting Termux RUN_COMMAND permission."
