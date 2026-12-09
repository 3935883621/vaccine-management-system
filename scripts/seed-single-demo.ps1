[CmdletBinding()]
param([string]$AdminPassword)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$runtime=Join-Path $root '.runtime'
$accountsPath=Join-Path $runtime 'demo-accounts.json'
if(Test-Path -LiteralPath $accountsPath){
    & (Join-Path $PSScriptRoot 'seed-nurse-demo.ps1')
    Write-Output '演示账号已存在，不重复造数；如需清空并重建当前版数据，请执行 .\scripts\reset-single-demo.ps1 -Reset。'
    return
}
if(-not $AdminPassword){
    $bootstrap=Get-Content -Raw -Encoding UTF8 (Join-Path $runtime 'bootstrap-admin.txt')
    $AdminPassword=[regex]::Match($bootstrap,'初始密码：([^\r\n]+)').Groups[1].Value
}
$previousPassword=$env:VACCINE_DEMO_ADMIN_PASSWORD
$previousUsername=$env:VACCINE_DEMO_ADMIN_USERNAME
try {
    $env:VACCINE_DEMO_ADMIN_USERNAME='admin'
    $env:VACCINE_DEMO_ADMIN_PASSWORD=$AdminPassword
    & node (Join-Path $PSScriptRoot 'seed-current-demo.cjs')
    if($LASTEXITCODE -ne 0){throw '当前版演示数据生成失败，请检查错误或使用显式备份重建命令'}
} finally {
    $env:VACCINE_DEMO_ADMIN_PASSWORD=$previousPassword
    $env:VACCINE_DEMO_ADMIN_USERNAME=$previousUsername
}
