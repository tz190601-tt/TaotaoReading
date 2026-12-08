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
    if ($transparent) {
        $g.Clear([System.Drawing.Color]::Transparent)
    }
    return @{ Bitmap = $bmp; Graphics = $g }
}

function Draw-Background($g, [bool]$round) {
    $bounds = [System.Drawing.RectangleF]::new(0, 0, $masterSize, $masterSize)
    $brush = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        $bounds,
        [System.Drawing.Color]::FromArgb(255, 18, 36, 62),
        [System.Drawing.Color]::FromArgb(255, 7, 17, 34),
        48)
    $brush.SetSigmaBellShape(0.52)
    if ($round) {
        $g.FillEllipse($brush, 18, 18, $masterSize - 36, $masterSize - 36)
    } else {
        $path = New-RoundedPath 18 18 ($masterSize - 36) ($masterSize - 36) 224
        $g.FillPath($brush, $path)
        $path.Dispose()
    }
    $brush.Dispose()
}

function Draw-GlassBrick($g, [bool]$foregroundOnly) {
    # The adaptive foreground keeps every visible edge inside the Android safe zone.
    if ($foregroundOnly) {
        $x = 182; $y = 182; $w = 660; $h = 660; $radius = 172
    } else {
        $x = 104; $y = 104; $w = 816; $h = 816; $radius = 216
    }

    $tile = New-RoundedPath $x $y $w $h $radius
    $bounds = [System.Drawing.RectangleF]::new($x, $y, $w, $h)
    $fill = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        $bounds,
        [System.Drawing.Color]::FromArgb(116, 222, 246, 255),
        [System.Drawing.Color]::FromArgb(30, 87, 157, 204),
        125)
    $g.FillPath($fill, $tile)
    $fill.Dispose()

    $glassPen = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(154, 238, 251, 255), 7)
    $glassPen.Alignment = [System.Drawing.Drawing2D.PenAlignment]::Inset
    $g.DrawPath($glassPen, $tile)
    $glassPen.Dispose()

    $highlight = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(128, 255, 255, 255), 5)
    $highlight.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $highlight.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawArc($highlight, $x + 46, $y + 34, $w - 260, $h - 260, 194, 88)
    $highlight.Dispose()

    # Sparse deterministic frost flecks give the tile texture without becoming noisy.
    $rng = [System.Random]::new(23031)
    $frost = [System.Drawing.SolidBrush]::new(
        [System.Drawing.Color]::FromArgb(24, 255, 255, 255))
    for ($i = 0; $i -lt 72; $i++) {
        $px = $x + 44 + $rng.NextDouble() * ($w - 88)
        $py = $y + 44 + $rng.NextDouble() * ($h - 88)
        $size = 1.5 + $rng.NextDouble() * 4
        $g.FillEllipse($frost, [float]$px, [float]$py, [float]$size, [float]$size)
    }
    $frost.Dispose()
    $tile.Dispose()
}

function Draw-PageMark($g, [bool]$foregroundOnly) {
    if ($foregroundOnly) {
        $graphicsState = $g.Save()
        $g.TranslateTransform(512, 512)
        $g.ScaleTransform(0.84, 0.84)
        $g.TranslateTransform(-512, -512)
    }

    $page = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $page.AddPolygon([System.Drawing.PointF[]]@(
        [System.Drawing.PointF]::new(300, 686),
        [System.Drawing.PointF]::new(300, 348),
        [System.Drawing.PointF]::new(576, 348),
        [System.Drawing.PointF]::new(740, 512),
        [System.Drawing.PointF]::new(740, 686)
    ))
    $page.CloseFigure()

    $shadow = [System.Drawing.SolidBrush]::new(
        [System.Drawing.Color]::FromArgb(48, 0, 8, 20))
    $shadowState = $g.Save()
    $g.TranslateTransform(0, 18)
    $g.FillPath($shadow, $page)
    $g.Restore($shadowState)
    $shadow.Dispose()

    $paperBounds = [System.Drawing.RectangleF]::new(300, 348, 440, 338)
    $paper = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        $paperBounds,
        [System.Drawing.Color]::FromArgb(248, 255, 253, 244),
        [System.Drawing.Color]::FromArgb(235, 218, 234, 230),
        55)
    $g.FillPath($paper, $page)
    $paper.Dispose()

    $fold = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $fold.AddPolygon([System.Drawing.PointF[]]@(
        [System.Drawing.PointF]::new(576, 348),
        [System.Drawing.PointF]::new(740, 512),
        [System.Drawing.PointF]::new(576, 512)
    ))
    $fold.CloseFigure()
    $foldBrush = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        [System.Drawing.RectangleF]::new(576, 348, 164, 164),
        [System.Drawing.Color]::FromArgb(255, 151, 239, 209),
        [System.Drawing.Color]::FromArgb(255, 78, 197, 190),
        45)
    $g.FillPath($foldBrush, $fold)
    $foldBrush.Dispose()

    $crease = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(148, 31, 91, 93), 7)
    $crease.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $crease.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawLine($crease, 576, 348, 576, 512)
    $g.DrawLine($crease, 576, 512, 740, 512)
    $crease.Dispose()

    $clipState = $g.Save()
    $g.SetClip($page)
    $wavePen = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(255, 61, 190, 166), 38)
    $wavePen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $wavePen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $wavePen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round

    $wave = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $wave.AddBezier(350, 608, 414, 550, 466, 608, 520, 608)
    $wave.AddBezier(520, 608, 574, 608, 614, 550, 682, 578)
    $g.DrawPath($wavePen, $wave)
    $wave.Dispose()

    $wavePen2 = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(195, 35, 132, 137), 22)
    $wavePen2.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $wavePen2.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $wave2 = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $wave2.AddBezier(354, 660, 420, 612, 468, 670, 526, 664)
    $wave2.AddBezier(526, 664, 584, 656, 620, 612, 690, 640)
    $g.DrawPath($wavePen2, $wave2)
    $wave2.Dispose()
    $wavePen2.Dispose()
    $wavePen.Dispose()
    $g.Restore($clipState)

    $pageOutline = [System.Drawing.Pen]::new(
        [System.Drawing.Color]::FromArgb(88, 255, 255, 255), 5)
    $pageOutline.Alignment = [System.Drawing.Drawing2D.PenAlignment]::Inset
    $g.DrawPath($pageOutline, $page)
    $pageOutline.Dispose()

    $fold.Dispose()
    $page.Dispose()
    if ($foregroundOnly) {
        $g.Restore($graphicsState)
    }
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
        if ($kind -ne "foreground") {
            Draw-Background $canvas.Graphics ($kind -eq "round")
        }
        Draw-GlassBrick $canvas.Graphics $transparent
        Draw-PageMark $canvas.Graphics $transparent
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
