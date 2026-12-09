[CmdletBinding()]
param([string]$AdminPassword)
& (Join-Path $PSScriptRoot 'scripts/seed-single-demo.ps1') @PSBoundParameters
