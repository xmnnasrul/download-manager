#!/usr/bin/env bash
# Instal APK lewat adb, bypass blokir instal Play Protect.
# Pakai: scripts/install-adb.sh [path-apk]
set -euo pipefail

APK="${1:-dist/down-0.1.0-release.apk}"

command -v adb >/dev/null 2>&1 || {
  echo "adb nggak ketemu. Install Android platform-tools dulu." >&2
  exit 1
}
[ -f "$APK" ] || {
  echo "APK nggak ada: $APK (build dulu: ./gradlew :app:assembleRelease)" >&2
  exit 1
}

adb start-server >/dev/null
echo "HP terdeteksi:"
adb devices

echo "Instal $APK ..."
if adb install -r "$APK"; then
  echo "Beres, APK keinstal."
  exit 0
fi

echo "Instal gagal, coba matiin verifikasi paket sementara..."
VERIFIER_OFF=0
if adb shell settings put global package_verifier_enable 0 2>/dev/null; then
  VERIFIER_OFF=1
fi

adb install -r "$APK" && STATUS=0 || STATUS=$?

if [ "$VERIFIER_OFF" = "1" ]; then
  adb shell settings put global package_verifier_enable 1 || true
  echo "Verifikasi paket dinyalain lagi."
fi

if [ "$STATUS" != "0" ]; then
  echo "Masih gagal. Matiin dulu 'Scan apps with Play Protect' di Play Store > Play Protect, lalu ulangi." >&2
fi
exit "$STATUS"
