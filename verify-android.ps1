[CmdletBinding()]
param(
    [string]$SdkRoot = "$env:LOCALAPPDATA\Android\Sdk",
    [switch]$Offline,
    [switch]$ReleaseLint
)

$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath($PSScriptRoot)
$scratch = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
if ($scratch -match '[^\x00-\x7F]') { throw 'Use an ASCII TEMP directory.' }
$work = Join-Path $scratch ("TaotaoVerify-" + [Guid]::NewGuid().ToString('N'))
$aliasPath = Join-Path $work 'project'
$tools = Join-Path $work 'sdk'
$properties = Join-Path $root 'local.properties'
$stream = $null
$length = $null
$linked = $false
$oldHome = $env:ANDROID_HOME
$oldRoot = $env:ANDROID_SDK_ROOT
$module = [IO.File]::ReadAllText((Join-Path $root 'app\build.gradle'))
$platform = [regex]::Match($module, 'compileSdk\s*=\s*(\d+)').Groups[1].Value
if (!$platform) { throw 'Missing compileSdk' }
$packages = @("platforms\android-$platform", "build-tools\$platform.0.0", 'platform-tools')
foreach ($pkg in $packages) {
    if (!(Test-Path -LiteralPath (Join-Path $SdkRoot "$pkg\source.properties"))) {
        throw "SDK package missing: $pkg"
    }
}
New-Item -ItemType Directory -Path $work | Out-Null
try {
    foreach ($pkg in $packages) {
        $srcDir = Join-Path $SdkRoot $pkg
        $dstDir = Join-Path $tools $pkg
        [IO.Directory]::CreateDirectory($dstDir) | Out-Null
        & robocopy.exe $srcDir $dstDir /E /XJ /R:1 /W:1 /NFL /NDL /NJH /NJS /NP /XF package.xml | Out-Null
        if ($LASTEXITCODE -ge 8) { throw "SDK copy failed: $pkg" }
    }
    New-Item -ItemType Junction -Path $aliasPath -Target $root | Out-Null
    $linked = $true
    $env:ANDROID_HOME = $tools
    $env:ANDROID_SDK_ROOT = $tools
    if (Test-Path -LiteralPath $properties) {
        $stream = [IO.File]::Open($properties, 'Open', 'ReadWrite', 'Read')
        $length = $stream.Length
        $stream.Position = $length
        $line = [Text.Encoding]::ASCII.GetBytes(("`n" + 'sdk.dir=' + $tools.Replace('\','/').Replace(':','\:') + "`n"))
        $stream.Write($line, 0, $line.Length)
        $stream.Flush($true)
    }
    $init = Join-Path $work 'verify.gradle'
    'allprojects { tasks.withType(JavaCompile).configureEach { options.compilerArgs.addAll(["-Xlint:deprecation", "-Werror"]) } }' |
        Set-Content -LiteralPath $init -Encoding ascii
    $flags = @('-p', $aliasPath, '-I', $init, '--max-workers=2', '--console=plain',
        '--warning-mode=fail', '--no-configuration-cache', '-Pandroid.overridePathCheck=false')
    if ($Offline) { $flags += '--offline' }
    $tasks = @(':app:runJvmTests', ':app:assembleDebug', ':app:lintDebug')
    if ($ReleaseLint) { $tasks += ':app:lintRelease' }
    & (Join-Path $aliasPath 'gradlew.bat') @flags @tasks
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed ($LASTEXITCODE)" }
} finally {
    $env:ANDROID_HOME = $oldHome
    $env:ANDROID_SDK_ROOT = $oldRoot
    if ($null -ne $stream) {
        try {
            if ($null -ne $length) { $stream.SetLength($length) }
            $stream.Flush($true)
        } finally {
            $stream.Dispose()
        }
    }
    if ($linked) {
        $link = Get-Item -LiteralPath $aliasPath
        if ($link.LinkType -ne 'Junction' -or $link.Target -ne $root) { throw 'Unexpected alias target' }
        [IO.Directory]::Delete($aliasPath, $false)
    }
    $resolved = (Resolve-Path -LiteralPath $work).Path
    if ($resolved -ne $work -or [IO.Path]::GetDirectoryName($resolved) -ne $scratch.TrimEnd('\') -or
            [IO.Path]::GetFileName($resolved) -notmatch '^TaotaoVerify-[a-f0-9]{32}$' -or
            (Test-Path -LiteralPath $aliasPath)) { throw 'Unexpected working directory' }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
