# Renders the adaptive icon exactly as a launcher shows it (72dp of the 108dp
# canvas, masked) for a before/after comparison sheet.
param(
    [Parameter(Mandatory = $true)][string]$ResBefore,
    [Parameter(Mandatory = $true)][string]$ResAfter,
    [Parameter(Mandatory = $true)][string]$Out,
    [string]$Density = "mipmap-xxxhdpi",
    [int]$Tile = 176
)

Add-Type -AssemblyName System.Drawing

function New-IconTile {
    param([string]$ResRoot, [string]$Mask)

    $fgPath = Join-Path (Join-Path $ResRoot $Density) "ic_launcher_foreground.png"
    $fg = New-Object System.Drawing.Bitmap($fgPath)

    # Launchers map the visible 72dp inner square of the 108dp canvas.
    $full = [int][math]::Ceiling($Tile * 108.0 / 72.0)
    $canvas = New-Object System.Drawing.Bitmap($full, $full)
    $g = [System.Drawing.Graphics]::FromImage($canvas)
    $g.Clear([System.Drawing.Color]::White)          # @drawable/ic_launcher_background
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $srcRect = New-Object System.Drawing.Rectangle(0, 0, $fg.Width, $fg.Height)
    $dstRect = New-Object System.Drawing.Rectangle(0, 0, $full, $full)
    $g.DrawImage($fg, $dstRect, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
    $g.Dispose()
    $fg.Dispose()

    $visible = New-Object System.Drawing.Bitmap($Tile, $Tile)
    $vg = [System.Drawing.Graphics]::FromImage($visible)
    $vg.Clear([System.Drawing.Color]::White)
    $inset = [int](($full - $Tile) / 2)
    $visDst = New-Object System.Drawing.Rectangle(0, 0, $Tile, $Tile)
    $visSrc = New-Object System.Drawing.Rectangle($inset, $inset, $Tile, $Tile)
    $vg.DrawImage($canvas, $visDst, $visSrc, [System.Drawing.GraphicsUnit]::Pixel)
    $vg.Dispose()
    $canvas.Dispose()

    $masked = New-Object System.Drawing.Bitmap($Tile, $Tile)
    $mg = [System.Drawing.Graphics]::FromImage($masked)
    $mg.Clear([System.Drawing.Color]::Transparent)
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    if ($Mask -eq "circle") {
        $path.AddEllipse(0, 0, $Tile - 1, $Tile - 1)
    } else {
        $radius = if ($Mask -eq "squircle") { [int]($Tile * 0.30) } else { [int]($Tile * 0.20) }
        $d = $radius * 2
        $path.AddArc(0, 0, $d, $d, 180, 90)
        $path.AddArc($Tile - $d - 1, 0, $d, $d, 270, 90)
        $path.AddArc($Tile - $d - 1, $Tile - $d - 1, $d, $d, 0, 90)
        $path.AddArc(0, $Tile - $d - 1, $d, $d, 90, 90)
        $path.CloseFigure()
    }
    $mg.SetClip($path)
    $mg.DrawImage($visible, 0, 0, $Tile, $Tile)
    $mg.Dispose()
    $visible.Dispose()
    $path.Dispose()
    return $masked
}

$labels = @("Before - circle", "After - circle", "Before - squircle", "After - squircle")
$bitmaps = @(
    (New-IconTile -ResRoot $ResBefore -Mask "circle"),
    (New-IconTile -ResRoot $ResAfter -Mask "circle"),
    (New-IconTile -ResRoot $ResBefore -Mask "squircle"),
    (New-IconTile -ResRoot $ResAfter -Mask "squircle")
)

$pad = 20
$labelH = 22
$width = ($bitmaps.Count * $Tile) + (($bitmaps.Count + 1) * $pad)
$height = $Tile + $labelH + (2 * $pad)
$sheet = New-Object System.Drawing.Bitmap($width, $height)
$sg = [System.Drawing.Graphics]::FromImage($sheet)
$sg.Clear([System.Drawing.Color]::FromArgb(255, 36, 34, 42))
$sg.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::ClearTypeGridFit
$font = New-Object System.Drawing.Font("Segoe UI", 9)
$brush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 236, 232, 240))

for ($i = 0; $i -lt $bitmaps.Count; $i++) {
    $x = $pad + $i * ($Tile + $pad)
    $sg.DrawString([string]$labels[$i], $font, $brush, [single]$x, [single]($pad - 4))
    $sg.DrawImage($bitmaps[$i], $x, ($pad + $labelH), $Tile, $Tile)
    $bitmaps[$i].Dispose()
}
$sg.Dispose()

$dir = Split-Path -Parent $Out
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
$sheet.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$sheet.Dispose()
$font.Dispose()
$brush.Dispose()
"saved $Out (${width}x${height})"
