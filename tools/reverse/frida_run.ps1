param(
  [Parameter(Mandatory=$true)][string]$Package,
  [Parameter(Mandatory=$true)][string]$Script,
  [switch]$Spawn,
  [string]$OutLog = "$PSScriptRoot\out\frida.log",
  [string]$Frida = "frida"
)
$ErrorActionPreference = "Stop"
if (!(Test-Path $Script)) { Write-Error "script not found: $Script"; exit 1 }
New-Item -ItemType Directory -Force -Path (Split-Path $OutLog) | Out-Null
Write-Output "frida log -> $OutLog  (Ctrl+C to stop)"
if ($Spawn) {
  & $Frida -U -f $Package -l $Script --no-pause -o $OutLog
} else {
  & $Frida -U -n $Package -l $Script -o $OutLog
}
