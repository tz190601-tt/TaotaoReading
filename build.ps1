[CmdletBinding()]
param(
    [string]$SdkRoot = "",
    [switch]$SkipTests,
    [switch]$SkipBuild,
    [switch]$DebugApk,
    [switch]$Offline
)

$ErrorActionPreference = "Stop"
$projectRoot = $PSScriptRoot

function Fail([string]$message) {
    throw "构建失败：$message"
}

function Write-Step([string]$message) {
    Write-Host "==> $message" -ForegroundColor Cyan
}

function Get-ProjectVersion([string]$file, [string]$attribute) {
    $text = Get-Content -LiteralPath $file -Raw
    $match = [regex]::Match($text, "$attribute\s*=?\s*[`"']?([0-9.]+)")
    if (-not $match.Success) {
        Fail "无法从 $file 读取 $attribute"
    }
    return $match.Groups[1].Value
}

function Read-PropertiesFile([string]$path) {
    $result = @{}
    if (-not (Test-Path -LiteralPath $path)) {
        return $result
    }
    foreach ($line in Get-Content -LiteralPath $path) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith("#") -or -not $trimmed.Contains("=")) {
            continue
        }
        $parts = $trimmed.Split("=", 2)
        $result[$parts[0].Trim()] = $parts[1].Trim()
    }
    return $result
}

