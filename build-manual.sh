#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

: "${ANDROID_HOME:=${ANDROID_SDK_ROOT:-}}"
[ -n "$ANDROID_HOME" ] || { echo "缺少 ANDROID_HOME/ANDROID_SDK_ROOT" >&2; exit 1; }
BT="${ANDROID_BUILD_TOOLS:-$ANDROID_HOME/build-tools/35.0.0}"
[ "$(basename "$BT")" = "35.0.0" ] || { echo "build-tools 版本未钉死: $BT（要求 35.0.0）" >&2; exit 1; }
export PATH="$BT:$PATH"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
for tool in java javac aapt2 d8 zipalign apksigner curl sha256sum zip unzip; do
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
for icon in app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher_foreground{,_night}.png \
            app/src/main/res/mipmap{,-night}/ic_launcher{,_round}.xml \
            app/src/main/res/drawable-nodpi/ic_launcher_monochrome.png; do
  [ -s "$icon" ] || { echo "缺少图标或图标为空 $icon" >&2; exit 1; }
done
echo "==> 昼夜自适应图标与单色图标检查通过"

VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
VERSION_CODE=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' app/src/main/AndroidManifest.xml)
[ -n "$VERSION" ] && [ -n "$VERSION_CODE" ] || { echo "无法从 AndroidManifest.xml 读取版本号" >&2; exit 1; }
echo "==> 版本 v$VERSION (versionCode $VERSION_CODE)"
rm -f "TaotaoWanxiang-v$VERSION.apk"

OUT=build/manual
DEPS=.build/cache
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/test-classes" "$OUT/deps" "$DEPS"

