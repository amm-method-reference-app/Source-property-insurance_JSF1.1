# Backs up or restores the local demo database with pg_dump / pg_restore (custom format). NOT RUN.
# Restore drops nothing by itself: it restores into an EMPTY database you created, and asks for a typed phrase.
param(
    [ValidateSet('backup', 'restore')][string]$Action = 'backup',
    [string]$Database = 'pi_demo',
    [string]$User = 'pi_app',
    [string]$File = '',
    [string]$BinDir = ''
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
if ($Database -ne 'pi_demo' -and -not $Database.EndsWith('_test')) { throw "Refusing: $Database is not a demo database name." }
$dump = if ($BinDir) { Join-Path $BinDir 'pg_dump.exe' } else { 'pg_dump' }
$restore = if ($BinDir) { Join-Path $BinDir 'pg_restore.exe' } else { 'pg_restore' }
New-Item -ItemType Directory -Force backups | Out-Null
if ($Action -eq 'backup') {
    if (-not $File) { $File = 'backups\' + $Database + '-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.dump' }
    & $dump -h 127.0.0.1 -p 5432 -U $User -F c -f $File $Database
    if ($LASTEXITCODE -ne 0) { throw 'pg_dump failed.' }
    Write-Host "Wrote $File"
} else {
    if (-not $File -or -not (Test-Path $File)) { throw 'Give -File with an existing dump.' }
    Write-Host "This restores $File into $Database, which must be empty. Type RESTORE DEMO DATA to continue:"
    $typed = [Console]::ReadLine()
    if ($typed -ne 'RESTORE DEMO DATA') { throw 'Phrase not typed; nothing was changed.' }
    & $restore -h 127.0.0.1 -p 5432 -U $User -d $Database $File
    if ($LASTEXITCODE -ne 0) { throw 'pg_restore failed.' }
    Write-Host 'Restore finished.'
}
