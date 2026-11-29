# Regenerates the launcher icons (adaptive + legacy) and the notification icon from docs/assets/icon-source.jpg.
Add-Type -AssemblyName System.Drawing
$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root 'android\res'
$src = [System.Drawing.Image]::FromFile((Join-Path $root 'docs\assets\icon-source.jpg'))
function Save-Png($img, $size, $path, [switch]$round) {
    $bmp = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.InterpolationMode = 'HighQualityBicubic'; $g.SmoothingMode = 'AntiAlias'; $g.PixelOffsetMode = 'HighQuality'
    if ($round) {
        $p = New-Object System.Drawing.Drawing2D.GraphicsPath
        $p.AddEllipse(0, 0, $size, $size)
        $g.SetClip($p)
    }
    $g.DrawImage($img, 0, 0, $size, $size)
    $g.Dispose()
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}
$dens = @{ 'mdpi' = 1; 'hdpi' = 1.5; 'xhdpi' = 2; 'xxhdpi' = 3; 'xxxhdpi' = 4 }
foreach ($d in $dens.Keys) {
    $s = $dens[$d]
    Save-Png $src ([int](48 * $s)) "$res\mipmap-$d\ic_launcher.png" -round
    Save-Png $src ([int](108 * $s)) "$res\mipmap-$d\ic_launcher_fg.png"
    # notification icon: a white four-point spark on transparent
    $n = [int](24 * $s)
    $bmp = New-Object System.Drawing.Bitmap $n, $n
    $g = [System.Drawing.Graphics]::FromImage($bmp); $g.SmoothingMode = 'AntiAlias'
    $c = $n / 2.0; $r = $n * 0.46; $w = $n * 0.11
    $pts = @(
        (New-Object System.Drawing.PointF $c, ($c - $r)), (New-Object System.Drawing.PointF ($c + $w), ($c - $w)),
        (New-Object System.Drawing.PointF ($c + $r), $c), (New-Object System.Drawing.PointF ($c + $w), ($c + $w)),
        (New-Object System.Drawing.PointF $c, ($c + $r)), (New-Object System.Drawing.PointF ($c - $w), ($c + $w)),
        (New-Object System.Drawing.PointF ($c - $r), $c), (New-Object System.Drawing.PointF ($c - $w), ($c - $w)))
    $g.FillPolygon([System.Drawing.Brushes]::White, $pts)
    $g.Dispose()
    New-Item -ItemType Directory -Force "$res\drawable-$d" | Out-Null
    $bmp.Save("$res\drawable-$d\ic_stat.png", [System.Drawing.Imaging.ImageFormat]::Png); $bmp.Dispose()
}
New-Item -ItemType Directory -Force "$res\mipmap-anydpi-v26" | Out-Null
[IO.File]::WriteAllText("$res\mipmap-anydpi-v26\ic_launcher.xml", "<?xml version=`"1.0`" encoding=`"utf-8`"?>`n<adaptive-icon xmlns:android=`"http://schemas.android.com/apk/res/android`">`n    <background android:drawable=`"@color/bg`" />`n    <foreground android:drawable=`"@mipmap/ic_launcher_fg`" />`n</adaptive-icon>`n")
$src.Dispose()
Write-Host 'icons written'
