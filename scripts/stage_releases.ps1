param(
    [string]$Repo = "gcfrxbots/rxdev-automate",
    [string]$Branch = "main",
    [string]$Notes = "RxDev Automate release"
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$releasesDir = Join-Path $repoRoot "Releases"
if (-not (Test-Path $releasesDir)) {
    New-Item -ItemType Directory -Path $releasesDir -Force | Out-Null
}

$apkSource = Join-Path $repoRoot "app\build\outputs\apk\release\app-release.apk"
$gradlePath = Join-Path $repoRoot "app\build.gradle.kts"
$apkDest = Join-Path $releasesDir "rxdev-automate.apk"

if (-not (Test-Path $apkSource)) {
    throw "Missing release APK at $apkSource"
}
Copy-Item -Path $apkSource -Destination $apkDest -Force

$gradleText = Get-Content -Path $gradlePath -Raw
$vc = [int]([regex]::Match($gradleText, 'versionCode\s*=\s*(\d+)').Groups[1].Value)
$vn = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$hash = (Get-FileHash -Algorithm SHA256 -Path $apkDest).Hash.ToLowerInvariant()
$size = (Get-Item -Path $apkDest).Length
$url = "https://raw.githubusercontent.com/$Repo/$Branch/Releases/rxdev-automate.apk"

$manifest = [ordered]@{
    schemaVersion = 1
    repo = $Repo
    branch = $Branch
    updatedAtUtc = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ")
    versionCode = $vc
    versionName = $vn
    file = "rxdev-automate.apk"
    downloadUrl = $url
    sha256 = $hash
    sizeBytes = $size
    notes = $Notes
}

$manifestJson = ($manifest | ConvertTo-Json -Depth 4) + "`n"
$manifestPath = Join-Path $releasesDir "manifest.json"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($manifestPath, $manifestJson, $utf8NoBom)

Write-Host "Staged RxDev Automate in $releasesDir ($Branch)"
Write-Host "  rxdev-automate.apk v$vn ($vc) size=$size sha256=$hash"
