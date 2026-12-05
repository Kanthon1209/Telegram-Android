#!/bin/sh
set -e
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/home/box/jdk/jdk-17.0.13+11}"
if [ ! -x "$JAVA_HOME/bin/javac" ]; then
  JAVA_HOME="$(dirname "$(dirname "$(command -v javac 2>/dev/null || true)")")"
fi
export PATH="${JAVA_HOME}/bin:$PATH"
OUT="$ROOT/kgram-auth-tests/out-storage"
rm -rf "$OUT"
mkdir -p "$OUT"
javac --release 17 -encoding UTF-8 -d "$OUT" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramLogRetention.java" \
  "$ROOT/kgram-auth-tests/KgramLogRetentionTest.java"
java -cp "$OUT" KgramLogRetentionTest
