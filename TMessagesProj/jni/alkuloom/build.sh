#!/usr/bin/env bash
# Builds libalkuloom.so (loom-rs + JNI glue) into TMessagesProj_Modules/loom/src/main/jniLibs.
# ABIS="arm64-v8a x86_64" by default; FEATURES=compiler adds loom_page_compile.
set -Eeuo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ndk="${ANDROID_NDK_HOME:-$sdk/ndk/27.2.12479018}"
host=$(ls "$ndk/toolchains/llvm/prebuilt" | head -1)
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
out="$root/TMessagesProj_Modules/loom/src/main/jniLibs"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$root/TMessagesProj/build/alkuloom-target}"
features=()
[ -n "${FEATURES:-}" ] && features=(--features "$FEATURES")
for abi in ${ABIS:-arm64-v8a x86_64}; do
    case "$abi" in
        arm64-v8a) target=aarch64-linux-android ;;
        x86_64) target=x86_64-linux-android ;;
        armeabi-v7a) target=armv7-linux-androideabi ;;
        *) echo "unsupported ABI $abi" >&2; exit 1 ;;
    esac
    clang_target=$target; [ "$target" = armv7-linux-androideabi ] && clang_target=armv7a-linux-androideabi
    upper=$(echo "$target" | tr 'a-z-' 'A-Z_')
    export "CARGO_TARGET_${upper}_LINKER=$bin/${clang_target}23-clang"
    export "CC_${target//-/_}=$bin/${clang_target}23-clang"
    export "AR_${target//-/_}=$bin/llvm-ar"
    cargo build --manifest-path "$here/Cargo.toml" --release --target "$target" "${features[@]}"
    mkdir -p "$out/$abi"
    cp "$CARGO_TARGET_DIR/$target/release/libalkuloom.so" "$out/$abi/"
    ls -l "$out/$abi/libalkuloom.so"
done
