#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEFAULT_ADB="$HOME/Library/Android/sdk/platform-tools/adb"
DEFAULT_APK="$ROOT_DIR/app/build/outputs/apk/arm64GenericNormal/debug/TVBox_debug-arm64-generic-java.apk"

ADB="${ADB:-$DEFAULT_ADB}"
APK="${APK:-$DEFAULT_APK}"
INSTALL=1
CLEAR_LOG=1

usage() {
  cat <<'EOF'
Usage: scripts/verify_tcl_hwdecode.sh [--apk PATH] [--adb PATH] [--no-install] [--no-clear]

Installs the debug APK on the connected TCL/Android TV and tails the logs needed
to verify IJK hardware decoding.

Expected proof in logcat:
  IJK-HWDecode: IJK hardware decode options enabled ...
  IJK-HWDecode: Available IJK hardware decoder candidates ...
  IJK-HWDecode: IJK MediaCodec selected: codec=c2.mtk.* / c2.amlogic.* / c2.rk.* / ...

EOF
}

while (($#)); do
  case "$1" in
    --apk)
      APK="$2"
      shift 2
      ;;
    --adb)
      ADB="$2"
      shift 2
      ;;
    --no-install)
      INSTALL=0
      shift
      ;;
    --no-clear)
      CLEAR_LOG=0
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage >&2
      exit 2
      ;;
  esac
done

if [[ ! -x "$ADB" ]]; then
  if command -v adb >/dev/null 2>&1; then
    ADB="$(command -v adb)"
  else
    echo "adb not found. Set ADB=/path/to/adb or install Android platform-tools." >&2
    exit 1
  fi
fi

device_count="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { count++ } END { print count + 0 }')"
if [[ "$device_count" -eq 0 ]]; then
  echo "No authorized Android device found. Connect the TCL TV and enable USB/network debugging." >&2
  "$ADB" devices -l >&2
  exit 1
fi
if [[ "$device_count" -gt 1 && -z "${ANDROID_SERIAL:-}" ]]; then
  echo "Multiple devices found. Set ANDROID_SERIAL to choose the TCL TV." >&2
  "$ADB" devices -l >&2
  exit 1
fi

if [[ "$INSTALL" -eq 1 ]]; then
  if [[ ! -f "$APK" ]]; then
    echo "APK not found: $APK" >&2
    echo "Build it first: sh ./gradlew :app:assembleArm64GenericNormalDebug --no-daemon" >&2
    exit 1
  fi
  "$ADB" install -r "$APK"
fi

if [[ "$CLEAR_LOG" -eq 1 ]]; then
  "$ADB" logcat -c
fi

echo "Device identity:"
"$ADB" shell 'for key in ro.product.manufacturer ro.product.brand ro.product.model ro.product.device ro.product.name ro.build.version.sdk; do echo "$key=$(getprop "$key")"; done'

echo
echo "MediaCodec hints from device:"
"$ADB" shell 'cmd media.codec list 2>/dev/null || dumpsys media.codec 2>/dev/null || true' \
  | grep -Ei 'c2\.|omx\.|video/' || true

echo
cat <<'EOF'
Open TVBox on the TCL device and play a video with:
  Player = IJK
  IJK decode = hardware

Watching for IJK hardware decode evidence...
EOF

"$ADB" logcat -v time | grep -E "IJK-HWDecode|candidate codec|selected codec|onSelectCodec"
