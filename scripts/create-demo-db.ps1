# Creates the local demo database and applies sql/schema.sql. NOT RUN: no PostgreSQL is installed where this was written.
# Usage: powershell -File scripts\create-demo-db.ps1 [-Database pi_demo] [-Owner pi_app] [-PsqlPath psql]
# psql prompts for passwords (or reads them from your own pgpass file). This script holds no credentials.
param(
    [string]$Database = 'pi_demo',
    [string]$Owner = 'pi_app',
    [string]$PsqlPath = 'psql',
    [string]$AdminUser = 'postgres'
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)

if ($Database -ne 'pi_demo' -and -not $Database.EndsWith('_test')) {
    throw "Refusing: the database name must be pi_demo or end in _test (got $Database)."
}
if ($Owner -notmatch '^[a-z_][a-z0-9_]{0,30}$') { throw 'Owner must be a simple lower-case role name.' }

# Loopback only. -h 127.0.0.1 makes psql use TCP to the local server and never a remote host.
$common = @('-h', '127.0.0.1', '-p', '5432', '-v', 'ON_ERROR_STOP=1')

Write-Host "Creating role $Owner (psql will ask for the new role's password)."
& $PsqlPath @common -U $AdminUser -d postgres -c "CREATE ROLE $Owner LOGIN"
if ($LASTEXITCODE -ne 0) { throw 'CREATE ROLE failed (it may already exist; check and continue by hand).' }
& $PsqlPath @common -U $AdminUser -d postgres -c "\password $Owner"

Write-Host "Creating database $Database owned by $Owner."
& $PsqlPath @common -U $AdminUser -d postgres -c "CREATE DATABASE $Database OWNER $Owner ENCODING 'UTF8'"
if ($LASTEXITCODE -ne 0) { throw 'CREATE DATABASE failed.' }

Write-Host 'Applying sql/schema.sql.'
& $PsqlPath @common -U $Owner -d $Database -f sql/schema.sql
if ($LASTEXITCODE -ne 0) { throw 'schema.sql failed.' }

Write-Host "Done. Next: copy config/pi.properties.example to config/pi.properties, set db.password and seed.demoPassword, then run scripts\seed.ps1."
