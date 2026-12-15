[CmdletBinding()]
param([ValidateSet('vaccine_simple_v1','vaccine_single_v13')][string]$Database='vaccine_simple_v1',[switch]$KeepStopped)
. (Join-Path $PSScriptRoot 'simple-db.ps1')
try {
    & (Join-Path $simpleRoot 'server.ps1') stop backend
    $tables=@(Query-SimpleDb $Database 'SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name')
    if($tables.Count -eq 0){throw '目标库无业务表，拒绝生成空备份'}
    foreach($table in $tables){if($table -notmatch '^[a-z_]+$'){throw '表名不符合备份白名单格式'}}
    $sql=($tables | ForEach-Object {"SELECT '$_',COUNT(*) FROM ``$_``;"}) -join "`n"
    $before=@(Query-SimpleDb $Database $sql)
    $stamp=(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
    $backupDir=Join-Path $simpleRuntime "backups/$Database-$stamp"
    New-Item -ItemType Directory -Force $backupDir | Out-Null
    $dump=Join-Path (Split-Path (Get-Command mysql.exe).Source) 'mysqldump.exe'
    $backup=Join-Path $backupDir 'database.sql'
    & $dump "--defaults-extra-file=$simpleClient" --single-transaction --routines --triggers --events --hex-blob --set-gtid-purged=OFF --no-tablespaces "--result-file=$backup" $Database
    if($LASTEXITCODE -ne 0 -or (Get-Item $backup).Length -eq 0){throw '导出失败'}
    $files=Join-Path $backupDir 'runtime-files';New-Item -ItemType Directory $files | Out-Null
    Get-ChildItem (Join-Path $simpleRoot '.runtime') -File | Copy-Item -Destination $files
    $current=Join-Path $backupDir 'simple-runtime-files';New-Item -ItemType Directory $current | Out-Null
    Get-ChildItem $simpleRuntime -File | Where-Object Name -notlike 'db-client-*' | Copy-Item -Destination $current
    $restore='vaccine_simple_restore_'+[Guid]::NewGuid().ToString('N')
    try {
        Query-SimpleDb $Database "CREATE DATABASE ``$restore`` CHARACTER SET utf8mb4" | Out-Null
        Query-SimpleDb $restore ('source '+$backup.Replace('\','/')) | Out-Null
        if(@(Compare-Object $before @(Query-SimpleDb $restore $sql)).Count){throw '隔离恢复计数不一致'}
    } finally {Query-SimpleDb $Database "DROP DATABASE IF EXISTS ``$restore``" | Out-Null}
    @{database=$Database;backup=$backup;sha256=(Get-FileHash $backup).Hash;restored_and_verified=$true;table_counts=$before} | ConvertTo-Json -Depth 5 | Set-Content (Join-Path $backupDir 'backup-report.json') -Encoding UTF8
    Write-Output "备份及隔离恢复验证通过：$backupDir"
    if(-not $KeepStopped){& (Join-Path $simpleRoot 'server.ps1') start backend}
} finally {Close-SimpleDb}
