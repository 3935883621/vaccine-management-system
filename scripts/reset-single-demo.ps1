[CmdletBinding()]
param([switch]$Reset,[string]$AdminPassword)
$ErrorActionPreference='Stop'
if(-not $Reset){throw '此命令会清空本地当前业务数据，必须明确使用：.\scripts\reset-single-demo.ps1 -Reset'}
$root=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$runtime=[IO.Path]::GetFullPath((Join-Path $root '.runtime'))
if(-not $runtime.StartsWith($root+[IO.Path]::DirectorySeparatorChar)){throw '运行目录越界'}
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
if($config.database.name -ne 'vaccine_single_v13' -or $config.database.host -notin @('localhost','127.0.0.1') -or [int]$config.database.port -ne 3306){throw '仅允许重建本机3306端口的vaccine_single_v13，不操作旧库或远程数据库'}
$yaml=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'backend/src/main/resources/application.yml')
$resolvedYaml=[regex]::Replace($yaml,'\$\{([A-Z_]+):([^}]+)\}',{
    param($match)
    $value=[Environment]::GetEnvironmentVariable($match.Groups[1].Value)
    if([string]::IsNullOrEmpty($value)){$match.Groups[2].Value}else{$value}
})
$connection=[regex]::Match($resolvedYaml,'(?m)^    url: jdbc:mysql://([^/:]+):(\d+)/([^?\s]+)')
if(-not $connection.Success -or $connection.Groups[1].Value -notin @('localhost','127.0.0.1') -or $connection.Groups[2].Value -ne '3306' -or $connection.Groups[3].Value -ne 'vaccine_single_v13'){throw '后端有效数据源与演示库目标不匹配'}
$dbUser=if($env:MYSQL_USER){$env:MYSQL_USER}else{[regex]::Match($yaml,'(?m)^    username: (.+)$').Groups[1].Value.Trim()}
$dbPassword=if($env:MYSQL_PASSWORD){$env:MYSQL_PASSWORD}else{[regex]::Match($yaml,'(?m)^    password: (.+)$').Groups[1].Value.Trim()}
$accountsPath=Join-Path $runtime 'demo-accounts.json'
$adminUsername='admin'
if(Test-Path -LiteralPath $accountsPath){
    $saved=Get-Content -Raw -Encoding UTF8 -LiteralPath $accountsPath | ConvertFrom-Json
    $savedAdmin=$saved | Where-Object role -eq 'SUPER_ADMIN' | Select-Object -First 1
    if($savedAdmin){$adminUsername=$savedAdmin.username;if(-not $AdminPassword){$AdminPassword=$savedAdmin.password}}
}
if(-not $AdminPassword){$bootstrap=Get-Content -Raw -Encoding UTF8 (Join-Path $runtime 'bootstrap-admin.txt');$AdminPassword=[regex]::Match($bootstrap,'初始密码：([^\r\n]+)').Groups[1].Value}
$base="http://localhost:$($config.backend.port)/api"
$login=Invoke-RestMethod -Method Post -Uri "$base/auth/login" -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes((@{username=$adminUsername;password=$AdminPassword}|ConvertTo-Json)))
if($login.data.role -ne 'SUPER_ADMIN'){throw '需要当前唯一超管的有效登录凭据'}
$clock=Invoke-RestMethod -Uri "$base/demo-clock"
if(-not $clock.data.enabled){throw '重建演示数据需要启用VACCINE_DEMO_CLOCK_ENABLED'}
$mysql=(Get-Command mysql.exe -ErrorAction Stop).Source
$dump=Join-Path (Split-Path -Parent $mysql) 'mysqldump.exe'
$stamp=(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+[Guid]::NewGuid().ToString('N').Substring(0,8)
$backupDir=[IO.Path]::GetFullPath((Join-Path $runtime "demo-backups/$stamp"))
if(-not $backupDir.StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){throw '备份路径越界'}
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
$clientFile=Join-Path $runtime 'reset-demo-client.cnf'
$escapedPassword=$dbPassword.Replace('\','\\').Replace('"','\"')
[IO.File]::WriteAllText($clientFile,"[client]`nuser=$dbUser`npassword=`"$escapedPassword`"`nhost=$($config.database.host)`nport=$($config.database.port)`ndefault-character-set=utf8mb4`n",[Text.UTF8Encoding]::new($false))
$stopped=$false
$previousPassword=$env:VACCINE_DEMO_ADMIN_PASSWORD
$previousUsername=$env:VACCINE_DEMO_ADMIN_USERNAME
$previousMaven=$env:MAVEN_ARGS
$previousTaskPath=$env:PATH
function Query-Demo([string]$database,[string]$sql){
    $lines=& $mysql "--defaults-extra-file=$clientFile" "--database=$database" --batch --skip-column-names --execute=$sql
    if($LASTEXITCODE -ne 0){throw '演示数据库命令执行失败'}
    return $lines
}
try {
    $env:PATH="C:/Users/admin1/program/maven/3.10.0/bin;C:/Program Files/nodejs;$env:PATH";$env:MAVEN_ARGS='-o'
    & (Join-Path $root 'server.ps1') stop backend
    $stopped=$true
    $tables=@('user_account','resident','staff','vaccination_room','vaccine','vaccine_batch','stock_receipt','shift','appointment','charge_order','vaccination_record','inventory_transaction','money_transaction')
    $actual=@(Query-Demo 'vaccine_single_v13' "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() ORDER BY table_name")
    if(@(Compare-Object ($tables|Sort-Object) ($actual|Sort-Object)).Count -ne 0){throw '目标库不符合当前13表结构，拒绝清空'}
    if([long](Query-Demo 'vaccine_single_v13' "SELECT COUNT(*) FROM user_account WHERE role='SUPER_ADMIN' AND enabled=1") -ne 1){throw '唯一超管状态异常'}
    $countSql=($tables | ForEach-Object {"SELECT '$_',COUNT(*) FROM ``$_``;"}) -join "`n"
    $before=@(Query-Demo 'vaccine_single_v13' $countSql)
    $backup=Join-Path $backupDir 'vaccine_single_v13.sql'
    & $dump "--defaults-extra-file=$clientFile" --single-transaction --routines --triggers --events --hex-blob --set-gtid-purged=OFF --no-tablespaces "--result-file=$backup" vaccine_single_v13
    if($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $backup).Length -eq 0){throw '备份失败，未清空数据'}
    # Save runtime credentials and identity/institution material without printing their contents.
    $runtimeBackup=Join-Path $backupDir 'runtime-files'
    New-Item -ItemType Directory -Path $runtimeBackup | Out-Null
    Get-ChildItem -LiteralPath $runtime -File | Where-Object Name -ne 'reset-demo-client.cnf' | Copy-Item -Destination $runtimeBackup
    $restoreDatabase='vaccine_demo_restore_'+[Guid]::NewGuid().ToString('N')
    if($restoreDatabase -notmatch '^vaccine_demo_restore_[a-f0-9]{32}$'){throw '恢复验证库名称异常'}
    try {
        Query-Demo 'vaccine_single_v13' "CREATE DATABASE ``$restoreDatabase`` CHARACTER SET utf8mb4" | Out-Null
        Query-Demo $restoreDatabase ('source '+$backup.Replace('\','/')) | Out-Null
        $restored=@(Query-Demo $restoreDatabase $countSql)
        if(@(Compare-Object $before $restored).Count -ne 0){throw '备份恢复计数不匹配，未清空数据'}
    } finally {Query-Demo 'vaccine_single_v13' "DROP DATABASE IF EXISTS ``$restoreDatabase``" | Out-Null}
    $backupReport=@{database='vaccine_single_v13';backup=$backup;sha256=(Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash;restored_and_verified=$true;table_counts=$before;preserves=@('唯一超管及密码','机构配置','身份加密与去重密钥','旧库vaccine_db')}
    $backupReport | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $backupDir 'backup-report.json') -Encoding UTF8
    Write-Output "备份及隔离恢复验证完成：$backupDir"
    # Explicitly authorized reset. FK-safe order, a single transaction, and no DROP/TRUNCATE of the application database.
    $clear=@'
START TRANSACTION;
DELETE FROM money_transaction WHERE original_money_id IS NOT NULL;
DELETE FROM money_transaction;
DELETE FROM inventory_transaction;
DELETE FROM vaccination_record;
DELETE FROM charge_order;
DELETE FROM appointment;
DELETE FROM shift;
DELETE FROM vaccination_room;
DELETE FROM stock_receipt;
DELETE FROM vaccine_batch;
DELETE FROM staff;
DELETE FROM vaccine;
DELETE FROM resident;
DELETE FROM user_account WHERE role<>'SUPER_ADMIN';
UPDATE user_account SET token_version=token_version+1 WHERE role='SUPER_ADMIN';
COMMIT;
'@
    Query-Demo 'vaccine_single_v13' $clear | Out-Null
    foreach($name in @('demo-accounts.json','current-demo-manifest.json','single-check.json')){
        $liveFile=[IO.Path]::GetFullPath((Join-Path $runtime $name))
        if(-not $liveFile.StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){throw '运行文件路径越界'}
        if(Test-Path -LiteralPath $liveFile){Remove-Item -LiteralPath $liveFile}
    }
    & (Join-Path $root 'server.ps1') start backend
    $stopped=$false
    $ready=$false
    for($attempt=0;$attempt -lt 20;$attempt++){
        try{$ping=Invoke-RestMethod -Uri "$base/ping" -TimeoutSec 3;if($ping.code -eq 200){$ready=$true;break}}catch{}
        Start-Sleep -Seconds 1
    }
    if(-not $ready){throw '后端未准备完成，请查看.logs/backend.log'}
    $env:VACCINE_DEMO_ADMIN_USERNAME=$adminUsername;$env:VACCINE_DEMO_ADMIN_PASSWORD=$AdminPassword
    & node (Join-Path $PSScriptRoot 'seed-current-demo.cjs')
    if($LASTEXITCODE -ne 0){throw "演示数据构建失败；原数据可从${backupDir}恢复"}
    & (Join-Path $PSScriptRoot 'check-single.ps1')
    Write-Output "新版演示数据已重建；原数据备份：$backupDir"
} finally {
    if($stopped){& (Join-Path $root 'server.ps1') start backend}
    $env:VACCINE_DEMO_ADMIN_PASSWORD=$previousPassword;$env:VACCINE_DEMO_ADMIN_USERNAME=$previousUsername
    $env:MAVEN_ARGS=$previousMaven;$env:PATH=$previousTaskPath
    if([IO.Path]::GetFullPath($clientFile).StartsWith($runtime+[IO.Path]::DirectorySeparatorChar)){Remove-Item -LiteralPath $clientFile -ErrorAction SilentlyContinue}
}
