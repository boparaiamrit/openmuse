# Generates OpenMuse's machined Obsidian & Solar-Amber "Muse Core" launcher icons
# (adaptive foreground + legacy round + 1024px master + notification icon). Zero purple.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root 'android\res'
$assets = Join-Path $root 'docs\assets'
New-Item -ItemType Directory -Force $assets | Out-Null

function New-Color([int]$a, [int]$r, [int]$g, [int]$b) {
    return [System.Drawing.Color]::FromArgb($a, $r, $g, $b)
}

function Draw-MuseCore([System.Drawing.Graphics]$g, [float]$size, [float]$coreScale, [bool]$withBg, [bool]$roundClip) {
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality

    if ($roundClip) {
        $clip = New-Object System.Drawing.Drawing2D.GraphicsPath
        $clip.AddEllipse(0, 0, $size, $size)
        $g.SetClip($clip)
    }

    if ($withBg) {
        $bgRect = New-Object System.Drawing.RectangleF 0, 0, $size, $size
        $bgBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
            $bgRect, (New-Color 255 17 20 27), (New-Color 255 8 9 12), 65.0)
        $g.FillRectangle($bgBrush, $bgRect)
        $bgBrush.Dispose()

        # Subtle machined double-bezel outer ambient ring (zero 8-bit gradient banding)
        $ambRad = $size * 0.435
        $ambPen = New-Object System.Drawing.Pen((New-Color 36 245 158 11), [Math]::Max(1.0, $size * 0.004))
        $g.DrawEllipse($ambPen, ($size / 2 - $ambRad), ($size / 2 - $ambRad), ($ambRad * 2), ($ambRad * 2))
        $ambPen.Dispose()
    }

    $cx = $size / 2.0
    $cy = $size / 2.0
    $rOuter = ($size / 2.0) * $coreScale

    # 1. Outer machined titanium-obsidian housing disc
    $outerRect = New-Object System.Drawing.RectangleF ($cx - $rOuter), ($cy - $rOuter), ($rOuter * 2), ($rOuter * 2)
    $shellBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $outerRect, (New-Color 255 38 44 58), (New-Color 255 12 14 19), 58.0)
    $g.FillEllipse($shellBrush, $outerRect)
    $shellBrush.Dispose()

    $rimPen = New-Object System.Drawing.Pen((New-Color 95 255 255 255), [Math]::Max(1.0, $rOuter * 0.036))
    $g.DrawEllipse($rimPen, $outerRect)
    $rimPen.Dispose()

    # Cardinal machined tick marks
    $tickPen = New-Object System.Drawing.Pen((New-Color 140 148 163 184), [Math]::Max(1.0, $rOuter * 0.034))
    $tickPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $tickPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $tIn = $rOuter * 0.87; $tOut = $rOuter * 0.94
    $g.DrawLine($tickPen, $cx, ($cy - $tOut), $cx, ($cy - $tIn))
    $g.DrawLine($tickPen, $cx, ($cy + $tIn), $cx, ($cy + $tOut))
    $g.DrawLine($tickPen, ($cx - $tOut), $cy, ($cx - $tIn), $cy)
    $g.DrawLine($tickPen, ($cx + $tIn), $cy, ($cx + $tOut), $cy)
    $tickPen.Dispose()

    # 2. Solar-amber segmented telemetry ring
    $rDial = $rOuter * 0.81
    $dialRect = New-Object System.Drawing.RectangleF ($cx - $rDial), ($cy - $rDial), ($rDial * 2), ($rDial * 2)
    $dialBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $dialRect, (New-Color 255 253 230 138), (New-Color 255 245 158 11), 45.0)
    $dialPen = New-Object System.Drawing.Pen($dialBrush, [Math]::Max(1.4, $rOuter * 0.056))
    $dialPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $dialPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawArc($dialPen, $dialRect, -135, 95)
    $g.DrawArc($dialPen, $dialRect, -18, 68)
    $g.DrawArc($dialPen, $dialRect, 74, 108)
    $dialPen.Dispose(); $dialBrush.Dispose()

    # 3. Recessed optical dark-glass dome
    $rLens = $rOuter * 0.70
    $lensRect = New-Object System.Drawing.RectangleF ($cx - $rLens), ($cy - $rLens), ($rLens * 2), ($rLens * 2)
    $lensBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $lensRect, (New-Color 255 21 25 35), (New-Color 255 7 9 13), 75.0)
    $g.FillEllipse($lensBrush, $lensRect)
    $lensBrush.Dispose()

    $lensBorder = New-Object System.Drawing.Pen((New-Color 36 255 255 255), [Math]::Max(1.0, $rOuter * 0.025))
    $g.DrawEllipse($lensBorder, $lensRect)
    $lensBorder.Dispose()

    # Top-left optical lens specular crescent arc (crisp, zero banding)
    $rSpec = $rLens * 0.84
    $specRect = New-Object System.Drawing.RectangleF ($cx - $rSpec), ($cy - $rSpec), ($rSpec * 2), ($rSpec * 2)
    $specPen = New-Object System.Drawing.Pen((New-Color 48 255 255 255), [Math]::Max(1.2, $rOuter * 0.042))
    $specPen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $specPen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $g.DrawArc($specPen, $specRect, -152, 74)
    $specPen.Dispose()

    # 4. Dual warm-gold LED visor capsules (OpenMuse signature eyes)
    $ew = $rOuter * 0.195
    $eh = $rOuter * 0.36
    $gap = $rOuter * 0.255
    $ey = $cy - $eh * 0.50

    foreach ($side in @(-1.0, 1.0)) {
        $ex = $cx + ($side * $gap) - ($ew / 2.0)
        # Soft phosphor halo
        $haloPath = New-Object System.Drawing.Drawing2D.GraphicsPath
        $pad = $ew * 0.65
        $haloPath.AddEllipse(($ex - $pad), ($ey - $pad), ($ew + $pad * 2), ($eh + $pad * 2))
        $hgb = New-Object System.Drawing.Drawing2D.PathGradientBrush($haloPath)
        $hgb.CenterColor = New-Color 95 245 158 11
        $hgb.SurroundColors = @((New-Color 0 245 158 11))
        $g.FillPath($hgb, $haloPath)
        $hgb.Dispose(); $haloPath.Dispose()

        # Rounded capsule eye
        $cap = New-Object System.Drawing.Drawing2D.GraphicsPath
        $d = $ew
        $cap.AddArc($ex, $ey, $d, $d, 180, 180)
        $cap.AddArc($ex, ($ey + $eh - $d), $d, $d, 0, 180)
        $cap.CloseFigure()
        $eyeRect = New-Object System.Drawing.RectangleF $ex, $ey, $ew, $eh
        $eyeBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
            $eyeRect, (New-Color 255 254 243 199), (New-Color 255 245 158 11), 90.0)
        $g.FillPath($eyeBrush, $cap)
        $eyeBrush.Dispose(); $cap.Dispose()
    }
}

