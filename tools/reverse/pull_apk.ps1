param(
  [string]$Package = "com.newcapec.mobile.ncp",
  [string]$OutDir = "$PSScriptRoot\out\apk",
  [string]$Adb = "adb"
)
$ErrorActionPreference = "Stop"
$paths = & $Adb shell pm path $Package 2>$null
if ($LASTEXITCODE -ne 0 -or -not $paths) { Write-Error "device / package not found: $Package"; exit 1 }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$i = 0
foreach ($line in ($paths -split "`r?`n" | Where-Object { $_ -match '^package:' })) {
  $remote = $line.Trim().Substring(8)
  $name = if ($remote -match 'split_apks/(.+\.apk)$') { $Matches[1] } elseif ($remote -match '/([^/]+\.apk)$') { $Matches[1] } else { "split_$i.apk" }
  $local = Join-Path $OutDir $name
  & $Adb pull $remote $local | Out-Null
  $i++
  Write-Output "pulled $name  <- $remote"
}
Get-ChildItem $OutDir -Filter *.apk | Select-Object Name, Length | Format-Table -AutoSize
