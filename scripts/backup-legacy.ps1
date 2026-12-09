[CmdletBinding()]
param([string]$LegacyDatabase='vaccine_db')
$ErrorActionPreference='Stop'
if($LegacyDatabase -notmatch '^[A-Za-z][A-Za-z0-9_]*$' -or $LegacyDatabase -eq 'vaccine_single_v13'){throw '仅允许备份命名明确的旧数据库'}
$root=Split-Path -Parent $PSScriptRoot
$runtime=[IO.Path]::GetFullPath((Join-Path $root '.runtime'))
if(-not $runtime.StartsWith($root+[IO.Path]::DirectorySeparatorChar)){throw '备份目录越界'}
New-Item -ItemType Directory -Force $runtime | Out-Null
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
$yaml=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'backend/src/main/resources/application.yml')
$dbUser=if($env:MYSQL_USER){$env:MYSQL_USER}else{[regex]::Match($yaml,'(?m)^    username: (.+)$').Groups[1].Value.Trim()}
$dbPassword=if($env:MYSQL_PASSWORD){$env:MYSQL_PASSWORD}else{[regex]::Match($yaml,'(?m)^    password: (.+)$').Groups[1].Value.Trim()}
$clientFile=Join-Path $runtime 'legacy-backup-client.cnf'
$escapedPassword=$dbPassword.Replace('\','\\').Replace('"','\"')
[IO.File]::WriteAllText($clientFile,"[client]`nuser=$dbUser`npassword=`"$escapedPassword`"`nhost=$($config.database.host)`nport=$($config.database.port)`ndefault-character-set=utf8mb4`n",[Text.UTF8Encoding]::new($false))
try {
    $mysql=(Get-Command mysql.exe -ErrorAction Stop).Source
    $dump=Join-Path (Split-Path -Parent $mysql) 'mysqldump.exe'
    $timestamp=Get-Date -Format 'yyyyMMdd-HHmmss'
    $backup=Join-Path $runtime "legacy-$LegacyDatabase-$timestamp.sql"
    & $dump "--defaults-extra-file=$clientFile" --single-transaction --routines --triggers --events --hex-blob "--result-file=$backup" $LegacyDatabase
    if($LASTEXITCODE -ne 0){throw '旧库备份失败'}
    $restoreDatabase='vaccine_backup_check_'+[Guid]::NewGuid().ToString('N')
    if($restoreDatabase -notmatch '^vaccine_backup_check_[a-f0-9]{32}$'){throw '恢复验证数据库名无效'}
    try {
        & $mysql "--defaults-extra-file=$clientFile" --execute="CREATE DATABASE ``$restoreDatabase`` CHARACTER SET utf8mb4"
        if($LASTEXITCODE -ne 0){throw '创建恢复验证库失败'}
        $sourceCommand='source '+$backup.Replace('\','/')
        & $mysql "--defaults-extra-file=$clientFile" "--database=$restoreDatabase" "--execute=$sourceCommand"
        if($LASTEXITCODE -ne 0){throw '备份恢复验证失败'}
        $restoreCounts=& $mysql "--defaults-extra-file=$clientFile" --batch --skip-column-names --execute="SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE TABLE_SCHEMA='$LegacyDatabase'),(SELECT COUNT(*) FROM information_schema.tables WHERE TABLE_SCHEMA='$restoreDatabase'),(SELECT COUNT(*) FROM ``$LegacyDatabase``.appointment),(SELECT COUNT(*) FROM ``$restoreDatabase``.appointment);"
        if($LASTEXITCODE -ne 0){throw '恢复后对账失败'}
        $counts=$restoreCounts -split "`t"
        if($counts.Count -ne 4 -or $counts[0] -ne $counts[1] -or $counts[2] -ne $counts[3]){throw '恢复库的表数或预约数与旧库不符'}
    } finally {
        & $mysql "--defaults-extra-file=$clientFile" --execute="DROP DATABASE IF EXISTS ``$restoreDatabase``"
    }
    $sql="SELECT VERSION() AS mysql_version; SELECT TABLE_NAME FROM information_schema.tables WHERE TABLE_SCHEMA='$LegacyDatabase' ORDER BY TABLE_NAME; SELECT TRIGGER_NAME FROM information_schema.triggers WHERE TRIGGER_SCHEMA='$LegacyDatabase'; SELECT COUNT(*) AS pending_appointments FROM ``$LegacyDatabase``.appointment WHERE status=1; SELECT SUM(quantity+locked_quantity) AS legacy_physical,SUM(locked_quantity) AS legacy_locked FROM ``$LegacyDatabase``.vaccine_stock;"
    $metadata=& $mysql "--defaults-extra-file=$clientFile" --batch --execute=$sql
    if($LASTEXITCODE -ne 0){throw '备份已生成，但旧库结构核查失败'}
    $report=Join-Path $runtime "legacy-preflight-$timestamp.txt"
    @("旧数据库：$LegacyDatabase","采样时间：$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')","旧库只读核查；不迁移或伪造财务事实。","隔离恢复验证通过；表数及预约数一致；验证库已清理。","备份文件：$backup","SHA256：$((Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash)","",$metadata) | Set-Content -LiteralPath $report -Encoding UTF8
    Write-Output "旧库备份与核查完成：$report"
} finally {
    if([IO.Path]::GetFullPath($clientFile).StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){Remove-Item -LiteralPath $clientFile -ErrorAction SilentlyContinue}
}
