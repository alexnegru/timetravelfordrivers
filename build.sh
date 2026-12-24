#!/usr/bin/env bash
# Build the debug APK. Pass Gradle tasks as arguments to run something else.
#
# Why a container: this box is aarch64, and Google ships aapt2/aidl/zipalign/
# split-select as linux-x86_64 only. The SDK's copies are replaced with the
# ARM64 drop-ins from Commit451/android-arm-build-tools, but those need
# glibc >= 2.36 and the host runs Ubuntu 22.04 (2.35). Ubuntu 24.04 in a
# container has 2.39, and because the host is ARM the container is native —
# no emulation anywhere in the pipeline.
set -euo pipefail

# The .android mount keeps debug.keystore across builds. Without it each
# throwaway container signs with a new key, and a phone must uninstall the app
# before every update.
GRADLE_VER=8.11.1
GRADLE_DIR=/root/gradle-dist/gradle-$GRADLE_VER
HERE=$(cd "$(dirname "$0")" && pwd)

if [ ! -x "$GRADLE_DIR/bin/gradle" ]; then
    echo "Gradle $GRADLE_VER missing at $GRADLE_DIR" >&2
    exit 1
fi

mkdir -p /root/.gradle-docker /root/.android-docker

exec docker run --rm \
    -v /root/android-sdk:/sdk \
    -v "$HERE":/work \
    -v /root/.gradle-docker:/gradle-home \
    -v /root/.android-docker:/root/.android \
    -v "$GRADLE_DIR":/gradle:ro \
    -w /work \
    smartiban-android \
    /gradle/bin/gradle "${@:-:app:assembleDebug}" --no-daemon --console=plain \
    -Pandroid.aapt2FromMavenOverride=/sdk/build-tools/35.0.1/aapt2
