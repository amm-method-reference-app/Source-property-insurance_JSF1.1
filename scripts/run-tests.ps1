# Compiles and runs the test suite. NOT RUN: no JDK, Ant or PostgreSQL is installed where this was written.
# -CoreOnly runs the database-free tests only. Database tests need config\pi.test.properties pointing at a
# local database whose name ends in _test and which holds the PI-DEMO-PG marker and the seeded demo data.
param(
    [switch]$CoreOnly,
    [string]$Config = 'config\pi.test.properties',
    [string]$JavaPath = 'java',
    [string]$AntPath = 'ant'
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
& $AntPath compile-tests
if ($LASTEXITCODE -ne 0) { throw 'compile-tests failed: please send back the first compiler error.' }
$cp = 'build\classes;build\test-classes;' + ((Get-ChildItem lib -Filter *.jar | ForEach-Object { $_.FullName }) -join ';')
if ($CoreOnly) {
    & $JavaPath -cp $cp demo.pi.tests.TestRunner core
} else {
    if (-not (Test-Path $Config)) { throw "No $Config." }
    & $JavaPath "-Dpi.config=$Config" -cp $cp demo.pi.tests.TestRunner
}
exit $LASTEXITCODE