function Render-Icon([int]$targetSize, [float]$coreScale, [bool]$withBg, [bool]$roundClip, [string]$outPath) {
    # 2x supersampling for crisp anti-aliased edges at every Android density
    $ss = [Math]::Min(2048, $targetSize * 2)
    $hi = New-Object System.Drawing.Bitmap $ss, $ss, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $gh = [System.Drawing.Graphics]::FromImage($hi)
    Draw-MuseCore $gh $ss $coreScale $withBg $roundClip
    $gh.Dispose()

    $bmp = New-Object System.Drawing.Bitmap $targetSize, $targetSize, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.DrawImage($hi, 0, 0, $targetSize, $targetSize)
    $g.Dispose(); $hi.Dispose()

    New-Item -ItemType Directory -Force (Split-Path $outPath) | Out-Null
    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

# Master 1024x1024 icon asset for docs & store previews
Render-Icon 1024 0.78 $true $false (Join-Path $assets 'icon-source.png')
if (Test-Path (Join-Path $assets 'icon-source.jpg')) { Remove-Item -Force (Join-Path $assets 'icon-source.jpg') }

$dens = @{ 'mdpi' = 1; 'hdpi' = 1.5; 'xhdpi' = 2; 'xxhdpi' = 3; 'xxxhdpi' = 4 }
foreach ($d in $dens.Keys) {
    $s = $dens[$d]
    # Legacy round launcher icon (also used inside floating Bubble)
    Render-Icon ([int](48 * $s)) 0.86 $true $true "$res\mipmap-$d\ic_launcher.png"
    # Adaptive launcher foreground (108dp canvas; 66dp safe zone -> coreScale 0.56 keeps 100% inside mask)
    Render-Icon ([int](108 * $s)) 0.56 $false $false "$res\mipmap-$d\ic_launcher_fg.png"

    # Notification monochrome icon: geometric Muse Core ring + dual visor bars in crisp white
    $n = [int](24 * $s)
    $bmp = New-Object System.Drawing.Bitmap $n, $n, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
    $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::White, [Math]::Max(1.6, $n * 0.10))
    $pad = $n * 0.12
    $g.DrawEllipse($pen, $pad, $pad, ($n - $pad * 2), ($n - $pad * 2))
    $pen.Dispose()
    $ew = [Math]::Max(1.6, $n * 0.11); $eh = $n * 0.25; $ey = ($n - $eh) / 2.0
    $g.FillRectangle([System.Drawing.Brushes]::White, ($n * 0.36 - $ew / 2), $ey, $ew, $eh)
    $g.FillRectangle([System.Drawing.Brushes]::White, ($n * 0.64 - $ew / 2), $ey, $ew, $eh)
    $g.Dispose()
    New-Item -ItemType Directory -Force "$res\drawable-$d" | Out-Null
    $bmp.Save("$res\drawable-$d\ic_stat.png", [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

New-Item -ItemType Directory -Force "$res\mipmap-anydpi-v26" | Out-Null
[IO.File]::WriteAllText("$res\mipmap-anydpi-v26\ic_launcher.xml", "<?xml version=`"1.0`" encoding=`"utf-8`"?>`n<adaptive-icon xmlns:android=`"http://schemas.android.com/apk/res/android`">`n    <background android:drawable=`"@color/bg`" />`n    <foreground android:drawable=`"@mipmap/ic_launcher_fg`" />`n</adaptive-icon>`n")
Write-Host 'Muse Core launcher & notification icons generated.'
