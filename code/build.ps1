param(
    [string]$JavaHome,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$Tasks = @('assembleDebug')
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not $JavaHome) {
    $configPath = Join-Path $PSScriptRoot '.gradle/config.properties'
    if (Test-Path -LiteralPath $configPath) {
        $line = Get-Content -LiteralPath $configPath | Where-Object { $_ -like 'java.home=*' } | Select-Object -First 1
        if ($line) { $JavaHome = $line.Substring(10).Replace('\:', ':').Replace('\\', '\') }
    }
}
if (-not $JavaHome) { $JavaHome = $env:JAVA_HOME }
if (-not $JavaHome -or -not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin/java.exe'))) {
    throw 'Supply a JDK 17 path: ./build.ps1 -JavaHome C:/path/to/jdk17 assembleDebug'
}
$previousJavaHome = $env:JAVA_HOME
$previousJavaOptions = $env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_HOME = $JavaHome
    # A file cannot contain Unix sockets; Java falls back to TCP on affected Windows hosts.
    $socketFallback = (Join-Path $PSScriptRoot 'gradlew').Replace('\', '/')
    $env:JAVA_TOOL_OPTIONS = "$previousJavaOptions -Djdk.net.unixdomain.tmpdir=$socketFallback"
    & "$PSScriptRoot/gradlew.bat" @Tasks --console=plain
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
} finally {
    $env:JAVA_HOME = $previousJavaHome
    $env:JAVA_TOOL_OPTIONS = $previousJavaOptions
}
