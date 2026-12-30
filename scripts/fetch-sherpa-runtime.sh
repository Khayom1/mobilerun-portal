#!/usr/bin/env bash
# Optional prefetch for offline builds. Gradle's prepareSherpaRuntime performs the same pinned check.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
dir="$root/app/libs"
file="$dir/sherpa-onnx-static-link-onnxruntime-1.13.8.aar"
url="https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-static-link-onnxruntime-1.13.8.aar"
sha="b22c3fc1b6a45666d28892bb2f7694beeb77a8362d7ebd77c1a5431ec9435471"
size=38691998
verify() {
  test -f "$1" && test "$(wc -c < "$1" | tr -d ' ')" = "$size" &&
    test "$( (sha256sum "$1" 2>/dev/null || shasum -a 256 "$1") | awk '{print $1}')" = "$sha"
}
if verify "$file"; then echo "Sherpa runtime already verified"; exit 0; fi
mkdir -p "$dir"
tmp="$(mktemp "$dir/.sherpa-runtime-XXXXXX.tmp")"
trap 'rm -f "$tmp"' EXIT
curl --fail --location --retry 2 --max-time 240 --proto '=https' --proto-redir '=https' --output "$tmp" "$url"
verify "$tmp" || { echo "Sherpa archive failed integrity verification" >&2; exit 1; }
mv "$tmp" "$file"
echo "Verified Sherpa runtime: $file"
