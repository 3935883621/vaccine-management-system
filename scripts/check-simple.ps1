[CmdletBinding()]
param()
. (Join-Path $PSScriptRoot 'simple-db.ps1')
try {
    $sql=@'
SELECT 'tables',COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE();
SELECT 'foreign_keys',COUNT(*) FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND referenced_table_name IS NOT NULL;
SELECT 'triggers',COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE();
SELECT 'enabled_admins',COUNT(*) FROM user_account WHERE role='SUPER_ADMIN' AND enabled=1;
SELECT 'admins',COUNT(*) FROM user_account WHERE role='SUPER_ADMIN';
SELECT 'old_roles',COUNT(*) FROM user_account WHERE role NOT IN ('SUPER_ADMIN','SCHEDULER','WAREHOUSE_ADMIN','NURSE','RESIDENT');
SELECT 'role_reference_mismatches',
 (SELECT COUNT(*) FROM nurse n JOIN user_account u ON u.user_id=n.user_id WHERE u.role<>'NURSE')+
 (SELECT COUNT(*) FROM resident r JOIN user_account u ON u.user_id=r.user_id WHERE u.role<>'RESIDENT')+
 (SELECT COUNT(*) FROM vaccine v JOIN user_account u ON u.user_id=v.warehouse_user_id WHERE u.role NOT IN ('WAREHOUSE_ADMIN','SUPER_ADMIN'))+
 (SELECT COUNT(*) FROM stock_receipt r JOIN user_account u ON u.user_id=r.warehouse_user_id WHERE u.role NOT IN ('WAREHOUSE_ADMIN','SUPER_ADMIN'))+
 (SELECT COUNT(*) FROM shift s JOIN user_account u ON u.user_id=s.scheduler_user_id WHERE u.role NOT IN ('SCHEDULER','SUPER_ADMIN'))+
 (SELECT COUNT(*) FROM shift s JOIN user_account u ON u.user_id=s.closed_by_user_id WHERE u.role NOT IN ('SCHEDULER','SUPER_ADMIN'))+
 (SELECT COUNT(*) FROM user_account a JOIN user_account u ON u.user_id=a.created_by_user_id WHERE u.role<>'SUPER_ADMIN');
SELECT 'physical_mismatches',COUNT(*) FROM vaccine v WHERE physical_quantity<>COALESCE((SELECT SUM(quantity) FROM stock_receipt r WHERE r.vaccine_id=v.vaccine_id),0)-(SELECT COUNT(*) FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE s.vaccine_id=v.vaccine_id AND a.status='COMPLETED');
SELECT 'reserved_mismatches',COUNT(*) FROM vaccine v WHERE reserved_quantity<0 OR physical_quantity<reserved_quantity OR reserved_quantity<>COALESCE((SELECT SUM(s.capacity-(SELECT COUNT(*) FROM appointment a WHERE a.shift_id=s.shift_id AND a.status='COMPLETED')) FROM shift s WHERE s.vaccine_id=v.vaccine_id AND s.status='PUBLISHED'),0);
SELECT 'time_overlap_mismatches',COUNT(*) FROM shift a JOIN shift b ON a.shift_id<b.shift_id AND a.room_id=b.room_id AND a.status IN ('PUBLISHED','ENDED') AND b.status IN ('PUBLISHED','ENDED') AND a.starts_at<b.ends_at AND a.ends_at>b.starts_at;
SELECT 'nurse_overlap_mismatches',COUNT(*) FROM shift a JOIN shift b ON a.shift_id<b.shift_id AND a.nurse_id=b.nurse_id AND a.status IN ('PUBLISHED','ENDED') AND b.status IN ('PUBLISHED','ENDED') AND a.starts_at<b.ends_at AND a.ends_at>b.starts_at;
SELECT 'room_mismatches',COUNT(*) FROM shift s JOIN vaccination_room r ON r.room_id=s.room_id WHERE s.status='PUBLISHED' AND (r.enabled=0 OR s.capacity>r.max_shift_capacity OR s.room_name_snapshot IS NULL);
SELECT 'completion_mismatches',COUNT(*) FROM appointment a JOIN shift s ON s.shift_id=a.shift_id WHERE a.status='COMPLETED' AND (a.precheck_result<>'PASS' OR a.actual_time IS NULL OR a.actual_time<s.starts_at OR a.actual_time>=s.ends_at OR a.trace_code IS NULL OR a.nurse_name_snapshot IS NULL);
SELECT 'no_show_mismatches',COUNT(*) FROM appointment WHERE status='NO_SHOW' AND (registration_history IS NULL OR JSON_CONTAINS(registration_history,JSON_OBJECT('operation','NURSE_CONFIRMED_NO_SHOW','operator_role','NURSE'))=0);
SELECT 'accounts',COUNT(*) FROM user_account;
SELECT 'appointments',COUNT(*) FROM appointment;
SELECT 'physical_quantity',COALESCE(SUM(physical_quantity),0) FROM vaccine;
SELECT 'reserved_quantity',COALESCE(SUM(reserved_quantity),0) FROM vaccine;
'@
    $result=[ordered]@{database='vaccine_simple_v1'}
    foreach($line in @(Query-SimpleDb 'vaccine_simple_v1' $sql)){$parts=$line -split "`t";$result[$parts[0]]=[long]$parts[1]}
    if($result.tables -ne 8 -or $result.foreign_keys -ne 13 -or $result.triggers -ne 0 -or $result.admins -ne 1 -or $result.enabled_admins -ne 1){throw '结构或超管数量不符合简化方案'}
    foreach($key in @('old_roles','role_reference_mismatches','physical_mismatches','reserved_mismatches','time_overlap_mismatches','nurse_overlap_mismatches','room_mismatches','completion_mismatches','no_show_mismatches')){if($result[$key] -ne 0){throw "对账失败：$key"}}
    $result | ConvertTo-Json | Set-Content (Join-Path $simpleRuntime 'check.json') -Encoding UTF8
    $result | ConvertTo-Json -Compress
} finally {Close-SimpleDb}
