$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$stage = Join-Path $root ".scratch\src-pkg\ptu-campus-1.5.2"
if (Test-Path $stage) { Remove-Item $stage -Recurse -Force }
New-Item -ItemType Directory -Force $stage | Out-Null

$files = @("README.md","CHANGELOG.md","LICENSE",".gitignore",".gitattributes","announcement.json",
           "build.gradle.kts","settings.gradle.kts","gradle.properties","gradlew","gradlew.bat",
           "keystore.properties.example")
foreach ($f in $files) {
  $p = Join-Path $root $f
  if (Test-Path $p) { Copy-Item $p (Join-Path $stage $f) -Force }
}

New-Item -ItemType Directory -Force (Join-Path $stage "app") | Out-Null
robocopy (Join-Path $root "app") (Join-Path $stage "app") /E /XD build .gradle keystore /XF *.apk *.aab *.dex *.jks *.keystore *.p12 /NFL /NDL /NJH /NJS /NP | Out-Null
if (Test-Path (Join-Path $stage "app\build")) { Remove-Item (Join-Path $stage "app\build") -Recurse -Force }

New-Item -ItemType Directory -Force (Join-Path $stage "gradle") | Out-Null
robocopy (Join-Path $root "gradle") (Join-Path $stage "gradle") /E /NFL /NDL /NJH /NJS /NP | Out-Null

foreach ($d in @("docs","screenshots",".github")) {
  $src = Join-Path $root $d
  if (-not (Test-Path $src)) { continue }
  $dst = Join-Path $stage $d
  New-Item -ItemType Directory -Force $dst | Out-Null
  robocopy $src $dst /E /NFL /NDL /NJH /NJS /NP | Out-Null
}

$sum = (Get-ChildItem $stage -Recurse -File | Measure-Object Length -Sum).Sum
Write-Host ("staged: {0} files, {1:N1} MB" -f (Get-ChildItem $stage -Recurse -File).Count, ($sum / 1MB))
Get-ChildItem $stage -Name | Out-String
