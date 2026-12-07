#!/bin/sh
set -e
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/home/box/jdk/jdk-17.0.13+11}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="$ROOT/kgram-auth-tests/out"
rm -rf "$OUT"
mkdir -p "$OUT"
javac --release 17 -encoding UTF-8 -d "$OUT" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramServerConfig.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramAuthPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramSendPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramTokenPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramFeaturePolicy.java" \
  "$ROOT/kgram-auth-tests/KgramAuthPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramSendPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramTokenPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramFeaturePolicyTest.java"
java -cp "$OUT" KgramAuthPolicyTest "$ROOT"
java -cp "$OUT" KgramSendPolicyTest
java -cp "$OUT" KgramTokenPolicyTest "$ROOT"
java -cp "$OUT" KgramFeaturePolicyTest "$ROOT"