NAMES=(
  jsoup-1.24.1.jar JsoupXpath-2.5.3.jar commons-lang3-3.18.0.jar antlr4-runtime-4.7.2.jar
  slf4j-api-1.7.36.jar slf4j-nop-1.7.36.jar rhino-1.7.15.1.jar
  media3-exoplayer-1.9.4.aar media3-exoplayer-hls-1.9.4.aar media3-common-1.9.4.aar
  media3-container-1.9.4.aar media3-datasource-1.9.4.aar media3-decoder-1.9.4.aar
  media3-extractor-1.9.4.aar media3-database-1.9.4.aar
  annotation-jvm-1.6.0.jar annotation-experimental-1.3.1.aar collection-1.2.0.jar
  core-1.8.0.aar exifinterface-1.3.6.aar concurrent-futures-1.0.0.jar
  lifecycle-runtime-2.3.1.aar lifecycle-common-2.3.1.jar versionedparcelable-1.1.1.aar
  guava-33.3.1-android.jar failureaccess-1.0.2.jar
  listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
  jsr305-3.0.2.jar checker-qual-3.43.0.jar error_prone_annotations-2.28.0.jar
  j2objc-annotations-3.0.0.jar
  core-common-2.1.0.jar core-runtime-2.1.0.aar kotlin-stdlib-2.0.20.jar
  annotations-13.0.jar
)
URLS=(
  https://repo1.maven.org/maven2/org/jsoup/jsoup/1.24.1/jsoup-1.24.1.jar
  https://repo1.maven.org/maven2/cn/wanghaomiao/JsoupXpath/2.5.3/JsoupXpath-2.5.3.jar
  https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar
  https://repo1.maven.org/maven2/org/antlr/antlr4-runtime/4.7.2/antlr4-runtime-4.7.2.jar
  https://repo1.maven.org/maven2/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar
  https://repo1.maven.org/maven2/org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36.jar
  https://repo1.maven.org/maven2/org/mozilla/rhino/1.7.15.1/rhino-1.7.15.1.jar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-exoplayer/1.9.4/media3-exoplayer-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-exoplayer-hls/1.9.4/media3-exoplayer-hls-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-common/1.9.4/media3-common-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-container/1.9.4/media3-container-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-datasource/1.9.4/media3-datasource-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-decoder/1.9.4/media3-decoder-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-extractor/1.9.4/media3-extractor-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/media3/media3-database/1.9.4/media3-database-1.9.4.aar
  https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.6.0/annotation-jvm-1.6.0.jar
  https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-experimental/1.3.1/annotation-experimental-1.3.1.aar
  https://dl.google.com/dl/android/maven2/androidx/collection/collection/1.2.0/collection-1.2.0.jar
  https://dl.google.com/dl/android/maven2/androidx/core/core/1.8.0/core-1.8.0.aar
  https://dl.google.com/dl/android/maven2/androidx/exifinterface/exifinterface/1.3.6/exifinterface-1.3.6.aar
  https://dl.google.com/dl/android/maven2/androidx/concurrent/concurrent-futures/1.0.0/concurrent-futures-1.0.0.jar
  https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime/2.3.1/lifecycle-runtime-2.3.1.aar
  https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-common/2.3.1/lifecycle-common-2.3.1.jar
  https://dl.google.com/dl/android/maven2/androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1.aar
  https://repo1.maven.org/maven2/com/google/guava/guava/33.3.1-android/guava-33.3.1-android.jar
  https://repo1.maven.org/maven2/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar
  https://repo1.maven.org/maven2/com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar
  https://repo1.maven.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar
  https://repo1.maven.org/maven2/org/checkerframework/checker-qual/3.43.0/checker-qual-3.43.0.jar
  https://repo1.maven.org/maven2/com/google/errorprone/error_prone_annotations/2.28.0/error_prone_annotations-2.28.0.jar
  https://repo1.maven.org/maven2/com/google/j2objc/j2objc-annotations/3.0.0/j2objc-annotations-3.0.0.jar
  https://dl.google.com/dl/android/maven2/androidx/arch/core/core-common/2.1.0/core-common-2.1.0.jar
  https://dl.google.com/dl/android/maven2/androidx/arch/core/core-runtime/2.1.0/core-runtime-2.1.0.aar
  https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.0.20/kotlin-stdlib-2.0.20.jar
  https://repo1.maven.org/maven2/org/jetbrains/annotations/13.0/annotations-13.0.jar
)
HASHES=(
  FABBB4AAF7FB5340AED0613826ECD110427999D765D8E0367CEDDE2950D7097C
  1BCD0643910663A6EB0E506803011B9145B5192B8905B1522AB07D0702CE394A
  4EEEAE8D20C078ABB64B015EC158ADD383AC581571CDDC45C68F0C9AE0230720
  4C518B87D4BDFF8B44CD8CBC1AF816E944B62A3FE5B80B781501CF1F4759BBC4
  D3EF575E3E4979678DC01BF1DCCE51021493B4D11FB7F1BE8AD982877C16A1C0
  C214958B07816CB4412B30C7BDBD4308FFDC6BA2A83767B8F3A9229CBD9274D6
  F3520A0E2E22D550F1216A456BE233EB5385BF08E3219407DECE7A16369EB38F
  F362B5E0AFA17654234ECC6D61C4D57B7E299B3FEA550F4409C7D2B1BE7283CD
  F8540171A92C61B3725166A946E9935DD7D083EF5C1F4DA8131C74472AB84C36
  7A75D0200839800FEAE0CC15BFC6166166475994515EF95183B27ABE0527C188
  F73CEA4FE8A2BF9EB6462BFB7A547D1AAF55395D0007EED6FADB129B56927C0D
  CCAF5530A31E64DFFE2A803FEEEB654E7E81FC4A2597F6D929CE7A9ABA7FF13E
  2337461B4ED4EC3CD32330CD530D9B471D5D45B76410F6E0D66F1331C9A0BC08
  FB1D260CEA679EFD3568B4B4B02C9AA1DD84CEF847CD50F93F50CA02E59CB20B
  DE88A2CA8FD1EFB1DBE7D8CD4C728FCA15FAFB629442514A689DEA1788817637
  60B10B5EF5769B79570172E015B8159405C92F034BA88B9391A977589C9DEB4E
  E4D49DC3880B7B7437EA54CE71461E02897FAA4E1ECC53E63ECADB1A14C20C9C
  16D77E8C443FA55FE9A6074D00445D520CA5C9F913CEFDBF4828356255214E42
  48C64A15EC3EB11BFB33339E5CEB70EC7F821BD2DFA2EB8675EBD5353317E792
  1804105E9E05FDD8F760413BAD5DE498C381AA329F4F9D94C851BC891AC654C6
  5595A40E278A7B39FA78A09490E3D7F3FAA95C7B01447148BD38B5ADE0605C35
  DD294F4A689C71FF877FD41F3B67A3A62F7760D44CE420E6130F1FC3569D8F00
  15848FB56DB32F4C7CDC72B324003183D52A4884D6BF09BE708AC7F587D139B5
  57E8D93260D18D5B9007C9EED3C64AD159DE90C8609EBFC74A347CBD514535A4
  2C3E41D1B380F2044D257947A3AA82DABF3AE4B978622745254AA18B6CF89AB0
  8A8F81CF9B359E3F6DFA691A1E776985C061EF2F223C9B2C80753E1B458E8064
  B372A037D4230AA57FBEFFDEF30FD6123F9C0C2DB85D0ACED00C91B974F33F99
  766AD2A0783F2687962C8AD74CEECC38A28B9F72A2D085EE438B7813E928D0C7
  3FBC2E98F05854C3DF16DF9ABAA955B91B15B3ECAC33623208ED6424640EF0F6
  F3FC8A3A0A4020706A373B00E7F57C2512DD26D1F83D28C7D38768F8682B231E
  88241573467DDCA44FFD4D74AA04C2BBFD11BF7C17E0C342C94C9DE7A70A7C64
  FE1237BF029D063E7F29FE39AEAF73EF74C8B0A3658486FC29D3C54326653889
  DD77615BD3DD275AFB11B62DF25BAE46B10B4A117CD37943AF45BDCBF8755852
  FB169596659A518357C4B2C16F43DC75AB1C4980565ED4B4A317A050E5E39006
  ACE2A10DC8E2D5FD34925ECAC03E4988B2C0F851650C94B8CEF49BA1BD111478
)
[ "${#NAMES[@]}" -eq "${#URLS[@]}" ] && [ "${#NAMES[@]}" -eq "${#HASHES[@]}" ] \
  || { echo "依赖清单三数组长度不一致: NAMES=${#NAMES[@]} URLS=${#URLS[@]} HASHES=${#HASHES[@]}" >&2; exit 1; }
