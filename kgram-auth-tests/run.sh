#!/bin/sh
set -e
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
JAVA_HOME="${JAVA_HOME:-/home/box/jdk/jdk-17.0.21+9}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="$ROOT/kgram-auth-tests/out"
JSON_JAR="${JSON_JAR:-/home/box/.gradle/caches/modules-2/files-2.1/org.json/json/20180813/8566b2b0391d9d4479ea225645c6ed47ef17fe41/json-20180813.jar}"
rm -rf "$OUT"
mkdir -p "$OUT"
javac --release 17 -encoding UTF-8 -cp "$JSON_JAR" -d "$OUT" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramServerConfig.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramAuthPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramTokenPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramSendPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramGroupPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramLiveKitPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramMediaPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramFaceUrlPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramObjectUrlPolicy.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/OpenIMProtoLite.java" \
  "$ROOT/kgram-auth-tests/KgramAuthPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramTokenPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramSendPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramGroupPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramLiveKitPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramMediaPolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramFaceUrlPolicyTest.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramFeaturePolicy.java" \
  "$ROOT/kgram-auth-tests/KgramFeaturePolicyTest.java" \
  "$ROOT/kgram-auth-tests/KgramObjectUrlPolicyTest.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramConnectionPolicy.java" \
  "$ROOT/kgram-auth-tests/KgramConnectionPolicyTest.java" \
  "$ROOT/TMessagesProj/src/main/java/org/telegram/messenger/kgram/KgramAccountPolicy.java" \
  "$ROOT/kgram-auth-tests/KgramAccountPolicyTest.java"
java -cp "$OUT:$JSON_JAR" KgramAuthPolicyTest "$ROOT"
java -cp "$OUT:$JSON_JAR" KgramTokenPolicyTest
java -cp "$OUT:$JSON_JAR" KgramSendPolicyTest "$ROOT"
java -cp "$OUT:$JSON_JAR" KgramGroupPolicyTest
java -cp "$OUT:$JSON_JAR" KgramLiveKitPolicyTest "$ROOT"
java -cp "$OUT:$JSON_JAR" KgramMediaPolicyTest
java -cp "$OUT:$JSON_JAR" KgramFaceUrlPolicyTest
java -cp "$OUT:$JSON_JAR" KgramFeaturePolicyTest "$ROOT"
java -cp "$OUT:$JSON_JAR" KgramObjectUrlPolicyTest
java -cp "$OUT:$JSON_JAR" KgramConnectionPolicyTest "$ROOT"
java -cp "$OUT:$JSON_JAR" KgramAccountPolicyTest "$ROOT"
