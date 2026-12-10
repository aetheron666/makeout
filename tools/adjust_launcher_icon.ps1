# Re-fit the existing launcher foreground inside the adaptive-icon safe zone.
#
# The artwork itself is untouched. This only rescales the layers that already
# ship in mipmap-*dpi, always re-rendering from the pristine originals in
# tools/launcher-icon-backup so the script is idempotent.
#
# Why: an adaptive icon is a 108x108dp canvas whose outer 18dp on every side is
# reserved for mask/parallax. The guaranteed-visible region is the centred
# 66dp-diameter circle (radius 33dp), and OEM launchers may additionally zoom
# the icon. The shipped mark reached 34.09dp from centre, so a mask that follows
# the safe circle -- or a launcher that zooms -- clipped its bottom-left stroke.
#
# Scaling about the canvas centre by 94% brings the furthest opaque pixel to
# ~32.0dp, i.e. inside the 33dp circle with real margin, and leaves the mark at
# ~54.5dp wide (still ~76% of the visible 72dp tile). The bounding box is
# already optically centred (215.5,215.5 of 432), so no translation is applied.

Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root "app\src\main\res"
$backup = Join-Path $PSScriptRoot "launcher-icon-backup"

# The original 432x432 artwork is the master for every density.
$master = Join-Path $backup "xxxhdpi-ic_launcher_foreground.png"
$masterMono = Join-Path $backup "xxxhdpi-ic_launcher_monochrome.png"

if (-not (Test-Path $master)) { throw "missing master artwork: $master" }
if (-not (Test-Path $masterMono)) { throw "missing master artwork: $masterMono" }

$scale = 0.94

$targets = [ordered]@{
    "mipmap-mdpi"    = 108
    "mipmap-hdpi"    = 162
    "mipmap-xhdpi"   = 216
    "mipmap-xxhdpi"  = 324
    "mipmap-xxxhdpi" = 432
}

function ReFit-Layer {
    param([string]$Master, [string]$Name)

    $src = [System.Drawing.Bitmap]::FromFile($Master)
    $srcSize = $src.Width

    foreach ($density in $targets.Keys) {
        $size = $targets[$density]
        $dst = New-Object System.Drawing.Bitmap($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [System.Drawing.Graphics]::FromImage($dst)
        $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
        $g.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceCopy
        $g.Clear([System.Drawing.Color]::Transparent)

        $scaled = [int][Math]::Round($size * $scale)
        $offset = [int][Math]::Round(($size - $scaled) / 2.0)

        $g.DrawImage(
            $src,
            (New-Object System.Drawing.Rectangle($offset, $offset, $scaled, $scaled)),
            0, 0, $srcSize, $srcSize,
            [System.Drawing.GraphicsUnit]::Pixel
        )
        $g.Dispose()

        $out = Join-Path $res "$density\$Name"
        $dst.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
        $dst.Dispose()
        Write-Output ("wrote {0}\{1} ({2}x{2})" -f $density, $Name, $size)
    }
    $src.Dispose()
}

ReFit-Layer -Master $masterMono -Name "ic_launcher_monochrome.png"
ReFit-Layer -Master $master     -Name "ic_launcher_foreground.png"
