#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
javac -d "$TMP" app/src/main/java/io/local/ankiaudio/AudioLogic.java app/src/main/java/io/local/ankiaudio/TtsLogic.java tests/AudioLogicTest.java
java -cp "$TMP" io.local.ankiaudio.AudioLogicTest
