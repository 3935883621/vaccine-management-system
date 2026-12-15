[CmdletBinding()]
param([string]$AdminPassword)
& (Join-Path $PSScriptRoot 'scripts/seed-simple.ps1') @PSBoundParameters
