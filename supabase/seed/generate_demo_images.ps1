# ===========================================================================
# MakeOut :: demo profile image generator
#
# Produces the 100 JPEGs referenced by supabase/seed/demo_profiles.sql
# (50 profiles x 2 photos): demo_images/<uuid>/photos/demo_<seq>_<n>.jpg
#
# These are generated illustrations, not photographs of real people: a gradient
# card with an abstract silhouette and the label "SYNTHETIC - NOT A REAL
# MEMBER". Nothing is downloaded, so there is no third-party image right to
# track; the provenance manifest records the generator version and notes that a
# licensed photographic portrait can replace any slot without touching the app.
#
# Deterministic, offline, no external assets. Run from the repo root:
#   powershell -ExecutionPolicy Bypass -File supabase/seed/generate_demo_images.ps1
# ===========================================================================
Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$outRoot = Join-Path $root "demo_images"
New-Item -ItemType Directory -Force -Path $outRoot | Out-Null

$profiles = @(
    @{ Seq = 1;  Name = "Aarav";  A = "#0F2027"; B = "#2C5364"; Accent = "#18D6ED" },
    @{ Seq = 2;  Name = "Meera";  A = "#3A1C71"; B = "#D76D77"; Accent = "#FFD6A5" },
    @{ Seq = 3;  Name = "Kabir";  A = "#141E30"; B = "#243B55"; Accent = "#7FDBFF" },
    @{ Seq = 4;  Name = "Ananya"; A = "#42275A"; B = "#734B6D"; Accent = "#F7C6E0" },
    @{ Seq = 5;  Name = "Rohan";  A = "#1F4037"; B = "#99F2C8"; Accent = "#E8FFF6" },
    @{ Seq = 6;  Name = "Ishita"; A = "#2B5876"; B = "#4E4376"; Accent = "#C7F0FF" },
    @{ Seq = 7;  Name = "Dev";    A = "#232526"; B = "#414345"; Accent = "#FFB86B" },
    @{ Seq = 8;  Name = "Naina";  A = "#5F2C82"; B = "#49A09D"; Accent = "#D8FFF3" },
    @{ Seq = 9;  Name = "Arjun";  A = "#0B486B"; B = "#F56217"; Accent = "#FFE2B8" },
    @{ Seq = 10; Name = "Tara";   A = "#134E5E"; B = "#71B280"; Accent = "#E9FFD9" },
    @{ Seq = 11; Name = "Vihaan"; A = "#003973"; B = "#E5E5BE"; Accent = "#FFFFFF" },
    @{ Seq = 12; Name = "Sana";   A = "#4B134F"; B = "#C94B4B"; Accent = "#FFD9D9" },
    @{ Seq = 13; Name = "Aditya"; A = "#16222A"; B = "#3A6073"; Accent = "#FFCF8A" },
    @{ Seq = 14; Name = "Riya";   A = "#6A3093"; B = "#A044FF"; Accent = "#F1D9FF" },
    @{ Seq = 15; Name = "Neil";   A = "#005C97"; B = "#363795"; Accent = "#B8E7FF" },
    @{ Seq = 16; Name = "Zoya";   A = "#7F1D1D"; B = "#F59E0B"; Accent = "#FFF3C4" },
    @{ Seq = 17; Name = "Karan";  A = "#1D2B64"; B = "#F8CDDA"; Accent = "#FFFFFF" },
    @{ Seq = 18; Name = "Diya";   A = "#0F0C29"; B = "#9D50BB"; Accent = "#F4D7FF" },
    # --- v0.8.1 additions: profiles 19-50 -----------------------------------
    @{ Seq = 19; Name = "Aisha";   A = "#2C061F"; B = "#F06292"; Accent = "#FFE1EC" },
    @{ Seq = 20; Name = "Vikram";  A = "#0B3D2E"; B = "#4DA683"; Accent = "#DFFFF2" },
    @{ Seq = 21; Name = "Priya";   A = "#1A2980"; B = "#26D0CE"; Accent = "#D9FBFF" },
    @{ Seq = 22; Name = "Aravind"; A = "#3E2723"; B = "#A1887F"; Accent = "#F5E6DC" },
    @{ Seq = 23; Name = "Simran";  A = "#4A148C"; B = "#EA80FC"; Accent = "#F7E3FF" },
    @{ Seq = 24; Name = "Farhan";  A = "#0F3057"; B = "#00587A"; Accent = "#D6F0FF" },
    @{ Seq = 25; Name = "Neha";    A = "#5D4037"; B = "#FF8A65"; Accent = "#FFE3D3" },
    @{ Seq = 26; Name = "Siddharth"; A = "#102027"; B = "#37474F"; Accent = "#CFE8F3" },
    @{ Seq = 27; Name = "Kavya";   A = "#3E1F47"; B = "#9A4C95"; Accent = "#F0D9F5" },
    @{ Seq = 28; Name = "Manish";  A = "#004D40"; B = "#26A69A"; Accent = "#CCFFF6" },
    @{ Seq = 29; Name = "Pooja";   A = "#6D213C"; B = "#C4626B"; Accent = "#FFE0E2" },
    @{ Seq = 30; Name = "Harsh";   A = "#1B1B1B"; B = "#4E4E4E"; Accent = "#E8E8E8" },
    @{ Seq = 31; Name = "Sneha";   A = "#243949"; B = "#517FA4"; Accent = "#DCEBFA" },
    @{ Seq = 32; Name = "Rahul";   A = "#42275A"; B = "#734B6D"; Accent = "#F3DDF0" },
    @{ Seq = 33; Name = "Ira";     A = "#0F2027"; B = "#3C6E71"; Accent = "#D5F5EC" },
    @{ Seq = 34; Name = "Kunal";   A = "#232526"; B = "#5C6166"; Accent = "#E6ECEF" },
    @{ Seq = 35; Name = "Divya";   A = "#5B247A"; B = "#1BCEDF"; Accent = "#DFF8FF" },
    @{ Seq = 36; Name = "Omar";    A = "#1F1C2C"; B = "#928DAB"; Accent = "#EDE9F7" },
    @{ Seq = 37; Name = "Ayesha";  A = "#4B134F"; B = "#CE6D8D"; Accent = "#FFE3EC" },
    @{ Seq = 38; Name = "Nikhil";  A = "#003973"; B = "#4A90A4"; Accent = "#DAF1F7" },
    @{ Seq = 39; Name = "Shreya";  A = "#6A3093"; B = "#B06AB3"; Accent = "#F2E1FA" },
    @{ Seq = 40; Name = "Jai";     A = "#141E30"; B = "#2E5C6E"; Accent = "#CFE7EE" },
    @{ Seq = 41; Name = "Ritu";    A = "#7F00FF"; B = "#E100FF"; Accent = "#F8E1FF" },
    @{ Seq = 42; Name = "Sameer";  A = "#0B486B"; B = "#3A7CA5"; Accent = "#D6EAF7" },
    @{ Seq = 43; Name = "Nandini"; A = "#3A1C71"; B = "#D76D77"; Accent = "#FFE0D9" },
    @{ Seq = 44; Name = "Varun";   A = "#134E5E"; B = "#4C8C7A"; Accent = "#DDF7EC" },
    @{ Seq = 45; Name = "Aarti";   A = "#5F2C82"; B = "#49A09D"; Accent = "#D9FFF8" },
    @{ Seq = 46; Name = "Yash";    A = "#16222A"; B = "#3A6073"; Accent = "#D7E9F2" },
    @{ Seq = 47; Name = "Mahima";  A = "#6D1B34"; B = "#D26A86"; Accent = "#FFE1E8" },
    @{ Seq = 48; Name = "Dhruv";   A = "#00203F"; B = "#2A6F97"; Accent = "#D4ECFF" },
    @{ Seq = 49; Name = "Leela";   A = "#561D5E"; B = "#B84B9E"; Accent = "#F7DBF4" },
    @{ Seq = 50; Name = "Reyansh"; A = "#1D3557"; B = "#457B9D"; Accent = "#DCEAF5" }
)

