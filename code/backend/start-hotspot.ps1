param(
    [string]$ComputerAddress = '10.173.208.208',
    [string]$PhoneAddress = '10.173.208.45',
    [string]$Python = "$env:USERPROFILE/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe"
)
$ErrorActionPreference = 'Stop'
if (-not (Get-NetIPAddress -AddressFamily IPv4 | Where-Object IPAddress -eq $ComputerAddress)) {
    throw 'The hotspot address changed. Update the debug app URL and network policy before starting.'
}
$previousBind = $env:BIND_HOST
$previousAllowed = $env:ALLOWED_CLIENT_IP
try {
    $env:BIND_HOST = $ComputerAddress
    $env:ALLOWED_CLIENT_IP = $PhoneAddress
    & $Python -u "$PSScriptRoot/service.py"
} finally {
    $env:BIND_HOST = $previousBind
    $env:ALLOWED_CLIENT_IP = $previousAllowed
}
