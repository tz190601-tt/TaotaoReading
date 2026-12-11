#!/usr/bin/env bash

set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="$HOME/tools/jdk"
export ANDROID_HOME="$HOME/tools/android-sdk"
BT="$ANDROID_HOME/build-tools/35.0.0"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$JAVA_HOME/bin:$BT:$ANDROID_HOME/platform-tools:$PATH"

OLD_LIBS="$HOME/workspace/android-projects/TaotaoReading/app/libs"

if find app/src/main/res -name 'ic_launcher_foreground.xml' | grep -q .; then
  echo "图标守卫失败: res 下存在矢量 ic_launcher_foreground.xml（定稿图标为位图版）" >&2; exit 1
fi
png_count=$(find app/src/main/res -path '*mipmap*' -name 'ic_launcher*.png' | wc -l)
[ "$png_count" -eq 15 ] || { echo "图标守卫失败: 图标 PNG 数量 $png_count != 15" >&2; exit 1; }
echo "==> 图标守卫通过（位图版，15 个 PNG，无矢量前景）"

VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
VERSION_CODE=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
[ -n "$VERSION" ] && [ -n "$VERSION_CODE" ] || { echo "无法从 AndroidManifest.xml 读取版本号" >&2; exit 1; }
echo "==> 版本 v$VERSION (versionCode $VERSION_CODE)"
OUT=build/manual
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/test-classes" "$OUT/deps"

declare -A SHA=(
  [jsoup-1.18.3.jar]=5BE1CCD3228AE5FD6EED1BD6D827BAC2BC65B91C20E9957D16EA65F739F15302
  [JsoupXpath-2.5.3.jar]=1BCD0643910663A6EB0E506803011B9145B5192B8905B1522AB07D0702CE394A
  [commons-lang3-3.12.0.jar]=D919D904486C037F8D193412DA0C92E22A9FA24230B9D67A57855C5C31C7E94E
  [antlr4-runtime-4.7.2.jar]=4C518B87D4BDFF8B44CD8CBC1AF816E944B62A3FE5B80B781501CF1F4759BBC4
  [slf4j-api-1.7.36.jar]=D3EF575E3E4979678DC01BF1DCCE51021493B4D11FB7F1BE8AD982877C16A1C0
  [slf4j-nop-1.7.36.jar]=C214958B07816CB4412B30C7BDBD4308FFDC6BA2A83767B8F3A9229CBD9274D6
  [rhino-1.7.15.jar]=2427FDCBC149CA0A25CCFBB7C71B01F39AD42708773A47816CD2342861766B63
)
for name in "${!SHA[@]}"; do
  dst="$OUT/deps/$name"
  if [ "$name" = "slf4j-nop-1.7.36.jar" ]; then
    [ -f "$dst" ] || curl -sL --max-time 120 -o "$dst" \
      "https://repo1.maven.org/maven2/org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36.jar"
  else
    cp "$OLD_LIBS/$name" "$dst"
  fi
  actual=$(sha256sum "$dst" | cut -d' ' -f1 | tr 'a-f' 'A-F')
  [ "$actual" = "${SHA[$name]}" ] || { echo "SHA-256 校验失败: $name" >&2; exit 1; }
done
LIBS=$(ls "$OUT"/deps/*.jar | tr '\n' ':')
echo "==> 依赖 SHA-256 全部通过（7 个）"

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
TESTDATA_DIR="$HOME/workspace/android-projects/testdata"
pass=0
while IFS= read -r f; do
  cls=$(echo "$f" | sed 's|app/src/test/java/||; s|/|.|g; s|\.java$||')
  echo "  RUN $cls"
  java -Dfile.encoding=UTF-8 -Dtestdata.dir="$TESTDATA_DIR" \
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
KS="$HOME/tools/taotao-debug.keystore"
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "TaotaoReading-v$VERSION.apk" "$OUT/aligned.apk"
apksigner verify "TaotaoReading-v$VERSION.apk"
aapt2 dump badging "TaotaoReading-v$VERSION.apk" | sed -n '1,3p'
echo "BUILD OK -> TaotaoReading-v$VERSION.apk"
