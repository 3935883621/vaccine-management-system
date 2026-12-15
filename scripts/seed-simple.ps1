[CmdletBinding()]
param([string]$AdminPassword)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$cfg=Get-Content -Raw (Join-Path $root 'server.config.json') | ConvertFrom-Json
if($cfg.database.name -ne 'vaccine_simple_v1' -or $cfg.database.host -notin @('localhost','127.0.0.1') -or $cfg.database.port -ne 3306){throw '仅支持明确配置的本机简化库'}
$manifest=Join-Path $root '.runtime/simple/manifest.json'
if(Test-Path $manifest){$saved=Get-Content $manifest -Raw | ConvertFrom-Json;if($saved.state -eq 'READY'){Write-Output '简化版演示数据已存在，不重复造数；重建请显式使用reset-simple-demo.ps1 -Reset。';return}}
& (Join-Path $root 'server.ps1') stop backend
$env:JAVA_HOME=$cfg.backend.javaHome;$env:PATH="C:/Users/admin1/program/maven/3.10.0/bin;$(Join-Path $env:JAVA_HOME 'bin');$env:PATH"
$previous=$env:VACCINE_SIMPLE_SEED;$previousPassword=$env:VACCINE_SIMPLE_ADMIN_PASSWORD;$previousMaven=$env:MAVEN_ARGS
try {
    $env:VACCINE_SIMPLE_SEED='true';$env:VACCINE_SIMPLE_ADMIN_PASSWORD=$AdminPassword;$env:MAVEN_ARGS='-o'
    Push-Location (Join-Path $root 'backend')
    try { & mvn.cmd -o '-Dtest=SimpleDemoSeedTool' test;if($LASTEXITCODE -ne 0){throw '演示构造失败，保留现场，不清理已有库'} } finally {Pop-Location}
    & (Join-Path $PSScriptRoot 'check-simple.ps1')
    & (Join-Path $root 'server.ps1') start all
} finally {$env:VACCINE_SIMPLE_SEED=$previous;$env:VACCINE_SIMPLE_ADMIN_PASSWORD=$previousPassword;$env:MAVEN_ARGS=$previousMaven}
