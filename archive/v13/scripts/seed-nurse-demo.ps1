[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$config=Get-Content -Raw -Encoding UTF8 (Join-Path $root 'server.config.json') | ConvertFrom-Json
if($config.database.name -ne 'vaccine_single_v13'){throw '仅支持本地单机构演示库'}
$accountsPath=Join-Path $root '.runtime/demo-accounts.json'
$saved=@(Get-Content -Raw -Encoding UTF8 -LiteralPath $accountsPath | ConvertFrom-Json)
function Invoke-NurseDemoApi([string]$method,[string]$path,$body,[string]$token){
    $parameters=@{Method=$method;Uri="http://localhost:$($config.backend.port)/api/$path";ContentType='application/json; charset=utf-8'}
    if($token){$parameters.Headers=@{Authorization="Bearer $token"}}
    if($null -ne $body){$parameters.Body=[Text.Encoding]::UTF8.GetBytes(($body|ConvertTo-Json -Depth 10))}
    $response=Invoke-RestMethod @parameters
    if($response.code -ne 200){throw "接口失败：$path"}
    return $response.data
}
if(($saved | Where-Object role -eq 'STAFF_MANAGER') -and ($saved | Where-Object role -eq 'NURSE')){Write-Output '护士演示身份已存在。';return}
$credentials=$saved | Where-Object role -eq 'SUPER_ADMIN' | Select-Object -First 1
$admin=Invoke-NurseDemoApi POST 'auth/login' @{username=$credentials.username;password=$credentials.password} ''
$suffix=Get-Date -Format 'MMddHHmmss'
$managerCredentials=$saved | Where-Object role -eq 'STAFF_MANAGER' | Select-Object -First 1
if(-not $managerCredentials){
    $managerCredentials=@{username="demo_nurse_manager_$suffix";password=('Demo-'+[Guid]::NewGuid().ToString('N')+'!');role='STAFF_MANAGER'}
    Invoke-NurseDemoApi POST 'accounts' @{username=$managerCredentials.username;password=$managerCredentials.password;display_name='虚构演示护士信息管理员';role='STAFF_MANAGER'} $admin.token | Out-Null
    $saved+= $managerCredentials
    $saved | ConvertTo-Json | Set-Content -LiteralPath $accountsPath -Encoding UTF8
}
if(-not ($saved | Where-Object role -eq 'NURSE')){
    $manager=Invoke-NurseDemoApi POST 'auth/login' @{username=$managerCredentials.username;password=$managerCredentials.password} ''
    $credentials=@{username="demo_nurse_$suffix";password=('Demo-'+[Guid]::NewGuid().ToString('N')+'!');role='NURSE'}
    Invoke-NurseDemoApi POST 'staff' @{username=$credentials.username;password=$credentials.password;name="虚构演示接种护士-$suffix";phone='13800000000';qualification_ref='虚构资格核验，仅供演示';training_ref='虚构培训核验，仅供演示'} $manager.token | Out-Null
    $saved+=$credentials
    $saved | ConvertTo-Json | Set-Content -LiteralPath $accountsPath -Encoding UTF8
}
Write-Output '已补充护士信息管理员与接种护士演示身份，凭据仅保存在.runtime/demo-accounts.json。'
