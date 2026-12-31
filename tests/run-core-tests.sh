#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac -encoding UTF-8 -source 17 -target 17 -d "$out" app/src/main/java/com/axvii/docpro/{ReaderCore,LegacyWord,PresentationReader,SpreadsheetReader,FileGroup}.java tests/CoreSmoke.java
java -cp "$out" CoreSmoke tests/fixtures
