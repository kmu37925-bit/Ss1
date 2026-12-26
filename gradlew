#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
VERSION=8.13
SHA=20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78
CACHE="${GRADLE_USER_HOME:-$HOME/.gradle}/dayflow-distributions"
mkdir -p "$CACHE"
if [[ ! -x "$CACHE/gradle-$VERSION/bin/gradle" ]]; then
  TEMP="$(mktemp -d)"
  trap 'rm -rf "$TEMP"' EXIT
  curl --proto '=https' --proto-redir =https --tlsv1.2 --fail --location --retry 3 "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip" -o "$TEMP/gradle.zip"
  printf '%s  %s\n' "$SHA" "$TEMP/gradle.zip" | sha256sum --check --strict
  unzip -q "$TEMP/gradle.zip" -d "$TEMP"
  mv "$TEMP/gradle-$VERSION" "$CACHE/"
fi
cd "$ROOT"
exec "$CACHE/gradle-$VERSION/bin/gradle" "$@"
