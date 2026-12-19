param(
  [Parameter(Mandatory=$true)][string]$SrcDir,
  [string]$OutFile = "$PSScriptRoot\out\endpoints.txt"
)
$ErrorActionPreference = "Stop"
if (!(Test-Path $SrcDir)) { Write-Error "src dir not found: $SrcDir"; exit 1 }
New-Item -ItemType Directory -Force -Path (Split-Path $OutFile) | Out-Null
$files = Get-ChildItem $SrcDir -Recurse -File -Include *.java, *.kt, *.xml, *.json, *.smali -ErrorAction SilentlyContinue

$urls = @{}
$keys = @{}
foreach ($f in $files) {
  $t = Get-Content $f.FullName -Raw -ErrorAction SilentlyContinue
  if (-not $t) { continue }
  foreach ($m in [regex]::Matches($t, 'https?://[A-Za-z0-9._~:/?#\[\]@!$&''()*+,;=%-]+')) {
    $u = $m.Value.TrimEnd('"', "'", ',', ';', ')', ']')
    if (-not $urls.ContainsKey($u)) { $urls[$u] = $f.FullName }
  }
  foreach ($m in [regex]::Matches($t, '(?i)["'']([a-z0-9_]*(?:appkey|app_key|appsecret|app_secret|secret|sign_?key|aes_?key|private_?key|access_?token|api_?key)[a-z0-9_]*)["'']\s*[,:=]\s*["'']([^"'']{6,120})["'']')) {
    $k = $m.Groups[1].Value + ' = ' + $m.Groups[2].Value
    if (-not $keys.ContainsKey($k)) { $keys[$k] = $f.FullName }
  }
}

$sb = New-Object System.Collections.Generic.List[string]
$sb.Add("# endpoints (" + $urls.Count + ")")
$urls.GetEnumerator() | Sort-Object Name | ForEach-Object { $sb.Add($_.Name + "    # " + $_.Value) }
$sb.Add("")
$sb.Add("# key candidates (" + $keys.Count + ")")
$keys.GetEnumerator() | Sort-Object Name | ForEach-Object { $sb.Add($_.Name + "    # " + $_.Value) }
Set-Content -Path $OutFile -Value $sb -Encoding UTF8
Write-Output "urls=$($urls.Count) keys=$($keys.Count) -> $OutFile"