function New-Color([string]$hex) {
    return [System.Drawing.ColorTranslator]::FromHtml($hex)
}

function New-Image([string]$path, [string]$name, [string]$a, [string]$b, [string]$accent, [int]$variant) {
    $width = 900
    $height = 1200
    $bmp = New-Object System.Drawing.Bitmap($width, $height)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit

    $rect = New-Object System.Drawing.Rectangle(0, 0, $width, $height)
    $brush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $rect, (New-Color $a), (New-Color $b), (35 + $variant * 35)
    )
    $g.FillRectangle($brush, $rect)
    $brush.Dispose()

    # Soft translucent circles for depth.
    $accentColor = New-Color $accent
    for ($i = 0; $i -lt 5; $i++) {
        $alpha = 18 + ($i * 7)
        $circle = New-Object System.Drawing.SolidBrush(
            [System.Drawing.Color]::FromArgb($alpha, $accentColor)
        )
        $size = 220 + ($i * 130)
        $x = (($i * 167 + $variant * 90) % ($width + 200)) - 100
        $y = (($i * 211 + $variant * 60) % ($height + 200)) - 100
        $g.FillEllipse($circle, $x, $y, $size, $size)
        $circle.Dispose()
    }

    # Abstract portrait silhouette: a placeholder, never a synthetic face.
    $silhouette = New-Object System.Drawing.SolidBrush(
        [System.Drawing.Color]::FromArgb(46, $accentColor)
    )
    $cx = if ($variant -eq 1) { 470 } else { 410 }
    $g.FillEllipse($silhouette, ($cx - 135), 300, 270, 270)
    $g.FillEllipse($silhouette, ($cx - 290), 545, 580, 430)
    $silhouette.Dispose()

    # Bottom scrim so text stays readable.
    $scrimRect = New-Object System.Drawing.Rectangle(0, [int]($height * 0.62), $width, [int]($height * 0.38))
    $scrim = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
        $scrimRect,
        [System.Drawing.Color]::FromArgb(0, 0, 0, 0),
        [System.Drawing.Color]::FromArgb(185, 0, 0, 0),
        90
    )
    $g.FillRectangle($scrim, $scrimRect)
    $scrim.Dispose()

    $nameFont = New-Object System.Drawing.Font("Segoe UI", 58, [System.Drawing.FontStyle]::Bold)
    $subFont = New-Object System.Drawing.Font("Segoe UI", 24, [System.Drawing.FontStyle]::Regular)
    $labelFont = New-Object System.Drawing.Font("Segoe UI", 18, [System.Drawing.FontStyle]::Regular)
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
    $soft = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(215, 255, 255, 255))

    $g.DrawString($name, $nameFont, $white, 58, ($height - 235))
    $sub = if ($variant -eq 1) { "MakeOut demo profile" } else { "Demo photo" }
    $g.DrawString($sub, $subFont, $soft, 62, ($height - 160))
    $g.DrawString("SYNTHETIC - NOT A REAL MEMBER", $labelFont, $soft, 62, 54)

    $nameFont.Dispose(); $subFont.Dispose(); $labelFont.Dispose()
    $white.Dispose(); $soft.Dispose()
    $g.Dispose()

    $encoder = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() |
        Where-Object { $_.MimeType -eq "image/jpeg" }
    $params = New-Object System.Drawing.Imaging.EncoderParameters(1)
    $params.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter(
        [System.Drawing.Imaging.Encoder]::Quality, 86L
    )
    $bmp.Save($path, $encoder, $params)
    $params.Dispose()
    $bmp.Dispose()
}

foreach ($p in $profiles) {
    $uuid = "d0000000-0000-4000-8000-{0:D12}" -f $p.Seq
    $dir = Join-Path $outRoot (Join-Path $uuid "photos")
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    for ($n = 1; $n -le 2; $n++) {
        $file = Join-Path $dir ("demo_{0:D2}_{1}.jpg" -f $p.Seq, $n)
        New-Image $file $p.Name $p.A $p.B $p.Accent $n
        Write-Host "wrote $file"
    }
}
