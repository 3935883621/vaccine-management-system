[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
$env:JAVA_HOME=$config.backend.javaHome
$env:PATH="$(Join-Path $env:JAVA_HOME 'bin');$env:PATH"
$previous=$env:MYSQL_SINGLE_TEST
try {
    $env:MYSQL_SINGLE_TEST='true'
    Push-Location (Join-Path $root 'backend')
    try { & mvn.cmd -o clean test; if($LASTEXITCODE -ne 0){throw '后端验证失败'} } finally { Pop-Location }
    Push-Location (Join-Path $root 'frontend')
    try { & npm.cmd run build; if($LASTEXITCODE -ne 0){throw '前端构建失败'} } finally { Pop-Location }
} finally { $env:MYSQL_SINGLE_TEST=$previous }
