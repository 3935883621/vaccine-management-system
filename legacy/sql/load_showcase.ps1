<#
.SYNOPSIS
在隔离库校验展示数据后，追加至 server.config.json 指定的业务库；不清空现有数据。
.EXAMPLE
.\sql\load_showcase.ps1
.EXAMPLE
.\sql\load_showcase.ps1 -ValidateOnly
#>
[CmdletBinding()]
param(
    [switch]$ValidateOnly,
    [string]$MySql = 'C:/Users/admin1/program/mysql_8/mysql-8.0.11-winx64/bin/mysql.exe'
)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$config = Get-Content -Raw -Encoding UTF8 (Join-Path $projectRoot 'server.config.json') | ConvertFrom-Json
$application = Get-Content -Raw -Encoding UTF8 (Join-Path $projectRoot 'backend/src/main/resources/application.yml')
$dbUser = [regex]::Match($application, '(?m)^    username:\s*(.+)$').Groups[1].Value.Trim()
$dbPassword = [regex]::Match($application, '(?m)^    password:\s*(.+)$').Groups[1].Value.Trim()
$savedPassword = $env:MYSQL_PWD
$testDb = 'vaccine_showcase_test_' + [Guid]::NewGuid().ToString('N')
$testDbCreated = $false
function Invoke-Database([string]$database, [string]$query) {
    $result = & $MySql "--host=$($config.database.host)" "--port=$($config.database.port)" "--user=$dbUser" `
        "--database=$database" --default-character-set=utf8mb4 --batch --skip-column-names "--execute=$query" 2>&1
    if ($LASTEXITCODE -ne 0) { throw ($result -join "`n") }
    return $result
}
function Read-Checks([string]$database) {
    $checks = @(Invoke-Database $database "source $($PSScriptRoot.Replace('\','/'))/05_showcase_checks.sql")
    if ($checks.Count -ne 11) { throw "Expected 11 invariant checks, got $($checks.Count)" }
    foreach ($check in $checks) {
        $columns = ([string]$check) -split "`t"
        if ($columns.Count -ne 2 -or $columns[1] -ne '0') { throw "Invariant check failed: $check" }
    }
    Write-Output "[$database] 11 consistency checks passed"
}
try {
    $env:MYSQL_PWD = $dbPassword
    Invoke-Database $config.database.name "CREATE DATABASE $testDb CHARACTER SET utf8mb4" | Out-Null
    $testDbCreated = $true
    $sqlPath = $PSScriptRoot.Replace('\','/')
    Invoke-Database $testDb "source $sqlPath/01_schema.sql" | Out-Null
    Invoke-Database $testDb "source $sqlPath/04_showcase_data.sql" | Out-Host
    Read-Checks $testDb
    $before = Invoke-Database $testDb 'SELECT COUNT(*) FROM appointment'
    Invoke-Database $testDb "source $sqlPath/04_showcase_data.sql" | Out-Host
    $after = Invoke-Database $testDb 'SELECT COUNT(*) FROM appointment'
    if ($before -ne $after -or $after -ne '264') { throw 'Seed repeatability check failed' }
    Write-Output 'Repeatability check passed: 264 appointments, second import changed no rows'
    if (-not $ValidateOnly) {
        Invoke-Database $config.database.name "source $sqlPath/04_showcase_data.sql" | Out-Host
        Read-Checks $config.database.name
        Write-Output "Showcase data is ready in $($config.database.name)"
    }
} finally {
    try {
        if ($testDbCreated -and $testDb -match '^vaccine_showcase_test_[a-f0-9]{32}$') {
            Invoke-Database $config.database.name "DROP DATABASE $testDb" | Out-Null
        }
    } finally { $env:MYSQL_PWD = $savedPassword }
}
