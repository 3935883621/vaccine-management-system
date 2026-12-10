[CmdletBinding()]
param([switch]$KeepStopped)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
if($config.database.name -ne 'vaccine_single_v13' -or $config.database.host -notin @('localhost','127.0.0.1') -or [int]$config.database.port -ne 3306){throw '仅备份本机当前业务库'}
$runtime=[IO.Path]::GetFullPath((Join-Path $root '.runtime'))
$backupDir=[IO.Path]::GetFullPath((Join-Path $runtime ('upgrade-backups/'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8))))
if(-not $backupDir.StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){throw '备份路径越界'}
New-Item -ItemType Directory -Path $backupDir -Force | Out-Null
$yaml=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'backend/src/main/resources/application.yml')
$dbUser=if($env:MYSQL_USER){$env:MYSQL_USER}else{[regex]::Match($yaml,'(?m)^    username: (.+)$').Groups[1].Value.Trim()}
$dbPassword=if($env:MYSQL_PASSWORD){$env:MYSQL_PASSWORD}else{[regex]::Match($yaml,'(?m)^    password: (.+)$').Groups[1].Value.Trim()}
$clientFile=Join-Path $runtime 'upgrade-backup-client.cnf'
$escapedPassword=$dbPassword.Replace('\','\\').Replace('"','\"')
[IO.File]::WriteAllText($clientFile,"[client]`nuser=$dbUser`npassword=`"$escapedPassword`"`nhost=localhost`nport=3306`ndefault-character-set=utf8mb4`n",[Text.UTF8Encoding]::new($false))
$mysql=(Get-Command mysql.exe -ErrorAction Stop).Source
$dump=Join-Path (Split-Path -Parent $mysql) 'mysqldump.exe'
function Query-Backup([string]$database,[string]$sql){$output=& $mysql "--defaults-extra-file=$clientFile" "--database=$database" --batch --skip-column-names --execute=$sql;if($LASTEXITCODE -ne 0){throw '备份数据库操作失败'};return $output}
try {
    & (Join-Path $root 'server.ps1') stop backend
    $tables=@(Query-Backup 'vaccine_single_v13' 'SHOW TABLES')
    if($tables.Count -notin @(12,13) -or @($tables | Where-Object {$_ -notmatch '^[a-z_]+$'}).Count){throw '目标库表结构异常，停止升级'}
    $countSql=($tables|ForEach-Object {"SELECT '$_',COUNT(*) FROM ``$_``;"}) -join "`n"
    $before=@(Query-Backup 'vaccine_single_v13' $countSql)
    $backup=Join-Path $backupDir 'vaccine_single_v13.sql'
    & $dump "--defaults-extra-file=$clientFile" --single-transaction --routines --triggers --events --hex-blob --set-gtid-purged=OFF --no-tablespaces "--result-file=$backup" vaccine_single_v13
    if($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $backup).Length -eq 0){throw '导出失败，停止升级'}
    $files=Join-Path $backupDir 'runtime-files';New-Item -ItemType Directory -Path $files | Out-Null
    Get-ChildItem -LiteralPath $runtime -File | Where-Object Name -ne 'upgrade-backup-client.cnf' | Copy-Item -Destination $files
    $checkDb='vaccine_upgrade_check_'+[Guid]::NewGuid().ToString('N')
    if($checkDb -notmatch '^vaccine_upgrade_check_[a-f0-9]{32}$'){throw '验证库名异常'}
    try {
        Query-Backup 'vaccine_single_v13' "CREATE DATABASE ``$checkDb`` CHARACTER SET utf8mb4" | Out-Null
        Query-Backup $checkDb ('source '+$backup.Replace('\','/')) | Out-Null
        if(@(Compare-Object $before @(Query-Backup $checkDb $countSql)).Count){throw '隔离恢复计数不一致，停止升级'}
    } finally {Query-Backup 'vaccine_single_v13' "DROP DATABASE IF EXISTS ``$checkDb``" | Out-Null}
    @{database='vaccine_single_v13';backup=$backup;sha256=(Get-FileHash -LiteralPath $backup).Hash;restored_and_verified=$true;table_counts=$before} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $backupDir 'backup-report.json') -Encoding UTF8
    Write-Output "升级前备份和隔离恢复核对通过：$backupDir"
    if(-not $KeepStopped){& (Join-Path $root 'server.ps1') start backend}
} finally {if([IO.Path]::GetFullPath($clientFile).StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){Remove-Item -LiteralPath $clientFile -ErrorAction SilentlyContinue}}
