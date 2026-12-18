# Loads or deletes the synthetic demo data with demo.pi.seed.SeedMain. NOT RUN.
# The Java tool itself refuses a non-local URL, a database name other than pi_demo or *_test,
# a missing PI-DEMO-PG marker (after first load), a target that already holds customers, and
# asks you to type LOAD DEMO DATA or DELETE DEMO DATA.
# Usage: powershell -File scripts\seed.ps1 [-Action load|reset] [-Config config\pi.properties]
param(
    [ValidateSet('load', 'reset')][string]$Action = 'load',
    [string]$Config = 'config\pi.properties',
    [string]$JavaPath = 'java'
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
if (-not (Test-Path $Config)) { throw "No $Config. Copy config\pi.properties.example and fill in the local values." }
if (-not (Test-Path 'build\classes')) { throw 'build\classes is missing: run "ant compile" first.' }
$cp = 'build\classes;' + ((Get-ChildItem lib -Filter *.jar | ForEach-Object { $_.FullName }) -join ';')
& $JavaPath "-Dpi.config=$Config" -cp $cp demo.pi.seed.SeedMain $Action
exit $LASTEXITCODE
