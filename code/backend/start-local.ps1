param(
    [string]$Python = 'python',
    [string]$Adb = 'adb'
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot '.env')) -and -not $env:OPENROUTER_API_KEY) {
    throw 'Configure OPENROUTER_API_KEY on the server before starting.'
}
if (Get-Command $Adb -ErrorAction SilentlyContinue) {
    & $Adb reverse tcp:8765 tcp:8765
    if ($LASTEXITCODE -ne 0) { Write-Warning 'Phone connection is unavailable. The local service will still start.' }
} else {
    Write-Warning 'adb is unavailable. Connect the debug app with adb reverse tcp:8765 tcp:8765.'
}
& $Python (Join-Path $PSScriptRoot 'service.py')
exit $LASTEXITCODE
