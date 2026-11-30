#!/bin/sh
# Rebuild the two Android slices of the vendored engine with the pinned NDK.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.1.12297006}
case "$(uname -s)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo "Unsupported NDK host" >&2; exit 1 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
dir="$root/android/app/build/reckless"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/aarch64-linux-android26-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$bin/x86_64-linux-android26-clang"
export RUSTUP_TOOLCHAIN="${RUSTUP_TOOLCHAIN:-1.99.0}"
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-soname,libreckless.so"
for abi in arm64-v8a x86_64; do
    case "$abi" in arm64-v8a) triple=aarch64-linux-android ;; x86_64) triple=x86_64-linux-android ;; esac
    cargo build --locked --lib --release --no-default-features --target "$triple" --manifest-path "$root/ios/Vendor/Reckless/Cargo.toml" --target-dir "$dir"
    dest="$root/android/app/src/main/cpp/reckless/$abi"
    mkdir -p "$dest"
    "$bin/llvm-strip" -o "$dest/libreckless.so" "$dir/$triple/release/libreckless.so"
done
