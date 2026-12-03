#!/usr/bin/env bash
# Build, test and verify a locally installable APK. Requires JDK 17+, Gradle 8.9,
# the Android SDK Platform 35, and Android SDK Build Tools 35.0.0.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" && -d "$HOME/Android/Sdk" ]]; then sdk="$HOME/Android/Sdk"; fi
if [[ -z "$sdk" || ! -f "$sdk/platforms/android-35/android.jar" ]]; then
  echo 'Set ANDROID_HOME to an SDK with platforms;android-35 installed.' >&2
  exit 2
fi
export ANDROID_HOME="$sdk"
tools="$sdk/build-tools/35.0.0"
if [[ ! -x "$tools/apksigner" || ! -x "$tools/zipalign" ]]; then
  echo 'Install build-tools;35.0.0 in the Android SDK.' >&2
  exit 2
fi
if [[ -n "${GRADLE_BIN:-}" ]]; then
  gradle_cmd="$GRADLE_BIN"
elif [[ -x ./gradlew && -f ./gradle/wrapper/gradle-wrapper.jar ]]; then
  gradle_cmd=./gradlew
elif command -v gradle >/dev/null; then
  gradle_cmd=gradle
else
  echo 'Install Gradle 8.9 or set GRADLE_BIN to its executable.' >&2
  exit 2
fi
"$gradle_cmd" --no-daemon --console=plain "$@" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
sha256sum "$apk"
