# Shared local-only database client. Dot-source, then always call Close-SimpleDb in finally.
$ErrorActionPreference='Stop'
$simpleRoot=Split-Path -Parent $PSScriptRoot
$simpleConfig=Get-Content -Raw (Join-Path $simpleRoot 'server.config.json') | ConvertFrom-Json
if($simpleConfig.database.name -ne 'vaccine_simple_v1' -or $simpleConfig.database.host -notin @('localhost','127.0.0.1') -or [int]$simpleConfig.database.port -ne 3306){throw '简化工具仅允许本机3306独立vaccine_simple_v1配置'}
$simpleYaml=Get-Content -Raw (Join-Path $simpleRoot 'backend/src/main/resources/application.yml')
$simpleUser=if($env:MYSQL_USER){$env:MYSQL_USER}else{[regex]::Match($simpleYaml,'(?m)^    username: (.+)$').Groups[1].Value.Trim()}
$simplePassword=if($env:MYSQL_PASSWORD){$env:MYSQL_PASSWORD}else{[regex]::Match($simpleYaml,'(?m)^    password: (.+)$').Groups[1].Value.Trim()}
$simpleRuntime=Join-Path $simpleRoot '.runtime/simple'
New-Item -ItemType Directory -Force $simpleRuntime | Out-Null
$simpleClient=Join-Path $simpleRuntime ('db-client-'+[Guid]::NewGuid().ToString('N')+'.cnf')
$simpleEscaped=$simplePassword.Replace('\','\\').Replace('"','\"')
[IO.File]::WriteAllText($simpleClient,"[client]`nuser=$simpleUser`npassword=`"$simpleEscaped`"`nhost=localhost`nport=3306`ndefault-character-set=utf8mb4`n",[Text.UTF8Encoding]::new($false))
function Query-SimpleDb([string]$Database,[string]$Sql){
    if($Database -notin @('vaccine_simple_v1','vaccine_single_v13') -and $Database -notmatch '^vaccine_simple_restore_[a-f0-9]{32}$'){throw '数据库不在工具白名单'}
    $rows=& mysql.exe "--defaults-extra-file=$simpleClient" "--database=$Database" --batch --skip-column-names --execute=$Sql
    if($LASTEXITCODE -ne 0){throw "数据库命令失败：$Database"};return $rows
}
function Close-SimpleDb { if(Test-Path -LiteralPath $simpleClient){Remove-Item -LiteralPath $simpleClient} }
