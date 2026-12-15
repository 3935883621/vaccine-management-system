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
SELECT 'room_reference_mismatches',COUNT(*) FROM shift s LEFT JOIN vaccination_room r ON r.room_id=s.room_id WHERE r.room_id IS NULL OR (s.status<>'DRAFT' AND (s.room_code_snapshot IS NULL OR s.room_name_snapshot IS NULL OR s.room_location_snapshot IS NULL));
SELECT 'room_overlap_mismatches',COUNT(*) FROM shift a JOIN shift b ON a.shift_id<b.shift_id AND a.room_id=b.room_id AND a.status IN ('PUBLISHED','ENDED') AND b.status IN ('PUBLISHED','ENDED') AND a.starts_at<b.ends_at AND a.ends_at>b.starts_at;
SELECT 'nurse_overlap_mismatches',COUNT(*) FROM shift a JOIN shift b ON a.shift_id<b.shift_id AND a.staff_id=b.staff_id AND a.status IN ('PUBLISHED','ENDED') AND b.status IN ('PUBLISHED','ENDED') AND a.starts_at<b.ends_at AND a.ends_at>b.starts_at;
SELECT 'room_capacity_mismatches',COUNT(*) FROM shift s JOIN vaccination_room r ON r.room_id=s.room_id WHERE s.status='PUBLISHED' AND r.max_shift_capacity IS NOT NULL AND (r.enabled<>1 OR s.capacity>r.max_shift_capacity);
SELECT 'rooms_pending_configuration',COUNT(*) FROM vaccination_room WHERE max_shift_capacity IS NULL;
SELECT 'expired_payment_mismatches',COUNT(*) FROM appointment a LEFT JOIN charge_order c ON c.appointment_id=a.appointment_id WHERE a.status='PAYMENT_EXPIRED' AND (c.charge_id IS NULL OR c.status<>'VOID' OR c.final_receivable<>0 OR c.updated_source<>'SYSTEM_TIMEOUT' OR a.operator_id IS NOT NULL OR EXISTS(SELECT 1 FROM money_transaction m WHERE m.charge_id=c.charge_id));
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
    if($result.table_count -ne 13 -or $result.trigger_count -ne 0 -or $result.super_admin_count -ne 1 -or $result.enabled_super_admin_count -ne 1 -or $result.inventory_mismatches -ne 0 -or $result.reservation_mismatches -ne 0 -or $result.charge_money_mismatches -ne 0 -or $result.room_reference_mismatches -ne 0 -or $result.room_overlap_mismatches -ne 0 -or $result.nurse_overlap_mismatches -ne 0 -or $result.room_capacity_mismatches -ne 0 -or $result.expired_payment_mismatches -ne 0){throw '结构、超管、接种室、过期状态或库存金额对账存在不一致'}
    $result | ConvertTo-Json -Compress
} finally {Remove-Item -LiteralPath $clientFile -ErrorAction SilentlyContinue}
