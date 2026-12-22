#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
DEVBOX_HOST="${DEVBOX_HOST:-devbox}"
REMOTE_DIR="${REMOTE_DIR:-/home/liuhaichao/workspace/GenesisLabChristmas}"
GRADLE_TASK="${1:-:app:assembleDebug}"

echo "[build-devbox] Syncing ${PROJECT_DIR} -> ${DEVBOX_HOST}:${REMOTE_DIR}"
ssh "${DEVBOX_HOST}" "mkdir -p '${REMOTE_DIR}'"
rsync -az --delete \
  --exclude '.git/' \
  --exclude '.gradle/' \
  --exclude 'build/' \
  --exclude 'app/build/' \
  --exclude 'dist/' \
  --exclude '.agents/' \
  --exclude '.pico-env.json' \
  --exclude 'PICO-SPATIAL-AGENTIC-TOOLS.AGENTS.md' \
  --exclude 'local.properties' \
  --exclude '.idea/' \
  --exclude '*.iml' \
  --exclude '.DS_Store' \
  "${PROJECT_DIR}/" "${DEVBOX_HOST}:${REMOTE_DIR}/"

echo "[build-devbox] Running ./gradlew ${GRADLE_TASK} on ${DEVBOX_HOST}"
ssh "${DEVBOX_HOST}" "bash -lc '
  set -euo pipefail
  export JAVA_HOME=\"/usr/lib/jvm/java-17-openjdk-amd64\"
  export ANDROID_HOME=\"/home/liuhaichao/android-sdk\"
  export ANDROID_SDK_ROOT=\"/home/liuhaichao/android-sdk\"
  export PATH=\"\${JAVA_HOME}/bin:\${ANDROID_HOME}/cmdline-tools/latest/bin:\${ANDROID_HOME}/platform-tools:\${PATH}\"
  cd \"${REMOTE_DIR}\"
  printf \"sdk.dir=%s\n\" \"\${ANDROID_HOME}\" > local.properties
  chmod +x gradlew
  ./gradlew ${GRADLE_TASK} --stacktrace
'"

if [[ "${GRADLE_TASK}" == *"assembleDebug"* ]]; then
  mkdir -p "${PROJECT_DIR}/dist"
  echo "[build-devbox] Pulling app-debug.apk -> ${PROJECT_DIR}/dist/app-debug.apk"
  rsync -az "${DEVBOX_HOST}:${REMOTE_DIR}/app/build/outputs/apk/debug/app-debug.apk" "${PROJECT_DIR}/dist/app-debug.apk"
  ls -lh "${PROJECT_DIR}/dist/app-debug.apk"
elif [[ "${GRADLE_TASK}" == *"assembleRelease"* ]]; then
  mkdir -p "${PROJECT_DIR}/dist"
  echo "[build-devbox] Pulling release APK(s) -> ${PROJECT_DIR}/dist/"
  rsync -az "${DEVBOX_HOST}:${REMOTE_DIR}/app/build/outputs/apk/release/" "${PROJECT_DIR}/dist/"
  ls -lh "${PROJECT_DIR}/dist/"
fi

echo "[build-devbox] Done."
