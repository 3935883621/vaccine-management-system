[CmdletBinding()]
param([switch]$Reset,[string]$AdminPassword)
$ErrorActionPreference='Stop'
if(-not $Reset){throw '须显式传入-Reset才清理简化版演示业务数据'}
& (Join-Path $PSScriptRoot 'backup-simple.ps1') -Database vaccine_simple_v1 -KeepStopped
. (Join-Path $PSScriptRoot 'simple-db.ps1')
try {
    $tables=@(Query-SimpleDb 'vaccine_simple_v1' 'SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name')
    if(@(Compare-Object ($tables | Sort-Object) (@('user_account','resident','nurse','vaccine','stock_receipt','shift','appointment','vaccination_room') | Sort-Object)).Count){throw '简化库不是八表，拒绝清理'}
    Query-SimpleDb 'vaccine_simple_v1' "START TRANSACTION;DELETE FROM appointment;DELETE FROM shift;DELETE FROM vaccination_room;DELETE FROM stock_receipt;DELETE FROM vaccine;DELETE FROM nurse;DELETE FROM resident;DELETE FROM user_account WHERE role<>'SUPER_ADMIN';UPDATE user_account SET token_version=token_version+1 WHERE role='SUPER_ADMIN';COMMIT;" | Out-Null
    foreach($file in @('manifest.json','room-demo-manifest.json')){$manifest=Join-Path $simpleRuntime $file;if(Test-Path $manifest){Remove-Item -LiteralPath $manifest}}
} finally {Close-SimpleDb}
& (Join-Path $PSScriptRoot 'seed-simple.ps1') -AdminPassword $AdminPassword
