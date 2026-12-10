#!/usr/bin/env bash
# 涛涛阅读 v2.3.19 - 本 VM 手动构建脚本（build.ps1 的 POSIX 等价实现）
# 背景：本 VM 里 Gradle 守护进程无法工作、且无 pwsh，故按 build.ps1 的同一语义
# 用 SDK 工具链复刻：依赖 SHA-256 校验 -> JVM 自测前置（失败即中止）-> 资源/编译/
# DEX/对齐/签名 -> badging 核对。依赖 jar 取自 v1.0.5 项目 app/libs（哈希已与
# build.ps1 固定值逐一核对一致）+ 按固定哈希下载的 slf4j-nop。
# 与 build.ps1 的差异：签名用 ~/tools/taotao-debug.keystore（与历史版本同证书，
# 保证可覆盖安装；build.ps1 在 Windows 上会另行生成 %LOCALAPPDATA% 下的 keystore，
# 证书不同，不可混用覆盖安装）。
# 用法: ./build-manual-v2319.sh  -> 产出 TaotaoReading-v2.3.19.apk
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="$HOME/tools/jdk"
export ANDROID_HOME="$HOME/tools/android-sdk"
BT="$ANDROID_HOME/build-tools/35.0.0"
JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$JAVA_HOME/bin:$BT:$ANDROID_HOME/platform-tools:$PATH"

OLD_LIBS="$HOME/workspace/android-projects/TaotaoReading/app/libs"

# 图标守卫（定稿决策，见 docs/DECISIONS.md）：图标为位图版，res 下出现
# 矢量 ic_launcher_foreground.xml 或图标 PNG 不齐 15 个时构建直接失败。
if find app/src/main/res -name 'ic_launcher_foreground.xml' | grep -q .; then
  echo "图标守卫失败: res 下存在矢量 ic_launcher_foreground.xml（定稿图标为位图版）" >&2; exit 1
fi
png_count=$(find app/src/main/res -path '*mipmap*' -name 'ic_launcher*.png' | wc -l)
[ "$png_count" -eq 15 ] || { echo "图标守卫失败: 图标 PNG 数量 $png_count != 15" >&2; exit 1; }
echo "==> 图标守卫通过（位图版，15 个 PNG，无矢量前景）"

OUT=build/manual-v2319
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/test-classes" "$OUT/deps"

# 0) 依赖就位 + SHA-256 校验（值与 build.ps1 固定表一致）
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

# 1) 编译资源 + 链接 + 生成 R 类
# v1.5.1 的 Manifest 按 AGP 约定去掉了 package 属性与 uses-sdk 元素（由
# build.gradle 提供）；手动管线等价处理：临时副本注入 package，link 时传 sdk 版本。
aapt2 compile --dir app/src/main/res -o "$OUT/res.zip"
sed 's|<manifest |<manifest package="com.taotao.reading" |' \
  app/src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
aapt2 link -o "$OUT/base.apk" -I "$JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --java "$OUT/gen" "$OUT/res.zip"
echo "==> 资源链接完成"

# 2) JVM 自测前置（与 build.ps1 同口径：主源码+test 源集+功能桩一起编译，逐类运行）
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

# 3) 编译主源码（v1.5.1 主源集已无测试类）并转 DEX（依赖 jar 一并打入）
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$JAR:$LIBS" -d "$OUT/classes" @"$OUT/sources.txt"
d8 --lib "$JAR" --min-api 26 --output "$OUT" \
  $(find "$OUT/classes" -name '*.class') "$OUT"/deps/*.jar
echo "==> DEX 完成"

# 4) 合并 dex、zipalign、签名（历史同一 keystore，保证覆盖安装）
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q unsigned.apk classes.dex)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="$HOME/tools/taotao-debug.keystore"
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out TaotaoReading-v2.3.19.apk "$OUT/aligned.apk"
apksigner verify TaotaoReading-v2.3.19.apk
aapt2 dump badging TaotaoReading-v2.3.19.apk | head -3
echo "BUILD OK -> TaotaoReading-v2.3.19.apk"
