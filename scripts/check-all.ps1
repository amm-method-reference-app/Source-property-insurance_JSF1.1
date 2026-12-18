# Runs the local, offline Node tools in order. Needs only Node.js. Does not compile or run any Java, JSP or SQL.
# Usage (from the project root):  powershell -File scripts\check-all.ps1
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)

Write-Host '1/4 static cross-reference check (heuristic, NOT a Java compiler)'
node tools/static_check.js --out docs/static-check.json
if ($LASTEXITCODE -ne 0) { throw 'static_check reported errors' }

Write-Host '2/4 line counts'
node tools/count_loc.js --out docs/loc-measurement.json
node tools/count_loc.js

Write-Host '3/4 regenerate the two HTML pages from the measurements'
node tools/build_pages.js

Write-Host '4/4 check HTML tags, sections and relative links'
node tools/check_html.js
Write-Host 'Done. This did not compile or run any Java, JSP or SQL.'
