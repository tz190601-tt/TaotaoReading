#!/usr/bin/env bash
# 涛涛阅读 - 手动构建脚本（本 VM 里 Gradle 守护进程无法工作，固定用 SDK 工具链打包）
# 用法: ./build-manual.sh  -> 产出 TaotaoReading.apk（debug 签名）
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="$HOME/tools/jdk"
export ANDROID_HOME="$HOME/tools/android-sdk"
BT="$ANDROID_HOME/build-tools/35.0.0"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$JAVA_HOME/bin:$BT:$ANDROID_HOME/platform-tools:$PATH"

OUT=build/manual
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes"

# 1) 编译资源 + 链接 + 生成 R 类
aapt2 compile --dir app/src/main/res -o "$OUT/res.zip"
aapt2 link -o "$OUT/base.apk" -I "$JAR" \
  --manifest app/src/main/AndroidManifest.xml --java "$OUT/gen" "$OUT/res.zip"

# 2) 编译 Java（classpath 含 app/libs 下的 vendor jar，如 jsoup）
LIBS=$(ls app/libs/*.jar 2>/dev/null | tr '\n' ':' || true)
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -source 17 -target 17 -cp "$JAR:$LIBS" -d "$OUT/classes" @"$OUT/sources.txt"

# 3) 转 DEX（libs jar 一并打入）
# 1.0 清理：JVM 自测类（*Test，含内部类）只参与测试编译，不打进 APK
# ——生产代码零引用（已全局检索确认），排除后包体更干净
d8 --lib "$JAR" --output "$OUT" \
  $(find "$OUT/classes" -name '*.class' ! -name '*Test.class' ! -name '*Test$*.class') \
  app/libs/*.jar

# 4) 合并 dex、zipalign、签名
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
# 签名 keystore 必须持久化（放在 ~/tools，不要放 build/ —— 每次构建会清空 build，
# 若 keystore 在里面重建，每个 APK 签名都不同，用户无法覆盖升级）
KS="$HOME/tools/taotao-debug.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out TaotaoReading.apk "$OUT/aligned.apk"
apksigner verify TaotaoReading.apk
echo "BUILD OK -> TaotaoReading.apk"
