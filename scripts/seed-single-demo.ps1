[CmdletBinding()]
param([string]$AdminPassword)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
$base="http://localhost:$($config.backend.port)/api"
$runtime=Join-Path $root '.runtime'
$accountsPath=Join-Path $runtime 'demo-accounts.json'
if(Test-Path -LiteralPath $accountsPath){Write-Output "演示账号已生成，避免重复造数。凭据文件：$accountsPath";exit 0}
if(-not $AdminPassword){
    $bootstrap=Get-Content -Raw -Encoding UTF8 (Join-Path $runtime 'bootstrap-admin.txt')
    $AdminPassword=[regex]::Match($bootstrap,'初始密码：([^\r\n]+)').Groups[1].Value
}
function Invoke-Api([string]$method,[string]$path,$body,[string]$token){
    $parameters=@{Method=$method;Uri="$base/$path";ContentType='application/json; charset=utf-8'}
    if($token){$parameters.Headers=@{Authorization="Bearer $token"}}
    if($null -ne $body){$parameters.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 10))}
    $response=Invoke-RestMethod @parameters
    if($response.code -ne 200){throw "接口失败：$path"}
    return $response.data
}
$admin=Invoke-Api POST 'auth/login' @{username='admin';password=$AdminPassword} ''
$suffix=Get-Date -Format 'MMddHHmmss'
$demoPassword='Demo-'+[Guid]::NewGuid().ToString('N').Substring(0,16)+'!'
$saved=@()
foreach($role in @('SCHEDULER','PURCHASER')){
    $username="demo_$($role.ToLower())_$suffix"
    Invoke-Api POST 'accounts' @{username=$username;password=$demoPassword;display_name="演示$role";role=$role} $admin.token | Out-Null
    $saved+=@{username=$username;password=$demoPassword;role=$role}
}
$saved+=@{username='admin';password=$AdminPassword;role='SUPER_ADMIN'}
$scheduler=Invoke-Api POST 'auth/login' @{username=$saved[0].username;password=$demoPassword} ''
$purchaser=Invoke-Api POST 'auth/login' @{username=$saved[1].username;password=$demoPassword} ''
$vaccine=Invoke-Api POST 'vaccines' @{name="虚构演示疫苗-$suffix";specification='虚构演示，1剂/支'} $admin.token
$staff=Invoke-Api POST 'staff' @{name="演示接种人员-$suffix";qualification_ref='虚构演示资格核验';training_ref='虚构演示培训核验'} $admin.token
$today=Get-Date
$receipt=Invoke-Api POST 'receipts' @{
    vaccine_id=$vaccine.vaccine_id;manufacturer='虚构演示生产企业';license_holder='虚构演示许可持有人';batch_no="DEMO-$suffix";service_category='NON_PROGRAM';expiry_date=$today.AddYears(1).ToString('yyyy-MM-dd');mode='PURCHASE';quantity=100;packaging='演示100支×1剂';unit_price='100.0000';other_amount='0.00';voucher_line="DEMO-RECEIPT-$suffix-1";source_cdc='虚构演示供货疾控机构';distributor='虚构演示配送单位';acceptance_ref='虚构演示验收记录';temperature_ref='虚构演示温度记录';settlement_ref='虚构演示结算单';received_at=$today.AddMinutes(-2).ToString('yyyy-MM-ddTHH:mm:ss')
} $purchaser.token
Invoke-Api PUT "batches/$($receipt.batch_id)/price" @{vaccine_fee='100.00';service_fee='20.00';price_region='虚构演示地区';price_basis='仅供课程演示，不是实际收费标准';price_valid_from=$today.AddDays(-1).ToString('yyyy-MM-dd');price_valid_to=$today.AddMonths(6).ToString('yyyy-MM-dd')} $admin.token | Out-Null
$start=$today.AddDays(1).Date.AddHours(9)
$shift=Invoke-Api POST 'shifts' @{staff_id=$staff.staff_id;batch_id=$receipt.batch_id;starts_at=$start.ToString('yyyy-MM-ddTHH:mm:ss');ends_at=$start.AddHours(1).ToString('yyyy-MM-ddTHH:mm:ss');capacity=20} $scheduler.token
Invoke-Api POST "shifts/$($shift.shift_id)/publish" @{} $scheduler.token | Out-Null
for($i=1;$i -le 5;$i++){
    $username="demo_resident_$suffix$i"
    Invoke-Api POST 'auth/register' @{username=$username;password=$demoPassword;name="虚构演示居民$i";birth_date='2000-01-01';phone='13800000000';document_type='PASSPORT';document_no="DEMO-$suffix-$i"} '' | Out-Null
    $resident=Invoke-Api POST 'auth/login' @{username=$username;password=$demoPassword} ''
    $appointment=Invoke-Api POST 'appointments' @{shift_id=$shift.shift_id;request_key=[Guid]::NewGuid().ToString();accept_payment_policy=$true;payment_policy='SIMULATED_20PCT_24H_V1'} $resident.token
    if($i -eq 5){Invoke-Api POST "appointments/$($appointment.appointment_id)/cancel" @{reason='虚构演示本人取消';expected_retained='0.00'} $resident.token | Out-Null}
    $saved+=@{username=$username;password=$demoPassword;role='RESIDENT'}
}
$saved | ConvertTo-Json | Set-Content -LiteralPath $accountsPath -Encoding UTF8
Write-Output "虚构演示数据已建立：100剂、容量20、5次预约、1人取消；当前实物100、预留20。账号凭据：$accountsPath"
