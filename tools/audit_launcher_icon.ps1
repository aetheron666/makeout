# Audits the launcher foreground layers against the adaptive-icon masks.
# Reports, per density: opaque bounding box, furthest opaque pixel from the
# canvas centre, and whether every pixel survives a circle mask (r=36dp and the
# guaranteed-safe r=33dp) and a 72dp rounded-square mask (corner radius 20dp).

Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root "app\src\main\res"

$densities = @{
    "mipmap-mdpi"    = 108
    "mipmap-hdpi"    = 162
    "mipmap-xhdpi"   = 216
    "mipmap-xxhdpi"  = 324
    "mipmap-xxxhdpi" = 432
}

function Inside-RoundedSquare([double]$x, [double]$y, [double]$half, [double]$radius) {
    $dx = [Math]::Abs($x) - ($half - $radius)
    $dy = [Math]::Abs($y) - ($half - $radius)
    if ($dx -le 0 -and $dy -le 0) { return $true }
    $cx = [Math]::Max($dx, 0.0)
    $cy = [Math]::Max($dy, 0.0)
    return ([Math]::Sqrt($cx * $cx + $cy * $cy) -le $radius)
}

foreach ($name in @("ic_launcher_foreground.png", "ic_launcher_monochrome.png")) {
    Write-Output "=== $name ==="
    foreach ($density in $densities.Keys) {
        $path = Join-Path $res "$density\$name"
        $img = [System.Drawing.Bitmap]::FromFile($path)
        $n = $img.Width
        $dpPerPx = 108.0 / $n
        $cx = $n / 2.0
        $cy = $n / 2.0

        $minX = $n; $minY = $n; $maxX = -1; $maxY = -1
        $maxD = 0.0
        $bad33 = 0; $bad36 = 0; $badRound = 0

        for ($y = 0; $y -lt $n; $y++) {
            for ($x = 0; $x -lt $n; $x++) {
                if ($img.GetPixel($x, $y).A -le 8) { continue }
                if ($x -lt $minX) { $minX = $x }
                if ($x -gt $maxX) { $maxX = $x }
                if ($y -lt $minY) { $minY = $y }
                if ($y -gt $maxY) { $maxY = $y }

                $px = ($x + 0.5) - $cx
                $py = ($y + 0.5) - $cy
                $d = [Math]::Sqrt($px * $px + $py * $py) * $dpPerPx
                if ($d -gt $maxD) { $maxD = $d }

                if ($d -gt 33.0) { $bad33++ }
                if ($d -gt 36.0) { $bad36++ }
                if (-not (Inside-RoundedSquare ($px * $dpPerPx) ($py * $dpPerPx) 36.0 20.0)) { $badRound++ }
            }
        }

        $w = ($maxX - $minX + 1) * $dpPerPx
        $h = ($maxY - $minY + 1) * $dpPerPx
        Write-Output ("{0,-16} bbox={1}x{2}dp  maxDist={3}dp  outside33={4}  outside36={5}  outsideSquircle={6}" -f `
            $density, [Math]::Round($w, 1), [Math]::Round($h, 1), [Math]::Round($maxD, 2), $bad33, $bad36, $badRound)
        $img.Dispose()
    }
}
