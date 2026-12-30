param(
    [string]$MsiPath = "",
    [string]$Version = "",
    [string]$Tag = "",
    [string]$Notes = "",
    [string]$RepoUrl = "https://github.com/YAROK919/lemonneon.git",
    [string]$PrivateKeyPath = "",
    [string]$OutJson = ""
)

$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
$Signer = Join-Path $PSScriptRoot "ReleaseSigner.java"

if (-not $PrivateKeyPath) {
    $PrivateKeyPath = Join-Path $Root ".keys\lumen-release-private.key"
}

function Find-Java21 {
    $toolchainJdk = Join-Path $Root ".toolchain\jdk"
    if (Test-Path $toolchainJdk) {
        $found = Get-ChildItem -Path $toolchainJdk -Filter "java.exe" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { return $found.FullName }
    }
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME "bin\java.exe"
        if (Test-Path $candidate) { return $candidate }
    }
    $cmd = Get-Command "java.exe" -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    throw "Java 21 not found in .toolchain\jdk, JAVA_HOME, or PATH."
}

$Java = Find-Java21

if (-not $Version) {
    $toml = Join-Path $Root "gradle\libs.versions.toml"
    $match = Select-String -Path $toml -Pattern '^\s*lumen\s*=\s*"([^"]+)"' | Select-Object -First 1
    if (-not $match) { throw "Could not read lumen version from $toml" }
    $Version = $match.Matches[0].Groups[1].Value
}

if (-not $Tag) {
    $Tag = "v$Version"
}

if (-not $MsiPath) {
    $msiDir = Join-Path $Root "app\build\compose\binaries\main\msi"
    if (-not (Test-Path $msiDir)) {
        throw "MSI directory not found: $msiDir. Run '.\tools\build.ps1 :app:packageMsi' first."
    }
    $latestMsi = Get-ChildItem -Path $msiDir -Filter "*.msi" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $latestMsi) {
        throw "No .msi file found in $msiDir. Run '.\tools\build.ps1 :app:packageMsi' first."
    }
    $MsiPath = $latestMsi.FullName
}

if (-not (Test-Path $MsiPath)) {
    throw "MSI file not found: $MsiPath"
}

if (-not (Test-Path $PrivateKeyPath)) {
    throw "Private key not found: $PrivateKeyPath"
}

if (-not $OutJson) {
    $OutJson = Join-Path (Split-Path -Parent $MsiPath) "latest.json"
}

$fileName = Split-Path -Leaf $MsiPath
$gitHubFileName = $fileName -replace '\s+', '.'
$encodedName = [System.Uri]::EscapeDataString($gitHubFileName)
$repoBase = $RepoUrl.TrimEnd("/") -replace '\.git$', ''
$downloadUrl = "$repoBase/releases/download/$Tag/$encodedName"

Write-Host "Signing $fileName (v$Version)..." -ForegroundColor Cyan
Write-Host "Release URL: $downloadUrl" -ForegroundColor DarkGray

& $Java $Signer sign $PrivateKeyPath $MsiPath $Version $downloadUrl $Notes $OutJson
if ($LASTEXITCODE -ne 0) {
    throw "ReleaseSigner failed with exit code $LASTEXITCODE"
}

# Build GitHub-compatible checksums.sha256 with dots replacing spaces so uploaded assets match verbatim.
$artifacts = @()
$binariesRoot = Join-Path $Root "app\build\compose\binaries\main"
foreach ($sub in @("msi", "exe")) {
    $dir = Join-Path $binariesRoot $sub
    if (Test-Path $dir) {
        $matches = Get-ChildItem -Path $dir -File | Where-Object {
            ($_.Extension -ieq ".msi" -or $_.Extension -ieq ".exe") -and $_.Name -like "*$Version*"
        } | Sort-Object LastWriteTime -Descending
        $artifacts += $matches
    }
}
if ($artifacts.Count -eq 0) {
    $artifacts = @(Get-Item -Path $MsiPath)
}

$seenNames = @{}
$checksumLines = New-Object System.Collections.Generic.List[string]
foreach ($artifact in $artifacts) {
    $normalizedName = $artifact.Name -replace '\s+', '.'
    if ($seenNames.ContainsKey($normalizedName.ToLowerInvariant())) { continue }
    $seenNames[$normalizedName.ToLowerInvariant()] = $true
    $hash = (Get-FileHash -Path $artifact.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $checksumLines.Add("$hash  $normalizedName")
}

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$checksumBody = ($checksumLines -join "`n") + "`n"
$outChecksums = Join-Path (Split-Path -Parent $OutJson) "checksums.sha256"
$rootChecksums = Join-Path $Root "checksums.sha256"
foreach ($target in @($outChecksums, $rootChecksums)) {
    $part = "$target.part"
    [System.IO.File]::WriteAllText($part, $checksumBody, $utf8NoBom)
    Move-Item -Path $part -Destination $target -Force
}

Write-Host ""
Write-Host "Ready to upload to GitHub Release ($Tag):" -ForegroundColor Green
Write-Host "  1. $MsiPath"
Write-Host "  2. $OutJson"
Write-Host "  3. $outChecksums"
