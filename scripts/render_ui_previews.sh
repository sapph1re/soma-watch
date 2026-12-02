#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"

echo "Rendering headless Compose UI previews (Galaxy Watch 8 round 450x450 + Phone 412dp)..."
./gradlew :wear:testDebugUnitTest :mobile:testDebugUnitTest --rerun-tasks

echo "Rendered previews:"
ls -lh wear/build/ui_previews/*.png mobile/build/ui_previews/*.png
