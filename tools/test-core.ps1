# Compiles the pure-Java agent core with the desktop org.json and runs the offline tests.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'build\test-core'
Remove-Item -Recurse -Force $out -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $out | Out-Null
$jar = Join-Path $root 'tools\lib\json.jar'
$src = @(Get-ChildItem (Join-Path $root 'android\src\com\navree\openmuse\core') -Filter *.java | % FullName) + (Join-Path $root 'tools\agent-cli\AgentTest.java')
& javac -nowarn -encoding UTF-8 -d $out -cp $jar @src
if ($LASTEXITCODE -ne 0) { exit 1 }
& java -cp "$out;$jar" AgentTest
exit $LASTEXITCODE
