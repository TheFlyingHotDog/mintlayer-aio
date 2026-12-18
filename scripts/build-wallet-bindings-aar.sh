#!/usr/bin/env bash
# Reproducible build & 16 KB page-size alignment verification script for
# app/libs/mintlayer-wallet-bindings-0.2.0.aar from official mintlayer/rust-sdk.
#
# Usage:
#   ANDROID_NDK_HOME=/path/to/ndk/28.2.13676358 ./scripts/build-wallet-bindings-aar.sh
#
# Prerequisites:
#   - Rust toolchain + cargo-ndk + targets:
#       aarch64-linux-android, armv7-linux-androideabi, x86_64-linux-android
#   - Android NDK r28c (28.2.13676358)
#   - Java 17+ / Gradle (for assembling the upstream Android library AAR)
#   - llvm-readelf (bundled with Android NDK r28c)
set -euo pipefail

UPSTREAM_REPO="https://github.com/mintlayer/rust-sdk.git"
UPSTREAM_TAG="wallet-bindings-v0.2.0"
EXPECTED_NDK_VERSION="28.2.13676358"
EXPECTED_AAR_SHA256="d577951eb071d179c46a3cbcdace671bec62513a0c9eb4dcd89aaa25dd276ea5"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_AAR="${REPO_ROOT}/app/libs/mintlayer-wallet-bindings-0.2.0.aar"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "${WORK_DIR}"' EXIT

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  echo "ERROR: Set ANDROID_NDK_HOME to Android NDK r28c (${EXPECTED_NDK_VERSION})." >&2
  exit 1
fi

echo "==> Cloning ${UPSTREAM_REPO} at tag ${UPSTREAM_TAG}..."
git clone --depth 1 --branch "${UPSTREAM_TAG}" "${UPSTREAM_REPO}" "${WORK_DIR}/rust-sdk"
RESOLVED_COMMIT="$(git -C "${WORK_DIR}/rust-sdk" rev-parse HEAD)"
echo "==> Upstream ${UPSTREAM_TAG} resolved commit: ${RESOLVED_COMMIT}"

# Enforce Android 15/16 16 KB ELF page-size alignment on all native .so outputs
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384"

cd "${WORK_DIR}/rust-sdk"
echo "==> Cross-compiling libmintlayer_wallet_bindings.so for arm64-v8a, armeabi-v7a, x86_64..."
cargo ndk \
  -t arm64-v8a \
  -t armeabi-v7a \
  -t x86_64 \
  -o "${WORK_DIR}/jniLibs" \
  build --release -p mintlayer-wallet-bindings

LLVM_READELF="$(find "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt" -name llvm-readelf -type f | head -n 1 || true)"
if [ -z "${LLVM_READELF}" ]; then
  echo "ERROR: llvm-readelf not found under ${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt; cannot verify 16 KB ELF alignment." >&2
  exit 1
fi

echo "==> Verifying >= 16 KB (0x4000) LOAD segment alignment via ${LLVM_READELF}..."
for SO in \
  "${WORK_DIR}/jniLibs/arm64-v8a/libmintlayer_wallet_bindings.so" \
  "${WORK_DIR}/jniLibs/x86_64/libmintlayer_wallet_bindings.so"
do
  LOAD_LINES="$("${LLVM_READELF}" -l "${SO}" | awk '$1 == "LOAD" { print $0 }')"
  if [ -z "${LOAD_LINES}" ]; then
    echo "ERROR: No ELF LOAD segments found in ${SO}" >&2
    exit 1
  fi
  echo "${LOAD_LINES}"
  while IFS= read -r LINE; do
    ALIGN_HEX="$(printf '%s\n' "${LINE}" | awk '{print $NF}')"
    ALIGN_DEC=$((ALIGN_HEX))
    if [ "${ALIGN_DEC}" -lt 16384 ]; then
      echo "ERROR: ${SO} has LOAD segment with alignment ${ALIGN_HEX} (< 0x4000 / 16 KB)!" >&2
      exit 1
    fi
  done <<< "${LOAD_LINES}"
done

echo "==> Existing vendored AAR SHA-256 check (${OUT_AAR}):"
if [ -f "${OUT_AAR}" ]; then
  ACTUAL_SHA="$(sha256sum "${OUT_AAR}" | awk '{print $1}')"
  echo "    Actual:   ${ACTUAL_SHA}"
  echo "    Expected: ${EXPECTED_AAR_SHA256}"
  if [ "${ACTUAL_SHA}" != "${EXPECTED_AAR_SHA256}" ]; then
    echo "ERROR: Vendored AAR SHA-256 mismatch!" >&2
    exit 1
  fi
fi

echo "==> Build artifacts generated under ${WORK_DIR}/jniLibs (upstream commit ${RESOLVED_COMMIT})."
echo "    Repackage into AAR with the matching UniFFI Kotlin bindings and update app/build.gradle.kts if upgrading."