function Write-ArgFile([string]$path, [string[]]$arguments) {
    $lines = foreach ($argument in $arguments) {
        '"' + $argument.Replace("\", "/").Replace('"', '\"') + '"'
    }
    [IO.File]::WriteAllLines($path, $lines, [Text.UTF8Encoding]::new($false))
}

function Write-D8ArgFile([string]$path, [string[]]$arguments) {
    $lines = foreach ($argument in $arguments) {
        $argument.Replace("\", "/")
    }
    [IO.File]::WriteAllLines($path, $lines, [Text.UTF8Encoding]::new($false))
}

function Reset-WorkDirectory([string]$path) {
    $buildRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot ".build"))
    $target = [IO.Path]::GetFullPath($path)
    if (-not $target.StartsWith($buildRoot + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase)) {
        Fail "拒绝清理项目目录之外的路径：$target"
    }
    if (Test-Path -LiteralPath $target) {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $target | Out-Null
}

if (-not $SdkRoot) {
    $candidates = @(
        $env:ANDROID_SDK_ROOT,
        $env:ANDROID_HOME,
        (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    ) | Where-Object { $_ }
    $SdkRoot = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $SdkRoot -or -not (Test-Path -LiteralPath $SdkRoot)) {
    Fail "找不到 Android SDK，请设置 ANDROID_SDK_ROOT 或传入 -SdkRoot"
}
$SdkRoot = (Resolve-Path -LiteralPath $SdkRoot).Path

$javac = Get-Command javac -ErrorAction SilentlyContinue
$java = Get-Command java -ErrorAction SilentlyContinue
$keytool = Get-Command keytool -ErrorAction SilentlyContinue
if (-not $javac -or -not $java -or -not $keytool) {
    Fail "Java 工具链不完整，需要 java、javac、keytool"
}

$expectedBuildTools = "35.0.0"
$buildTools = Get-Item -LiteralPath (Join-Path $SdkRoot "build-tools\$expectedBuildTools") `
    -ErrorAction SilentlyContinue
if (-not $buildTools) {
    $buildTools = Get-ChildItem -LiteralPath (Join-Path $SdkRoot "build-tools") -Directory |
        Sort-Object { [version]$_.Name } -Descending |
        Select-Object -First 1
}
if (-not $buildTools) {
    Fail "Android SDK 中没有 build-tools"
}

$compileSdkText = Get-Content -LiteralPath (Join-Path $projectRoot "app\build.gradle") -Raw
$compileSdkMatch = [regex]::Match($compileSdkText, "compileSdk\s*=?\s*(\d+)")
if (-not $compileSdkMatch.Success) {
    Fail "无法从 app/build.gradle 读取 compileSdk"
}
$applicationIdMatch = [regex]::Match($compileSdkText, 'applicationId\s*=?\s*["'']([^"'']+)["'']')
if (-not $applicationIdMatch.Success) {
    Fail "无法从 app/build.gradle 读取 applicationId"
}
$applicationId = $applicationIdMatch.Groups[1].Value
$minSdkMatch = [regex]::Match($compileSdkText, "minSdk\s*=?\s*(\d+)")
$targetSdkMatch = [regex]::Match($compileSdkText, "targetSdk\s*=?\s*(\d+)")
if (-not $minSdkMatch.Success -or -not $targetSdkMatch.Success) {
    Fail "无法从 app/build.gradle 读取 minSdk/targetSdk"
}
$minSdk = $minSdkMatch.Groups[1].Value
$targetSdk = $targetSdkMatch.Groups[1].Value
$compileSdk = $compileSdkMatch.Groups[1].Value
$platformDir = Join-Path $SdkRoot "platforms\android-$compileSdk"
if (-not (Test-Path -LiteralPath $platformDir)) {
    $platformDir = Get-ChildItem -LiteralPath (Join-Path $SdkRoot "platforms") -Directory |
        Where-Object { $_.Name -match "^android-\d+$" } |
        Sort-Object { [int]($_.Name -replace "^android-", "") } -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
$androidJar = Join-Path $platformDir "android.jar"
if (-not (Test-Path -LiteralPath $androidJar)) {
    Fail "找不到 android.jar"
}

$gradleVersionCode = Get-ProjectVersion (Join-Path $projectRoot "app\build.gradle") "versionCode"
$gradleVersionName = Get-ProjectVersion (Join-Path $projectRoot "app\build.gradle") "versionName"
$manifestVersionCode = Get-ProjectVersion (Join-Path $projectRoot "app\src\main\AndroidManifest.xml") "versionCode"
$manifestVersionName = Get-ProjectVersion (Join-Path $projectRoot "app\src\main\AndroidManifest.xml") "versionName"
if ($gradleVersionCode -ne $manifestVersionCode -or $gradleVersionName -ne $manifestVersionName) {
    Fail "Gradle 与 Manifest 版本不一致"
}

$resRoot = Join-Path $projectRoot "app\src\main\res"
if (Get-ChildItem -LiteralPath $resRoot -Recurse -File -Filter "ic_launcher_foreground.xml" |
        Select-Object -First 1) {
    Fail "图标守卫失败：存在矢量 ic_launcher_foreground.xml，定稿要求位图前景"
}
$requiredIcons = @("drawable-nodpi\ic_launcher_monochrome.png")
foreach ($folder in "mipmap", "mipmap-night") {
    $requiredIcons += "$folder\ic_launcher.xml", "$folder\ic_launcher_round.xml"
}
foreach ($density in "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi") {
    foreach ($variant in "_foreground", "_foreground_night") {
        $requiredIcons += "mipmap-$density\ic_launcher$variant.png"
    }
}
foreach ($icon in $requiredIcons) {
    $iconFile = Get-Item -LiteralPath (Join-Path $resRoot $icon) -ErrorAction SilentlyContinue
    if (-not $iconFile -or $iconFile.PSIsContainer -or $iconFile.Length -eq 0) {
        Fail "缺少图标或图标为空 $icon"
    }
}

$wrapper = Join-Path $projectRoot "gradlew.bat"
if (Test-Path -LiteralPath $wrapper -PathType Leaf) {
    if ($SkipTests -and $SkipBuild) {
        Write-Step "版本与图标检查通过，已跳过自测和构建"
        return
    }
    $variantName = if ($DebugApk) { "debug" } else { "release" }
    $tasks = @("--no-daemon", "--max-workers=2", "--console=plain")
    if ($Offline) { $tasks += "--offline" }
    if (-not $SkipTests) { $tasks += ":app:runJvmTests" }
    if (-not $SkipBuild) {
        $tasks += if ($DebugApk) { ":app:assembleDebug" } else { ":app:assembleRelease" }
    }
    $originalHome = $env:ANDROID_HOME
    $originalRoot = $env:ANDROID_SDK_ROOT
    $verifiedTests = $false
    Push-Location -LiteralPath $projectRoot
    try {
        $env:ANDROID_HOME = $SdkRoot
        $env:ANDROID_SDK_ROOT = $SdkRoot
        & $wrapper @tasks | ForEach-Object {
            if ($_ -match '^JVM self-tests: (\d+)/(\d+) passed\b') {
                $verifiedTests = [int]$Matches[1] -gt 0 -and $Matches[1] -eq $Matches[2]
            }
            Write-Host $_
        }
        if ($LASTEXITCODE -ne 0) { Fail "Gradle 任务失败，退出码 $LASTEXITCODE" }
        if (-not $SkipTests -and -not $verifiedTests) { Fail "未确认 JVM 自测实际执行并全部通过" }
        if ($SkipBuild) { return }

        $relativeApk = "app\build\outputs\apk\$variantName\app-$variantName.apk"
        $builtApk = Join-Path $projectRoot $relativeApk
        if (-not (Test-Path -LiteralPath $builtApk -PathType Leaf)) { Fail "未生成 $builtApk" }
        & (Join-Path $buildTools.FullName "apksigner.bat") verify $builtApk
        if ($LASTEXITCODE -ne 0) { Fail "APK 签名校验失败" }
        $badging = & (Join-Path $buildTools.FullName "aapt.exe") dump badging $relativeApk
        if ($LASTEXITCODE -ne 0) { Fail "APK 元数据校验失败" }
        $packageLine = $badging | Where-Object { $_ -like "package:*" } | Select-Object -First 1
        if (-not $packageLine -or -not $packageLine.Contains("name='$applicationId'") -or
                -not $packageLine.Contains("versionCode='$gradleVersionCode'") -or
                -not $packageLine.Contains("versionName='$gradleVersionName'")) {
            Fail "APK 包名或版本与工程配置不一致"
        }
        Write-Host $packageLine -ForegroundColor Green
        if (-not $DebugApk) {
            $targetApk = Join-Path $projectRoot "TaotaoReading.apk"
            Copy-Item -LiteralPath $builtApk -Destination $targetApk -Force
            $builtApk = $targetApk
        }
        Write-Step "构建成功 $builtApk"
    } finally {
        $env:ANDROID_HOME = $originalHome
        $env:ANDROID_SDK_ROOT = $originalRoot
        Pop-Location
    }
    return
}

if ($DebugApk -or $Offline -or $compileSdkText -match "androidx\.media3:") {
    Fail "当前构建需要仓库内的 gradlew.bat，请恢复 Gradle Wrapper"
}

Set-Location -LiteralPath $projectRoot
$cacheDir = Join-Path $projectRoot ".build\cache"
New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null
$dependencies = @(
    @{
        Name = "jsoup-1.24.1.jar"
        Url = "https://repo1.maven.org/maven2/org/jsoup/jsoup/1.24.1/jsoup-1.24.1.jar"
        Sha256 = "FABBB4AAF7FB5340AED0613826ECD110427999D765D8E0367CEDDE2950D7097C"
    },
    @{
        Name = "JsoupXpath-2.5.3.jar"
        Url = "https://repo1.maven.org/maven2/cn/wanghaomiao/JsoupXpath/2.5.3/JsoupXpath-2.5.3.jar"
        Sha256 = "1BCD0643910663A6EB0E506803011B9145B5192B8905B1522AB07D0702CE394A"
    },
    @{
        Name = "commons-lang3-3.18.0.jar"
        Url = "https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.18.0/commons-lang3-3.18.0.jar"
        Sha256 = "4EEEAE8D20C078ABB64B015EC158ADD383AC581571CDDC45C68F0C9AE0230720"
    },
    @{
        Name = "antlr4-runtime-4.7.2.jar"
        Url = "https://repo1.maven.org/maven2/org/antlr/antlr4-runtime/4.7.2/antlr4-runtime-4.7.2.jar"
        Sha256 = "4C518B87D4BDFF8B44CD8CBC1AF816E944B62A3FE5B80B781501CF1F4759BBC4"
    },
    @{
        Name = "slf4j-api-1.7.36.jar"
        Url = "https://repo1.maven.org/maven2/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar"
        Sha256 = "D3EF575E3E4979678DC01BF1DCCE51021493B4D11FB7F1BE8AD982877C16A1C0"
    },
    @{
        Name = "slf4j-nop-1.7.36.jar"
        Url = "https://repo1.maven.org/maven2/org/slf4j/slf4j-nop/1.7.36/slf4j-nop-1.7.36.jar"
        Sha256 = "C214958B07816CB4412B30C7BDBD4308FFDC6BA2A83767B8F3A9229CBD9274D6"
    },
    @{
        Name = "rhino-1.7.15.1.jar"
        Url = "https://repo1.maven.org/maven2/org/mozilla/rhino/1.7.15.1/rhino-1.7.15.1.jar"
        Sha256 = "F3520A0E2E22D550F1216A456BE233EB5385BF08E3219407DECE7A16369EB38F"
    }
)

$libraryPaths = @()
foreach ($dependency in $dependencies) {
    $path = Join-Path $cacheDir $dependency.Name
    $valid = $false
    if (Test-Path -LiteralPath $path) {
        $valid = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -eq $dependency.Sha256
    }
    if (-not $valid) {
        Write-Step "下载 $($dependency.Name)"
        Invoke-WebRequest -UseBasicParsing -Uri $dependency.Url -OutFile $path
        $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
        if ($actual -ne $dependency.Sha256) {
            Remove-Item -LiteralPath $path -Force
            Fail "$($dependency.Name) SHA-256 校验失败"
        }
    }
    $libraryPaths += $path
}
$classPath = (@($androidJar) + $libraryPaths) -join ";"

$work = Join-Path $projectRoot ".build\work"
Reset-WorkDirectory $work

Write-Host "构建器：$($buildTools.Name)；android.jar：$platformDir" -ForegroundColor DarkGray
Write-Host "版本：$gradleVersionName ($gradleVersionCode)" -ForegroundColor DarkGray

Write-Step "编译 Android 资源"
$genDir = Join-Path $work "gen"
New-Item -ItemType Directory -Force -Path $genDir | Out-Null
$resZip = Join-Path $work "res.zip"
$resZipRelative = [IO.Path]::GetRelativePath($projectRoot, $resZip)
& (Join-Path $buildTools.FullName "aapt2.exe") compile --dir `
    "app\src\main\res" -o $resZipRelative
if ($LASTEXITCODE -ne 0) {
    Fail "资源编译失败"
}
$baseApk = Join-Path $work "base.apk"
$baseApkRelative = [IO.Path]::GetRelativePath($projectRoot, $baseApk)
$genDirRelative = [IO.Path]::GetRelativePath($projectRoot, $genDir)
$manualManifest = Join-Path $work "AndroidManifest.xml"
$manifestText = Get-Content -LiteralPath (Join-Path $projectRoot "app\src\main\AndroidManifest.xml") -Raw
$manifestText = $manifestText -replace '\s+package="[^"]*"', ""
$manifestText = $manifestText -replace '(<manifest\b)', ('$1 package="' + $applicationId + '"')
[IO.File]::WriteAllText($manualManifest, $manifestText, [Text.UTF8Encoding]::new($false))
$manualManifestRelative = [IO.Path]::GetRelativePath($projectRoot, $manualManifest)
& (Join-Path $buildTools.FullName "aapt2.exe") link -o $baseApkRelative -I $androidJar `
    --manifest $manualManifestRelative `
    -A "app/src/main/assets" `
    --min-sdk-version $minSdk --target-sdk-version $targetSdk `
    --java $genDirRelative $resZipRelative
if ($LASTEXITCODE -ne 0) {
    Fail "资源链接失败"
}

if (-not $SkipTests) {
    Write-Step "编译并运行 JVM 自测"
    $testClasses = Join-Path $work "test-classes"
    New-Item -ItemType Directory -Force -Path $testClasses | Out-Null
    $testRoot = Join-Path $projectRoot "app\src\test\java"
    $testSources = @(Get-ChildItem -LiteralPath $testRoot -Recurse -Filter "*Test.java" |
        ForEach-Object FullName)
    if ($testSources.Count -eq 0) {
        Fail "没有找到测试源文件"
    }
    $mainSources = @(Get-ChildItem -LiteralPath (Join-Path $projectRoot "app\src\main\java") `
        -Recurse -Filter "*.java" | ForEach-Object FullName)
    $generatedSources = @(Get-ChildItem -LiteralPath $genDir -Recurse -Filter "*.java" |
        ForEach-Object FullName)
    $stubRoot = Join-Path $projectRoot "teststubs"
    $stubSources = @()
    if (Test-Path -LiteralPath $stubRoot) {
        $stubSources = @(Get-ChildItem -LiteralPath $stubRoot -Recurse -Filter "*.java" |
            ForEach-Object FullName)
    }
    $testSourceArgs = Join-Path $work "javac-test-sources.txt"
    $allTestCompileInputs = @($mainSources) + $testSources + $generatedSources + $stubSources
    $relativeTestInputs = $allTestCompileInputs |
        ForEach-Object { [IO.Path]::GetRelativePath($projectRoot, $_) }
    Write-ArgFile $testSourceArgs $relativeTestInputs

    & $javac.Source -encoding UTF-8 -source 17 -target 17 -Xlint:all,-deprecation `
        -cp $classPath -d $testClasses "@$testSourceArgs"
    if ($LASTEXITCODE -ne 0) {
        Fail "JVM 自测编译失败"
    }

    $javaClassPath = (@($testClasses) + $classPath) -join ";"
    $testDataDir = Join-Path $projectRoot "testdata"
    $testClassesToRun = foreach ($file in $testSources) {
        $relative = $file.Substring($testRoot.Length + 1)
        $relative.Substring(0, $relative.Length - 5).Replace("\", ".")
    }
    foreach ($testClass in $testClassesToRun) {
        Write-Host "  $testClass" -ForegroundColor DarkGray
        & $java.Source "-Dfile.encoding=UTF-8" "-Dtestdata.dir=$testDataDir" `
            -cp $javaClassPath $testClass
        if ($LASTEXITCODE -ne 0) {
            Fail "$testClass 未通过"
        }
    }
    Write-Host "JVM 自测全部通过：$($testClassesToRun.Count) 类" -ForegroundColor Green
}

if (-not $SkipBuild) {
    $classesDir = Join-Path $work "classes"
    New-Item -ItemType Directory -Force -Path $classesDir | Out-Null

    Write-Step "编译 Java 源码"
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $projectRoot "app\src\main\java") `
        -Recurse -Filter "*.java" | Where-Object { $_.Name -notmatch "Test\.java$" } |
        ForEach-Object FullName)
    $sources += Get-ChildItem -LiteralPath $genDir -Recurse -Filter "*.java" |
        ForEach-Object FullName
    $sourceArgs = Join-Path $work "javac-sources.txt"
    $relativeSources = $sources |
        ForEach-Object { [IO.Path]::GetRelativePath($projectRoot, $_) }
    Write-ArgFile $sourceArgs $relativeSources
    & $javac.Source -encoding UTF-8 -source 17 -target 17 -Xlint:all,-deprecation `
        -cp $classPath -d $classesDir "@$sourceArgs"
    if ($LASTEXITCODE -ne 0) {
        Fail "Java 编译失败"
    }

    Write-Step "转换为 DEX"
    $dexDir = Join-Path $work "dex"
    New-Item -ItemType Directory -Force -Path $dexDir | Out-Null
    $dexInputs = @(Get-ChildItem -LiteralPath $classesDir -Recurse -Filter "*.class" |
        ForEach-Object FullName)
    $dexInputsRelative = $dexInputs |
        ForEach-Object { [IO.Path]::GetRelativePath($projectRoot, $_) }
    $dexDirRelative = [IO.Path]::GetRelativePath($projectRoot, $dexDir)
    $dexArgs = @("--lib", $androidJar, "--min-api", "26", "--output", $dexDirRelative) +
        $dexInputsRelative + $libraryPaths
    $dexArgsFile = Join-Path $work "d8-args.txt"
    Write-D8ArgFile $dexArgsFile $dexArgs
    & $java.Source -Xmx1g -cp (Join-Path $buildTools.FullName "lib\d8.jar") `
        com.android.tools.r8.D8 "@$dexArgsFile"
    if ($LASTEXITCODE -ne 0) {
        Fail "DEX 转换失败"
    }

    Write-Step "封装并签名 APK"
    $unsignedApk = Join-Path $work "unsigned.apk"
    Copy-Item -LiteralPath $baseApk -Destination $unsignedApk
    $archive = [IO.Compression.ZipFile]::Open($unsignedApk, [IO.Compression.ZipArchiveMode]::Update)
    try {
        $oldEntry = $archive.GetEntry("classes.dex")
        if ($oldEntry) {
            $oldEntry.Delete()
        }
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $archive,
            (Join-Path $dexDir "classes.dex"),
            "classes.dex",
            [IO.Compression.CompressionLevel]::NoCompression
        ) | Out-Null
    } finally {
        $archive.Dispose()
    }

    $alignedApk = Join-Path $work "aligned.apk"
    & (Join-Path $buildTools.FullName "zipalign.exe") -f 4 $unsignedApk $alignedApk
    if ($LASTEXITCODE -ne 0) {
        Fail "APK 对齐失败"
    }

    $localProperties = Read-PropertiesFile (Join-Path $projectRoot "local.properties")
    $releaseStore = $localProperties["taotao.storeFile"]
    $releaseStorePassword = $localProperties["taotao.storePassword"]
    $releaseKeyAlias = $localProperties["taotao.keyAlias"]
    $releaseKeyPassword = $localProperties["taotao.keyPassword"]
    $hasReleaseSigning = $releaseStore -and $releaseStorePassword `
        -and $releaseKeyAlias -and $releaseKeyPassword
    $apk = Join-Path $projectRoot "TaotaoReading.apk"
    if (-not $hasReleaseSigning) {
        Fail "缺少发布签名配置（local.properties 需完整 taotao.storeFile/storePassword/keyAlias/keyPassword）；禁止退回 Debug 身份"
    }
    if (-not (Test-Path -LiteralPath $releaseStore)) {
        Fail "发布密钥不存在：$releaseStore"
    }
    $env:TAOTAO_STORE_PASSWORD = $releaseStorePassword
    $env:TAOTAO_KEY_PASSWORD = $releaseKeyPassword
    try {
        & (Join-Path $buildTools.FullName "apksigner.bat") sign -ks $releaseStore `
            --ks-pass env:TAOTAO_STORE_PASSWORD --ks-key-alias $releaseKeyAlias `
            --key-pass env:TAOTAO_KEY_PASSWORD --out $apk $alignedApk
    } finally {
        Remove-Item Env:TAOTAO_STORE_PASSWORD -ErrorAction SilentlyContinue
        Remove-Item Env:TAOTAO_KEY_PASSWORD -ErrorAction SilentlyContinue
    }
    if ($LASTEXITCODE -ne 0) {
        Fail "APK 签名失败"
    }
    & (Join-Path $buildTools.FullName "apksigner.bat") verify $apk
    if ($LASTEXITCODE -ne 0) {
        Fail "APK 签名校验失败"
    }

    $badging = & (Join-Path $buildTools.FullName "aapt.exe") dump badging "TaotaoReading.apk"
    if ($LASTEXITCODE -ne 0) {
        Fail "APK 元数据校验失败"
    }
    $packageLine = $badging | Where-Object { $_ -like "package:*" } | Select-Object -First 1
    Write-Host $packageLine -ForegroundColor Green
    Write-Step "构建成功：$apk"
}
