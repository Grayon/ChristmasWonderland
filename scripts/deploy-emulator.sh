#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
PACKAGE_NAME="com.genesislab.christmas"
APK_PATH="${PROJECT_DIR}/dist/app-debug.apk"

bash "${SCRIPT_DIR}/build-devbox.sh" :app:assembleDebug

echo "[deploy-emulator] Installing ${APK_PATH}"
pico-cli app install "${APK_PATH}" --replace --grant-permissions

echo "[deploy-emulator] Launching ${PACKAGE_NAME}"
pico-cli app launch "${PACKAGE_NAME}"
