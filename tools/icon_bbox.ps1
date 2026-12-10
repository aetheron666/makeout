# Measures the alpha bounding box of every launcher foreground / monochrome PNG
# so a proportional enlargement can be computed without clipping the artwork.
param(
    [string]$Root = "app/src/main/res",
    [string]$Filter = "ic_launcher_*.png"
)

Add-Type -AssemblyName System.Drawing

$files = Get-ChildItem -Path $Root -Recurse -Filter $Filter | Sort-Object FullName
foreach ($file in $files) {
    $bmp = New-Object System.Drawing.Bitmap($file.FullName)
    $width = $bmp.Width
    $height = $bmp.Height
    $rect = New-Object System.Drawing.Rectangle(0, 0, $width, $height)
    $data = $bmp.LockBits($rect, [System.Drawing.Imaging.ImageLockMode]::ReadOnly, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $bytes = New-Object byte[] ($data.Stride * $height)
    [System.Runtime.InteropServices.Marshal]::Copy($data.Scan0, $bytes, 0, $bytes.Length)
    $bmp.UnlockBits($data)
    $bmp.Dispose()

    $minX = $width; $minY = $height; $maxX = -1; $maxY = -1
    for ($y = 0; $y -lt $height; $y++) {
        $row = $y * $data.Stride
        for ($x = 0; $x -lt $width; $x++) {
            if ($bytes[$row + ($x * 4) + 3] -gt 8) {
                if ($x -lt $minX) { $minX = $x }
                if ($x -gt $maxX) { $maxX = $x }
                if ($y -lt $minY) { $minY = $y }
                if ($y -gt $maxY) { $maxY = $y }
            }
        }
    }

    $rel = $file.FullName.Substring((Get-Location).Path.Length + 1)
    if ($maxX -lt 0) {
        "{0,-58} canvas={1,3}  EMPTY" -f $rel, $width
        continue
    }
    $w = $maxX - $minX + 1
    $h = $maxY - $minY + 1
    $dp = { param($px) [math]::Round($px * 108.0 / $width, 1) }
    "{0,-58} canvas={1,3}  bbox={2,3}x{3,-3}px ({4,5}x{5,-5}dp)  at({6},{7})  centre=({8},{9})" -f `
        $rel, $width, $w, $h, (& $dp $w), (& $dp $h), $minX, $minY,
        (& $dp (($minX + $maxX + 1) / 2.0)), (& $dp (($minY + $maxY + 1) / 2.0))
}
