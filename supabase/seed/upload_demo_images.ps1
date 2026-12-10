# Uploads only the demo photos that are missing from the Storage bucket.
#
# Why this script resolves to *relative* source paths before calling the CLI:
# `supabase storage cp` decides which operation to run from the URL scheme of
# each argument. An absolute Windows path such as C:\Users\...\demo_01_1.jpg
# has a "scheme" of `c`, so the CLI sees neither a local file nor an `ss://`
# object and aborts with
#   StorageUnsupportedOperationError: Unsupported operation
# no matter how valid the file is. Passing a path relative to the working
# directory avoids the colon entirely and uploads normally.
#
# `cp -r` additionally refuses to write into a destination folder that already
# exists, which breaks resuming, so this script lists the bucket, diffs it
# against demo_images/, and uploads the gaps one explicit object path at a time.
#
# Calls the bundled node entry point directly: the PowerShell shim forwards
# through a native binary and mangles the `ss://` path in this non-interactive
# context.
#
# Usage (repo root):
#   powershell -ExecutionPolicy Bypass -File supabase/seed/upload_demo_images.ps1

$ErrorActionPreference = "Continue"

$seed = Split-Path -Parent $MyInvocation.MyCommand.Path
$imagesRoot = (Resolve-Path (Join-Path $seed "demo_images")).Path
$workRoot = (Get-Location).Path
$bucket = "makeout-media"

$node = Join-Path $env:LOCALAPPDATA "hermes\node\node.exe"
$cli = Join-Path $env:LOCALAPPDATA "hermes\node\node_modules\supabase\dist\supabase.js"
if (-not (Test-Path $node)) { throw "node not found at $node" }
if (-not (Test-Path $cli)) { throw "supabase CLI not found at $cli" }

function Get-RemoteKeys {
    $out = & $node $cli storage ls -r "ss:///$bucket" --remote --experimental 2>&1 | Out-String
    $keys = @{}
    foreach ($m in [regex]::Matches($out, '"([^"]*demo_[^"]*\.jpg)"')) {
        $keys[$m.Groups[1].Value.TrimStart("/")] = $true
    }
    return $keys
}

$remote = Get-RemoteKeys
Write-Output ("already present: {0} files" -f $remote.Count)

$missing = @()
foreach ($f in (Get-ChildItem $imagesRoot -Recurse -File -Filter *.jpg | Sort-Object FullName)) {
    $rel = $f.FullName.Substring($imagesRoot.Length + 1) -replace "\\", "/"
    if (-not $remote.ContainsKey("$bucket/$rel")) {
        # Relative to the working directory, never the absolute C:\ path.
        # (Windows PowerShell 5.1 has no Path.GetRelativePath; Resolve-Path
        # -Relative yields the .\supabase\... form the CLI accepts.)
        $src = Resolve-Path -Relative $f.FullName
        $missing += [pscustomobject]@{ File = $src; Key = $rel }
    }
}
Write-Output ("missing: {0} files" -f $missing.Count)

$maxAttempts = 3
$uploaded = 0
$failed = @()
$done = 0

foreach ($item in $missing) {
    $dst = "ss:///$bucket/$($item.Key)"
    $ok = $false
    for ($attempt = 1; $attempt -le $maxAttempts -and -not $ok; $attempt++) {
        $out = & $node $cli storage cp $item.File $dst --remote --experimental --yes 2>&1 | Out-String
        if ($out -match '"uploaded":\[\{"from"' -and $out -notmatch '"error":\{') {
            $ok = $true
        } elseif ($attempt -lt $maxAttempts) {
            Start-Sleep -Milliseconds (400 * $attempt)
        }
    }
    if ($ok) {
        $uploaded++
    } else {
        $failed += $item.Key
    }
    $done++
    if ($done % 10 -eq 0) { Write-Output ("progress: {0}/{1}" -f $done, $missing.Count) }
}

$final = Get-RemoteKeys
Write-Output "UPLOADED_THIS_RUN=$uploaded FAILED=$($failed.Count) REMOTE_JPG_TOTAL=$($final.Count) EXPECTED=100"
$failed | Select-Object -First 20 | ForEach-Object { Write-Output ("failed: " + $_) }
