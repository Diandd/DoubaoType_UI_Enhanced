#!/usr/bin/env bash
# Regenerate the README icon and Android assets after editing Doubao.icon.
set -euo pipefail
dir=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$dir/../.." && pwd)
tool="$(xcode-select -p)/../Applications/Icon Composer.app/Contents/Executables/ictool"
if [[ ! -x "$tool" ]]; then
  tool="/Applications/Xcode.app/Contents/Applications/Icon Composer.app/Contents/Executables/ictool"
fi
if [[ -z "${LIBWEBP:-}" ]] || [[ ! -r "$LIBWEBP" ]]; then
  echo 'Set LIBWEBP to the absolute path to libwebp.dylib.' >&2
  exit 1
fi
preview=""
if [[ -n "${1:-}" ]]; then
  mkdir -p "$1"
  preview=$(cd "$1" && pwd)
fi
work=$(mktemp -d)
trap 'rm -r -- "$work"' EXIT
cp -R "$dir/Doubao.icon" "$work"
cd "$work"
"$tool" Doubao.icon --export-image --output-file "$PWD/Master.png" --platform iOS \
  --rendition Default --width 1024 --height 1024 --scale 1
# Keep the iOS mask in the README. The Play Store artwork stays square.
"$tool" Doubao.icon --export-image --output-file "$root/assets/icon.png" --platform iOS \
  --rendition Default --width 512 --height 512 --scale 1
xcrun swiftc -module-cache-path "$work/cache" "$dir/Export.swift" -o Export
DYLD_LIBRARY_PATH="$(dirname "$LIBWEBP")" ./Export "$root" "$LIBWEBP"
if [[ -n "$preview" ]]; then
  cp Master.png circle.png rounded.png square.png foreground.png "$preview/"
fi
