# Enlarges the launcher artwork proportionally, keeping the original pixels.
#
# The adaptive-icon canvas stays 108dp; only the artwork inside it grows. Every
# density is re-exported from the 4x master so the logo is the same size at each
# density (the old mdpi/hdpi files were ~4dp narrower than xhdpi+).
#
# TargetDp is the final width of the artwork on the 108dp canvas. 58dp is ~8dp
# wider than the master's current 50dp (≈19%), which is +8px at mdpi and scales
# with density. The half-diagonal is printed so the 72dp mask stays uncut.
param(
    [string]$Res = "app/src/main/res",
    [string]$MasterDensity = "mipmap-xxxhdpi",
    [double]$TargetDp = 58.0,
    [string]$BackupDir = ""
)

Add-Type -AssemblyName System.Drawing

$densities = @(
    @{ Dir = "mipmap-mdpi";    Canvas = 108 },
    @{ Dir = "mipmap-hdpi";    Canvas = 162 },
    @{ Dir = "mipmap-xhdpi";   Canvas = 216 },
    @{ Dir = "mipmap-xxhdpi";  Canvas = 324 },
    @{ Dir = "mipmap-xxxhdpi"; Canvas = 432 }
)

function Get-AlphaBox {
    param([System.Drawing.Bitmap]$Bmp)
    $rect = New-Object System.Drawing.Rectangle(0, 0, $Bmp.Width, $Bmp.Height)
    $data = $Bmp.LockBits($rect, [System.Drawing.Imaging.ImageLockMode]::ReadOnly, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $bytes = New-Object byte[] ($data.Stride * $Bmp.Height)
    [System.Runtime.InteropServices.Marshal]::Copy($data.Scan0, $bytes, 0, $bytes.Length)
    $Bmp.UnlockBits($data)

    $minX = $Bmp.Width; $minY = $Bmp.Height; $maxX = -1; $maxY = -1
    for ($y = 0; $y -lt $Bmp.Height; $y++) {
        $row = $y * $data.Stride
        for ($x = 0; $x -lt $Bmp.Width; $x++) {
            if ($bytes[$row + ($x * 4) + 3] -gt 8) {
                if ($x -lt $minX) { $minX = $x }
                if ($x -gt $maxX) { $maxX = $x }
                if ($y -lt $minY) { $minY = $y }
                if ($y -gt $maxY) { $maxY = $y }
            }
        }
    }
    if ($maxX -lt 0) { return $null }
    return [pscustomobject]@{ X = $minX; Y = $minY; W = ($maxX - $minX + 1); H = ($maxY - $minY + 1) }
}

function Resize-Artwork {
    param([string]$Name)

    $masterPath = Join-Path (Join-Path $Res $MasterDensity) "$Name.png"
    $master = New-Object System.Drawing.Bitmap($masterPath)
    $box = Get-AlphaBox -Bmp $master
    if ($null -eq $box) { throw "no artwork found in $masterPath" }

    # Crop to the artwork so transparent padding is never resampled.
    $crop = New-Object System.Drawing.Bitmap($box.W, $box.H)
    $cropGraphics = [System.Drawing.Graphics]::FromImage($crop)
    $cropGraphics.DrawImage(
        $master,
        (New-Object System.Drawing.Rectangle(0, 0, $box.W, $box.H)),
        (New-Object System.Drawing.Rectangle($box.X, $box.Y, $box.W, $box.H)),
        [System.Drawing.GraphicsUnit]::Pixel
    )
    $cropGraphics.Dispose()
    $master.Dispose()

    foreach ($density in $densities) {
        $canvas = $density.Canvas
        $targetW = [int][math]::Round($TargetDp * $canvas / 108.0)
        $scale = $targetW / $box.W
        $targetH = [int][math]::Round($box.H * $scale)

        $out = New-Object System.Drawing.Bitmap($canvas, $canvas)
        $g = [System.Drawing.Graphics]::FromImage($out)
        $g.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceOver
        $g.CompositingQuality = [System.Drawing.Drawing2D.CompositingQuality]::HighQuality
        $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
        $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
        $g.Clear([System.Drawing.Color]::Transparent)
        $destX = [int][math]::Floor(($canvas - $targetW) / 2.0)
        $destY = [int][math]::Floor(($canvas - $targetH) / 2.0)
        $g.DrawImage(
            $crop,
            (New-Object System.Drawing.Rectangle($destX, $destY, $targetW, $targetH)),
            (New-Object System.Drawing.Rectangle(0, 0, $box.W, $box.H)),
            [System.Drawing.GraphicsUnit]::Pixel
        )
        $g.Dispose()

        $targetDir = Join-Path $Res $density.Dir
        if ($BackupDir -ne "") {
            $backupTarget = Join-Path $BackupDir $density.Dir
            New-Item -ItemType Directory -Force -Path $backupTarget | Out-Null
            Copy-Item -Path (Join-Path $targetDir "$Name.png") -Destination (Join-Path $backupTarget "$Name.png") -Force
        }

        $outPath = Join-Path $targetDir "$Name.png"
        $out.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)

        $finalBox = Get-AlphaBox -Bmp $out
        $out.Dispose()
        $scaleDp = 108.0 / $canvas
        $wDp = [math]::Round($finalBox.W * $scaleDp, 1)
        $hDp = [math]::Round($finalBox.H * $scaleDp, 1)
        $halfDiagonal = [math]::Round([math]::Sqrt([math]::Pow($wDp / 2.0, 2) + [math]::Pow($hDp / 2.0, 2)), 1)
        "{0,-14} {1,-26} canvas={2,3} artwork={3,4}x{4,-4}px = {5,4}x{6,-4}dp half-diagonal={7,4}dp (mask radius 36dp)" -f `
            $Name, $density.Dir, $canvas, $finalBox.W, $finalBox.H, $wDp, $hDp, $halfDiagonal
    }
    $crop.Dispose()
}

Resize-Artwork -Name "ic_launcher_foreground"
Resize-Artwork -Name "ic_launcher_monochrome"
