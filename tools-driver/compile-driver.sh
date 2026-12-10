#!/usr/bin/env bash
# 编译主源码+teststubs+Driver 到 build/driver/classes（离线四环驱动用）
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="$HOME/tools/jdk"
export ANDROID_HOME="$HOME/tools/android-sdk"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$JAVA_HOME/bin:$PATH"
OLD_LIBS="$HOME/workspace/android-projects/TaotaoReading/app/libs"
OUT=build/driver
mkdir -p "$OUT/deps" "$OUT/classes" "$OUT/gen"
for name in jsoup-1.18.3.jar JsoupXpath-2.5.3.jar commons-lang3-3.12.0.jar antlr4-runtime-4.7.2.jar slf4j-api-1.7.36.jar rhino-1.7.15.jar; do
  cp -n "$OLD_LIBS/$name" "$OUT/deps/$name"
done
if [ ! -f "$OUT/deps/slf4j-nop-1.7.36.jar" ]; then
  curl -sL --max-time 120 -o "$OUT/deps/slf4j-nop-1.7.36.jar" \
    "https://repo1.maven.org/maven2/org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36.jar"
fi
LIBS=$(ls "$OUT"/deps/*.jar | tr '\n' ':')
# 生成 R 类（aapt2 link 的 --java 产物在正式构建里；驱动只需主源码引用的 R，用既有 build/manual-v2310/gen 若存在）
GEN=""
if [ -d build/manual-v2310/gen ]; then GEN=build/manual-v2310/gen; fi
find app/src/main/java teststubs tools-driver ${GEN} -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" -d "$OUT/classes" @"$OUT/sources.txt"
echo "DRIVER CLASSES OK"
echo "RUN: java -Dfile.encoding=UTF-8 -cp build/driver/classes:$JAR:<libs> Driver <json> <源名> <关键词>"
