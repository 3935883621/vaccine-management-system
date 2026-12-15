[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$config=Get-Content -Raw (Join-Path $root 'server.config.json') | ConvertFrom-Json
if($config.database.name -ne 'vaccine_simple_v1'){throw '简化版测试入口要求明确配置vaccine_simple_v1'}
$env:JAVA_HOME=$config.backend.javaHome
$env:PATH="C:/Users/admin1/program/maven/3.10.0/bin;$(Join-Path $env:JAVA_HOME 'bin');$env:PATH"
$previous=$env:MYSQL_SIMPLE_TEST
try {
    $env:MYSQL_SIMPLE_TEST='true'
    Push-Location (Join-Path $root 'backend')
    try { & mvn.cmd -o clean test; if($LASTEXITCODE -ne 0){throw '简化版后端验证失败'} } finally { Pop-Location }
    Push-Location (Join-Path $root 'frontend')
    try { & npm.cmd run build; if($LASTEXITCODE -ne 0){throw '前端构建失败'} } finally { Pop-Location }
} finally { $env:MYSQL_SIMPLE_TEST=$previous }
