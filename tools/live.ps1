# Runs one real task against the Meta Model API with a simulated phone (needs META_API_KEY in .env).
# Usage: tools\live.ps1 "check my whatsapp"      $env:MODE='wonder' for Muse Wonder, 'auto' for auto.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'build\live'
New-Item -ItemType Directory -Force $out | Out-Null
$jar = Join-Path $root 'tools\lib\json.jar'
$src = @(Get-ChildItem (Join-Path $root 'android\src\com\navree\openmuse\core') -Filter *.java | % FullName) + (Join-Path $root 'tools\agent-cli\Live.java')
& javac -nowarn -encoding UTF-8 -d $out -cp $jar @src
if ($LASTEXITCODE -ne 0) { exit 1 }
Push-Location $root
& java -cp "$out;$jar" Live @args
Pop-Location
