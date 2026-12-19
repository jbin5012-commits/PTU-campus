param(
  [Parameter(Mandatory=$true)][string]$Apk,
  [string]$OutDir = "$PSScriptRoot\out\jadx",
  [string]$Jadx = "jadx"
)
$ErrorActionPreference = "Stop"
if (!(Test-Path $Apk)) { Write-Error "apk not found: $Apk"; exit 1 }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
& $Jadx -d $OutDir --show-bad-code --threads-count 4 $Apk
if ($LASTEXITCODE -ne 0) { Write-Error "jadx failed"; exit 1 }
Write-Output "decompiled -> $OutDir"