for i in "${!NAMES[@]}"; do
  name="${NAMES[$i]}"
  src="$DEPS/$name"
  actual=""
  if [ -f "$src" ]; then
    actual=$(sha256sum "$src" | cut -d' ' -f1 | tr 'a-f' 'A-F')
  fi
  if [ "$actual" != "${HASHES[$i]}" ]; then
    curl -fsSL --retry 3 --retry-delay 2 --max-time 120 -o "$src.tmp" "${URLS[$i]}"
    actual=$(sha256sum "$src.tmp" | cut -d' ' -f1 | tr 'a-f' 'A-F')
    [ "$actual" = "${HASHES[$i]}" ] || { rm -f "$src.tmp"; echo "SHA-256 校验失败: $name" >&2; exit 1; }
    mv "$src.tmp" "$src"
  fi
  cp "$src" "$OUT/deps/$name"
done
echo "==> 依赖 SHA-256 全部通过（${#NAMES[@]} 个）"

mkdir -p "$OUT/aar"
LIB_RES_ZIPS=()
EXTRA_PACKAGES=""
APP_FACTORY=""
for aar in "$OUT"/deps/*.aar; do
  base=$(basename "$aar" .aar)
  dir="$OUT/aar/$base"
  mkdir -p "$dir"
  unzip -q -o "$aar" -d "$dir"
  [ -f "$dir/classes.jar" ] || { echo "AAR 缺少 classes.jar: $base" >&2; exit 1; }
  for sub in libs jni assets; do
    [ ! -d "$dir/$sub" ] || { echo "AAR 含未支持目录 $sub: $base（手动链不打包 libs/jni/assets）" >&2; exit 1; }
  done
  if grep -Eq '<(provider|receiver|service|activity)[ >]' "$dir/AndroidManifest.xml"; then
    echo "AAR 清单含未合并组件: $base（手动链不做清单合并）" >&2; exit 1
  fi
  while IFS= read -r perm; do
    [ -n "$perm" ] || continue
    grep -q "android:name=\"$perm\"" app/src/main/AndroidManifest.xml \
      || { echo "AAR 权限未在 App 清单声明: $base $perm" >&2; exit 1; }
  done < <(grep -o 'uses-permission android:name="[^"]*"' "$dir/AndroidManifest.xml" | sed 's/.*android:name="//; s/"$//' || true)
  factory=$(sed -n 's/.*appComponentFactory="\([^"]*\)".*/\1/p' "$dir/AndroidManifest.xml" | head -1)
  if [ -n "$factory" ]; then
    if [[ ! "$factory" =~ ^[A-Za-z_][A-Za-z0-9_.]*$ ]] || [[ -n "$APP_FACTORY" && "$APP_FACTORY" != "$factory" ]]; then
      echo "AAR appComponentFactory 非法或冲突: $base $factory" >&2; exit 1
    fi
    APP_FACTORY="$factory"
  fi
  cp "$dir/classes.jar" "$OUT/deps/$base-classes.jar"
  pkg=$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$dir/AndroidManifest.xml" | head -1)
  [ -n "$pkg" ] || { echo "AAR 无法解析包名: $base" >&2; exit 1; }
  if [ -z "$EXTRA_PACKAGES" ]; then EXTRA_PACKAGES="$pkg"; else EXTRA_PACKAGES="$EXTRA_PACKAGES:$pkg"; fi
  if [ -d "$dir/res" ]; then
    aapt2 compile --dir "$dir/res" -o "$OUT/$base-res.zip"
    LIB_RES_ZIPS+=("$OUT/$base-res.zip")
  fi
