#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-}}"
[ -n "$ANDROID_HOME" ] || { echo "缺少 ANDROID_HOME/ANDROID_SDK_ROOT" >&2; exit 1; }
BT="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
for tool in java javac aapt2 d8 zipalign apksigner curl sha256sum zip; do
  command -v "$tool" >/dev/null 2>&1 || { echo "缺少工具: $tool" >&2; exit 1; }
done
[ -f "$JAR" ] || { echo "找不到 $JAR" >&2; exit 1; }

for name in TAOTAO_STORE_FILE TAOTAO_STORE_PASSWORD TAOTAO_KEY_ALIAS TAOTAO_KEY_PASSWORD; do
  [ -n "${!name:-}" ] || { echo "缺少发布签名环境变量 $name；拒绝退回 Debug 身份" >&2; exit 1; }
done
[ -f "$TAOTAO_STORE_FILE" ] || { echo "发布密钥不存在: $TAOTAO_STORE_FILE" >&2; exit 1; }

if find app/src/main/res -name 'ic_launcher_foreground.xml' | grep -q .; then
  echo "图标守卫失败: res 下存在矢量 ic_launcher_foreground.xml" >&2; exit 1
fi
png_count=$(find app/src/main/res -path '*mipmap*' -name 'ic_launcher*.png' | wc -l | tr -d ' ')
[ "$png_count" -eq 15 ] || { echo "图标守卫失败: 图标 PNG 数量 $png_count != 15" >&2; exit 1; }
echo "==> 图标守卫通过（位图版，15 个 PNG，无矢量前景）"

VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
VERSION_CODE=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
[ -n "$VERSION" ] && [ -n "$VERSION_CODE" ] || { echo "无法从 AndroidManifest.xml 读取版本号" >&2; exit 1; }
echo "==> 版本 v$VERSION (versionCode $VERSION_CODE)"

OUT=build/manual
DEPS=.build/cache
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/test-classes" "$OUT/deps" "$DEPS"

NAMES=(
  jsoup-1.24.1.jar JsoupXpath-2.5.3.jar commons-lang3-3.18.0.jar antlr4-runtime-4.7.2.jar
  slf4j-api-1.7.36.jar slf4j-nop-1.7.36.jar rhino-1.7.15.1.jar
)
URLS=(
  https://repo1.maven.org/maven2/org/jsoup/jsoup/1.24.1/jsoup-1.24.1.jar
  https://repo1.maven.org/maven2/cn/wanghaomiao/JsoupXpath/2.5.3/JsoupXpath-2.5.3.jar
  https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar
  https://repo1.maven.org/maven2/org/antlr/antlr4-runtime/4.7.2/antlr4-runtime-4.7.2.jar
  https://repo1.maven.org/maven2/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar
  https://repo1.maven.org/maven2/org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36.jar
  https://repo1.maven.org/maven2/org/mozilla/rhino/1.7.15.1/rhino-1.7.15.1.jar
)
HASHES=(
  FABBB4AAF7FB5340AED0613826ECD110427999D765D8E0367CEDDE2950D7097C
  1BCD0643910663A6EB0E506803011B9145B5192B8905B1522AB07D0702CE394A
  4EEEAE8D20C078ABB64B015EC158ADD383AC581571CDDC45C68F0C9AE0230720
  4C518B87D4BDFF8B44CD8CBC1AF816E944B62A3FE5B80B781501CF1F4759BBC4
  D3EF575E3E4979678DC01BF1DCCE51021493B4D11FB7F1BE8AD982877C16A1C0
  C214958B07816CB4412B30C7BDBD4308FFDC6BA2A83767B8F3A9229CBD9274D6
  F3520A0E2E22D550F1216A456BE233EB5385BF08E3219407DECE7A16369EB38F
)
for i in "${!NAMES[@]}"; do
  name="${NAMES[$i]}"
  src="$DEPS/$name"
  actual=""
  if [ -f "$src" ]; then
    actual=$(sha256sum "$src" | cut -d' ' -f1 | tr 'a-f' 'A-F')
  fi
  if [ "$actual" != "${HASHES[$i]}" ]; then
    curl -fsSL --max-time 120 -o "$src.tmp" "${URLS[$i]}"
    actual=$(sha256sum "$src.tmp" | cut -d' ' -f1 | tr 'a-f' 'A-F')
    [ "$actual" = "${HASHES[$i]}" ] || { rm -f "$src.tmp"; echo "SHA-256 校验失败: $name" >&2; exit 1; }
    mv "$src.tmp" "$src"
  fi
  cp "$src" "$OUT/deps/$name"
done
LIBS=$(find "$OUT/deps" -name '*.jar' -print | sort | paste -sd: -)
echo "==> 依赖 SHA-256 全部通过（${#NAMES[@]} 个）"

aapt2 compile --dir app/src/main/res -o "$OUT/res.zip"
sed 's|<manifest |<manifest package="com.taotao.reading" |' \
  app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
aapt2 link -o "$OUT/base.apk" -I "$JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --java "$OUT/gen" "$OUT/res.zip"
echo "==> 资源链接完成"

find app/src/main/java app/src/test/java teststubs "$OUT/gen" -name '*.java' > "$OUT/test-sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" \
  -d "$OUT/test-classes" @"$OUT/test-sources.txt"
pass=0
while IFS= read -r f; do
  cls=$(echo "$f" | sed 's|app/src/test/java/||; s|/|.|g; s|\.java$||')
  echo "  RUN $cls"
  java -Dfile.encoding=UTF-8 -Dtestdata.dir="$PWD/testdata" \
    -cp "$OUT/test-classes:$JAR:$LIBS" "$cls" > "$OUT/test-$pass.log" 2>&1 \
    || { echo "自测失败: $cls（日志 $OUT/test-$pass.log）" >&2; exit 1; }
  pass=$((pass+1))
done < <(find app/src/test/java -name '*Test.java' | sort)
echo "==> JVM 自测全部通过：$pass 类"

find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" -d "$OUT/classes" @"$OUT/sources.txt"
d8 --lib "$JAR" --min-api 26 --output "$OUT" \
  $(find "$OUT/classes" -name '*.class') "$OUT"/deps/*.jar
echo "==> DEX 完成"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$TAOTAO_STORE_FILE" --ks-pass env:TAOTAO_STORE_PASSWORD \
  --ks-key-alias "$TAOTAO_KEY_ALIAS" --key-pass env:TAOTAO_KEY_PASSWORD \
  --out "TaotaoReading-v$VERSION.apk" "$OUT/aligned.apk"
apksigner verify "TaotaoReading-v$VERSION.apk"
aapt2 dump badging "TaotaoReading-v$VERSION.apk" | sed -n '1,3p'
echo "BUILD OK -> TaotaoReading-v$VERSION.apk"
