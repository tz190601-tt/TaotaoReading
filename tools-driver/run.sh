#!/usr/bin/env bash
# 用法: run.sh <json> <源名> <关键词> [章节序号]
cd "$(dirname "$0")/.."
export JAVA_HOME="$HOME/tools/jdk"
JAR="$HOME/tools/android-sdk/platforms/android-35/android.jar"
LIBS=$(ls build/driver/deps/*.jar | tr '\n' ':')
timeout 600 "$JAVA_HOME/bin/java" -Dfile.encoding=UTF-8 -cp "build/driver/classes:$JAR:$LIBS" Driver "$@"