done
LIBS=$(find "$OUT/deps" -name '*.jar' -print | sort | paste -sd: -)
echo "==> AAR 解包完成，库包: $EXTRA_PACKAGES"

aapt2 compile --dir app/src/main/res -o "$OUT/res.zip"
factory_attr=""
if [ -n "$APP_FACTORY" ]; then factory_attr="android:appComponentFactory=\"$APP_FACTORY\" "; fi
sed -e 's|<manifest |<manifest package="com.taotao.wanxiang" |' -e '/WAKE_LOCK/d' \
  -e "s|<application |<application $factory_attr|" \
  app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
ASSETS_ARGS=()
[ -d app/src/main/assets ] && ASSETS_ARGS=(-A app/src/main/assets)
aapt2 link -o "$OUT/base.apk" -I "$JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --java "$OUT/gen" --extra-packages "$EXTRA_PACKAGES" \
  "${ASSETS_ARGS[@]}" "$OUT/res.zip" "${LIB_RES_ZIPS[@]}"
echo "==> 资源链接完成"

find app/src/main/java app/src/test/java teststubs "$OUT/gen" -name '*.java' > "$OUT/test-sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" \
  -d "$OUT/test-classes" @"$OUT/test-sources.txt"
find app/src/test/java -name '*Test.java' | sort > "$OUT/test-list.txt"
test_count=$(wc -l < "$OUT/test-list.txt" | tr -d ' ')
[ "$test_count" -gt 0 ] || { echo "自测清单为空，拒绝假绿" >&2; exit 1; }
pass=0
while IFS= read -r f; do
  cls=$(echo "$f" | sed 's|app/src/test/java/||; s|/|.|g; s|\.java$||')
  echo "  RUN $cls"
  java -Dfile.encoding=UTF-8 -Dtestdata.dir="$PWD/testdata" \
    -cp "$OUT/test-classes:$JAR:$LIBS" "$cls" > "$OUT/test-$pass.log" 2>&1 \
    || { echo "自测失败: $cls（日志 $OUT/test-$pass.log）" >&2; exit 1; }
  pass=$((pass+1))
done < "$OUT/test-list.txt"
[ "$pass" -eq "$test_count" ] || { echo "自测计数不符: 执行 $pass / 清单 $test_count" >&2; exit 1; }
echo "==> JVM 自测全部通过：$pass 类"

find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" -d "$OUT/classes" @"$OUT/sources.txt"
find "$OUT/classes" -name '*.class' | sort > "$OUT/class-list.txt"
[ -s "$OUT/class-list.txt" ] || { echo "App 类清单为空" >&2; exit 1; }
grep -q 'com/taotao/wanxiang/MainActivity.class' "$OUT/class-list.txt" \
  || { echo "App 类清单缺 MainActivity" >&2; exit 1; }
mapfile -t CLASS_FILES < "$OUT/class-list.txt"
d8 --lib "$JAR" --min-api 26 --output "$OUT" "${CLASS_FILES[@]}" "$OUT"/deps/*.jar
echo "==> DEX 完成"
for cls in 'Lcom/taotao/wanxiang/MainActivity;' 'Lcom/taotao/wanxiang/util/AppContext;'; do
  found=0
  for dex in "$OUT"/classes*.dex; do
    if grep -aqF "$cls" "$dex"; then found=1; break; fi
  done
  [ "$found" -eq 1 ] || { echo "dex 内容断言失败: 缺 $cls" >&2; exit 1; }
done
echo "==> dex 内容断言通过"

cp "$OUT/base.apk" "$OUT/unsigned.apk"
dex_count=$(find "$OUT" -maxdepth 1 -name 'classes*.dex' | wc -l | tr -d ' ')
[ "$dex_count" -ge 1 ] || { echo "未生成 dex" >&2; exit 1; }
(cd "$OUT" && zip -q unsigned.apk classes*.dex)
echo "==> dex 数量: $dex_count"
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
apksigner sign --ks "$TAOTAO_STORE_FILE" --ks-pass env:TAOTAO_STORE_PASSWORD \
  --ks-key-alias "$TAOTAO_KEY_ALIAS" --key-pass env:TAOTAO_KEY_PASSWORD \
  --out "TaotaoWanxiang-v$VERSION.apk" "$OUT/aligned.apk"
apksigner verify "TaotaoWanxiang-v$VERSION.apk"
aapt2 dump badging "TaotaoWanxiang-v$VERSION.apk" | sed -n '1,3p'
echo "BUILD OK -> TaotaoWanxiang-v$VERSION.apk"
