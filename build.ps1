[CmdletBinding()]
param(
    [string]$SdkRoot = "",
    [switch]$SkipTests,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$projectRoot = $PSScriptRoot
Set-Location -LiteralPath $projectRoot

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
$iconPngs = @(Get-ChildItem -LiteralPath $resRoot -Recurse -File -Filter "ic_launcher*.png")
if ($iconPngs.Count -ne 15) {
    Fail "图标守卫失败：期望 15 个 ic_launcher PNG，实际 $($iconPngs.Count) 个"
}

$cacheDir = Join-Path $projectRoot ".build\cache"
New-Item -ItemType Directory -Force -Path $cacheDir | Out-Null
$dependencies = @(
    @{
        Name = "jsoup-1.18.3.jar"
        Url = "https://repo1.maven.org/maven2/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar"
        Sha256 = "5BE1CCD3228AE5FD6EED1BD6D827BAC2BC65B91C20E9957D16EA65F739F15302"
    },
    @{
        Name = "JsoupXpath-2.5.3.jar"
        Url = "https://repo1.maven.org/maven2/cn/wanghaomiao/JsoupXpath/2.5.3/JsoupXpath-2.5.3.jar"
        Sha256 = "1BCD0643910663A6EB0E506803011B9145B5192B8905B1522AB07D0702CE394A"
    },
    @{
        Name = "commons-lang3-3.12.0.jar"
        Url = "https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/3.12.0/commons-lang3-3.12.0.jar"
        Sha256 = "D919D904486C037F8D193412DA0C92E22A9FA24230B9D67A57855C5C31C7E94E"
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
        Name = "rhino-1.7.15.jar"
        Url = "https://repo1.maven.org/maven2/org/mozilla/rhino/1.7.15/rhino-1.7.15.jar"
        Sha256 = "2427FDCBC149CA0A25CCFBB7C71B01F39AD42708773A47816CD2342861766B63"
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
    # API 26–34 的兼容分支必须保留，已知 deprecation 不参与构建告警。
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
    if ($hasReleaseSigning) {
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
    } else {
        $signingDir = Join-Path $env:LOCALAPPDATA "TaotaoReading"
        New-Item -ItemType Directory -Force -Path $signingDir | Out-Null
        $keystore = Join-Path $signingDir "taotao-debug.keystore"
        if (-not (Test-Path -LiteralPath $keystore)) {
            & $keytool.Source -genkeypair -keystore $keystore -storepass android `
                -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 `
                -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
            if ($LASTEXITCODE -ne 0) {
                Fail "创建调试签名失败"
            }
        }
        & (Join-Path $buildTools.FullName "apksigner.bat") sign -ks $keystore `
            --ks-pass pass:android --key-pass pass:android --out $apk $alignedApk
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
