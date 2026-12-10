# Builds supabase/seed/sample_profiles_manifest.json from the generated demo
# images plus the profile rows in demo_profiles.sql.
#
# The manifest is the provenance record for the seeded sample profiles: every
# file's SHA-256 and byte size, its storage key, and the licence statement that
# applies to the whole set. Regenerate after any change to
# generate_demo_images.ps1 or demo_profiles.sql:
#
#   powershell -ExecutionPolicy Bypass -File supabase/seed/build_sample_manifest.ps1
#
# Output is deterministic (sorted by profile sequence, LF newlines) so a diff
# shows exactly which image changed.

$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent (Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path))
$seed = Split-Path -Parent $MyInvocation.MyCommand.Path
$imagesRoot = Join-Path $seed "demo_images"
$outFile = Join-Path $seed "sample_profiles_manifest.json"

if (-not (Test-Path $imagesRoot)) {
    throw "missing $imagesRoot - run generate_demo_images.ps1 first"
}

# Name per sequence, kept in step with demo_profiles.sql rows 1-50.
$names = @(
    "Aarav", "Meera", "Kabir", "Ananya", "Rohan", "Ishita", "Aditya", "Saanvi",
    "Arjun", "Tara", "Vivaan", "Riya", "Karthik", "Naina", "Dev", "Anika",
    "Karan", "Diya", "Aisha", "Vikram", "Priya", "Aravind", "Simran", "Farhan",
    "Neha", "Siddharth", "Kavya", "Manish", "Pooja", "Harsh", "Sneha", "Rahul",
    "Ira", "Kunal", "Divya", "Omar", "Ayesha", "Nikhil", "Shreya", "Jai",
    "Ritu", "Sameer", "Nandini", "Varun", "Aarti", "Yash", "Mahima", "Dhruv",
    "Leela", "Reyansh"
)

function Get-Sha256([string]$path) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $stream = [System.IO.File]::OpenRead($path)
    try { $hash = $sha.ComputeHash($stream) } finally { $stream.Dispose(); $sha.Dispose() }
    return (($hash | ForEach-Object { "{0:x2}" -f $_ }) -join "")
}

$profiles = New-Object System.Collections.Generic.List[object]

for ($seq = 1; $seq -le 50; $seq++) {
    $id = "d0000000-0000-4000-8000-{0}" -f ($seq.ToString().PadLeft(12, "0"))
    $dir = Join-Path $imagesRoot $id
    if (-not (Test-Path $dir)) { throw "missing profile directory $dir" }

    $photos = New-Object System.Collections.Generic.List[object]
    foreach ($n in 1, 2) {
        $rel = "photos/demo_{0}_{1}.jpg" -f ($seq.ToString().PadLeft(2, "0")), $n
        $path = Join-Path $dir ($rel -replace "/", "\")
        if (-not (Test-Path $path)) { throw "missing image $path" }

        $img = [System.Drawing.Image]::FromFile($path)
        $w = $img.Width; $h = $img.Height; $img.Dispose()

        $photos.Add([ordered]@{
            index        = $n
            is_primary   = ($n -eq 1)
            storage_key  = "$id/$rel"
            bytes        = (Get-Item $path).Length
            width        = $w
            height       = $h
            sha256       = (Get-Sha256 $path)
        })
    }

    $profiles.Add([ordered]@{
        seq          = $seq
        profile_id   = $id
        display_name = $names[$seq - 1]
        is_demo      = $true
        photos       = $photos
    })
}

$manifest = [ordered]@{
    manifest_version  = "1.0"
    seed_version      = "v0.8.1"
    generated_by      = "supabase/seed/build_sample_manifest.ps1"
    generator         = "supabase/seed/generate_demo_images.ps1"
    profile_count     = $profiles.Count
    photo_count       = ($profiles | ForEach-Object { $_.photos.Count } | Measure-Object -Sum).Sum
    bucket            = "makeout-media"
    media_type        = "synthetic-illustration"
    provenance        = [ordered]@{
        description = ("Every image is a generated vector-style card: a two-colour " +
            "gradient, an abstract silhouette and the label 'SYNTHETIC - NOT A REAL " +
            "MEMBER'. No photograph of any person is used, downloaded or embedded.")
        third_party_assets = "none"
        licence = ("Created for this repository by the generator above. Released under " +
            "the same licence as the MakeOut source code. No stock or scraped imagery " +
            "is present, so there is no image licence to expire or attribute.")
        replacement_note = ("A licensed photographic portrait may replace any slot by " +
            "overwriting the same storage key; the app reads the key, never the pixels, " +
            "so no code change is needed. Record the photographer and licence in this " +
            "file before doing so.")
        real_member_data = "none - names and bios are fictional fixtures"
    }
    profiles          = $profiles
}

$json = $manifest | ConvertTo-Json -Depth 8
# ConvertTo-Json emits CRLF on Windows; normalise to the repo's LF convention.
$json = $json -replace "`r`n", "`n"
[System.IO.File]::WriteAllText($outFile, $json, (New-Object System.Text.UTF8Encoding($false)))

Write-Output ("wrote {0} profiles / {1} photos -> {2}" -f $profiles.Count, $manifest.photo_count, $outFile)
