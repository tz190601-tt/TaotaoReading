[CmdletBinding()]
param(
    [string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$resRoot = Join-Path $ProjectRoot "app\src\main\res"
$masterSize = 1024
$densities = @(
    @{ Name = "mdpi"; Legacy = 48; Foreground = 108 },
    @{ Name = "hdpi"; Legacy = 72; Foreground = 162 },
    @{ Name = "xhdpi"; Legacy = 96; Foreground = 216 },
    @{ Name = "xxhdpi"; Legacy = 144; Foreground = 324 },
    @{ Name = "xxxhdpi"; Legacy = 192; Foreground = 432 }
)

function New-RoundedPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    return $path
}

function New-Canvas([bool]$transparent) {
    $bmp = [System.Drawing.Bitmap]::new(
        $masterSize, $masterSize,
        [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.Clear($(if ($transparent) {
        [System.Drawing.Color]::Transparent
    } else {
        [System.Drawing.Color]::FromArgb(255, 24, 139, 242)
    }))
    return @{ Bitmap = $bmp; Graphics = $g }
}

function Draw-Background($g, [bool]$round) {
    $bounds = [System.Drawing.RectangleF]::new(0, 0, $masterSize, $masterSize)
    $base = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        $bounds,
        [System.Drawing.Color]::FromArgb(255, 48, 178, 255),
        [System.Drawing.Color]::FromArgb(255, 20, 128, 238),
        90)

    $clip = $g.Save()
    if ($round) {
        $outline = [System.Drawing.Drawing2D.GraphicsPath]::new()
        $outline.AddEllipse(0, 0, $masterSize, $masterSize)
        $g.FillPath($base, $outline)
        $g.SetClip($outline)
    } else {
        $outline = New-RoundedPath 0 0 $masterSize $masterSize 224
        $g.FillPath($base, $outline)
        $g.SetClip($outline)
    }
    $base.Dispose()

    $g.Restore($clip)
    $outline.Dispose()
}

function Draw-BookMark($g, [bool]$foregroundOnly) {
    $state = $g.Save()
    $scale = if ($foregroundOnly) { 0.78 } else { 1 }
    $g.TranslateTransform(512, 512)
    $g.ScaleTransform($scale, $scale)
    $g.TranslateTransform(-512, -512)

    # A single open-book silhouette: broad white volume, a deep central fold,
    # and gently lifted page edges that echo the "涛" wave in the brand name.
    $book = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $book.StartFigure()
    $book.AddBezier(10, 690, 154, 620, 350, 604, 512, 808)
    $book.AddBezier(512, 808, 674, 604, 870, 620, 1014, 690)
    $book.AddLine(1014, 1050, 10, 1050)
    $book.CloseFigure()

    $paper = [System.Drawing.SolidBrush]::new(
        [System.Drawing.Color]::FromArgb(255, 255, 254, 250))
    $g.FillPath($paper, $book)
    $paper.Dispose()
    $book.Dispose()
    $g.Restore($state)
}

function Save-ScaledPng($master, [string]$path, [int]$size) {
    $dir = Split-Path -Parent $path
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $out = [System.Drawing.Bitmap]::new(
        $size, $size,
        [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($out)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.Clear([System.Drawing.Color]::Transparent)
    $g.DrawImage($master, [System.Drawing.Rectangle]::new(0, 0, $size, $size))
    $g.Dispose()
    $out.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $out.Dispose()
}

function New-Master([ValidateSet("square", "round", "foreground")][string]$kind) {
    $transparent = $kind -eq "foreground"
    $canvas = New-Canvas $transparent
    try {
        if (!$transparent) {
            Draw-Background $canvas.Graphics ($kind -eq "round")
        }
        Draw-BookMark $canvas.Graphics $transparent
        return $canvas.Bitmap
    } finally {
        $canvas.Graphics.Dispose()
    }
}

$square = New-Master "square"
$round = New-Master "round"
$foreground = New-Master "foreground"
try {
    foreach ($density in $densities) {
        $dir = Join-Path $resRoot ("mipmap-" + $density.Name)
        Save-ScaledPng $square (Join-Path $dir "ic_launcher.png") $density.Legacy
        Save-ScaledPng $round (Join-Path $dir "ic_launcher_round.png") $density.Legacy
        Save-ScaledPng $foreground (Join-Path $dir "ic_launcher_foreground.png") $density.Foreground
    }
} finally {
    $square.Dispose()
    $round.Dispose()
    $foreground.Dispose()
}

$pngCount = (Get-ChildItem $resRoot -Recurse -File -Filter "ic_launcher*.png").Count
if ($pngCount -ne 15) {
    throw "图标生成失败：期望 15 个 PNG，实际 $pngCount 个"
}
Write-Host "已生成 15 个位图图标资源" -ForegroundColor Green
