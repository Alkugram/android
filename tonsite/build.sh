#!/bin/bash
# Rebuilds TMessagesProj/libs/tonsite.aar from go/ (the iOS app's tonsite module, iOS 42f9af5c21).
# Needs go, gomobile (go install golang.org/x/mobile/cmd/gomobile@latest) and the Android NDK.
set -euo pipefail
cd "$(dirname "$0")/go"
export PATH="$PATH:$(go env GOPATH)/bin"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/28.2.13676358}"
go get golang.org/x/mobile/bind >/dev/null
mkdir -p ../../TMessagesProj/libs
gomobile bind -target=android/arm64,android/arm,android/amd64 -androidapi 23 -javapkg org.alkugram -trimpath -ldflags="-s -w" -o ../../TMessagesProj/libs/tonsite.aar .
rm -f ../../TMessagesProj/libs/tonsite-sources.jar
go mod tidy >/dev/null 2>&1 || true
