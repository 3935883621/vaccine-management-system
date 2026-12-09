[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
$database=$config.database.name
if($database -ne 'vaccine_single_v13'){throw '此核查脚本仅针对vaccine_single_v13独立新库'}
$yaml=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'backend/src/main/resources/application.yml')
$dbUser=if($env:MYSQL_USER){$env:MYSQL_USER}else{[regex]::Match($yaml,'(?m)^    username: (.+)$').Groups[1].Value.Trim()}
$dbPassword=if($env:MYSQL_PASSWORD){$env:MYSQL_PASSWORD}else{[regex]::Match($yaml,'(?m)^    password: (.+)$').Groups[1].Value.Trim()}
$runtime=Join-Path $root '.runtime'
$clientFile=Join-Path $runtime 'single-check-client.cnf'
$escapedPassword=$dbPassword.Replace('\','\\').Replace('"','\"')
[IO.File]::WriteAllText($clientFile,"[client]`nuser=$dbUser`npassword=`"$escapedPassword`"`nhost=$($config.database.host)`nport=$($config.database.port)`ndefault-character-set=utf8mb4`n",[Text.UTF8Encoding]::new($false))
try {
    $sql=@'
SELECT 'table_count',COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE();
SELECT 'trigger_count',COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE();
SELECT 'super_admin_count',COUNT(*) FROM user_account WHERE role='SUPER_ADMIN';
SELECT 'enabled_super_admin_count',COUNT(*) FROM user_account WHERE role='SUPER_ADMIN' AND enabled=1;
SELECT 'inventory_mismatches',COUNT(*) FROM vaccine_batch b WHERE b.physical_quantity<>COALESCE((SELECT SUM(CASE WHEN t.type='RECEIPT' THEN t.quantity ELSE -t.quantity END) FROM inventory_transaction t WHERE t.batch_id=b.batch_id),0) OR b.reserved_quantity<0 OR b.reserved_quantity>b.physical_quantity;
SELECT 'reservation_mismatches',COUNT(*) FROM vaccine_batch b WHERE b.reserved_quantity<>COALESCE((SELECT SUM(s.capacity-(SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status='COMPLETED')) FROM shift s WHERE s.batch_id=b.batch_id AND s.status='PUBLISHED'),0);
SELECT 'charge_money_mismatches',COUNT(*) FROM (
 SELECT c.*,COALESCE((SELECT SUM(m.amount) FROM money_transaction m WHERE m.charge_id=c.charge_id AND m.type IN ('PREPAYMENT','COLLECTION')),0) collected,
 COALESCE((SELECT SUM(m.amount) FROM money_transaction m WHERE m.charge_id=c.charge_id AND m.type IN ('PREPAY_REFUND','REFUND')),0) refunded FROM charge_order c
) q WHERE (q.status IN ('PAID','REFUND_PENDING') AND q.receivable<>q.collected)
 OR (q.status='REFUNDED' AND (q.collected<=0 OR q.collected<>q.refunded))
 OR (q.status='PREPAID' AND q.collected<>q.prepayment_amount)
 OR (q.status='PREPAY_PENDING' AND q.collected<>0)
 OR (q.status='RETAINED' AND (q.collected-q.refunded<>q.retained_amount OR q.retained_amount>q.prepayment_amount OR q.final_receivable<>q.retained_amount))
 OR (q.status='FREE' AND EXISTS(SELECT 1 FROM money_transaction m WHERE m.charge_id=q.charge_id));
SELECT 'physical_quantity',COALESCE(SUM(physical_quantity),0) FROM vaccine_batch;
SELECT 'reserved_quantity',COALESCE(SUM(reserved_quantity),0) FROM vaccine_batch;
SELECT 'booked_count',COUNT(*) FROM appointment WHERE status='BOOKED';
SELECT 'resident_cancelled_count',COUNT(*) FROM appointment WHERE status='RESIDENT_CANCELLED';
'@
    $lines=& mysql.exe "--defaults-extra-file=$clientFile" "--database=$database" --batch --skip-column-names --execute=$sql
    if($LASTEXITCODE -ne 0){throw '新库只读核查失败'}
    $result=[ordered]@{database=$database;sampled_at=(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')}
    foreach($line in $lines){$parts=$line -split "`t";$result[$parts[0]]=[long]$parts[1]}
    $result | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtime 'single-check.json') -Encoding UTF8
    if($result.table_count -ne 12 -or $result.trigger_count -ne 0 -or $result.super_admin_count -ne 1 -or $result.enabled_super_admin_count -ne 1 -or $result.inventory_mismatches -ne 0 -or $result.reservation_mismatches -ne 0 -or $result.charge_money_mismatches -ne 0){throw '新库结构、唯一超管或库存/金额对账存在不一致'}
    $result | ConvertTo-Json -Compress
} finally {Remove-Item -LiteralPath $clientFile -ErrorAction SilentlyContinue}
