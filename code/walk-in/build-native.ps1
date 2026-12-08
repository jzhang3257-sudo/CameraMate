param(
    [ValidateSet('arm64-v8a', 'x86_64')]
    [string[]]$Abi = @('arm64-v8a', 'x86_64'),
    [string]$SdkRoot = $env:ANDROID_HOME
)

$ErrorActionPreference = 'Stop'
$code = Split-Path -Parent $PSScriptRoot
$build = Join-Path $code '.walk-in'
$source = Join-Path $build 'brush'
$revision = '3edecbb2fe79d3e2c87eeab85b15e0b1dd10d486'
$wgpuRevision = 'bdf430c352130166dd8b36491c7e84829ebdc852'
$cubeclRevision = '43580a8c294f3a8140921c26f6378a12aef82881'
$eguiRevision = 'eb6e93d484f15e40761ffa2c97e99dd3e6cd3be7'
if (-not $SdkRoot) { throw 'Set -SdkRoot to the Android SDK path.' }
$ndkBin = Join-Path $SdkRoot 'ndk/27.0.12077973/toolchains/llvm/prebuilt/windows-x86_64/bin'
if (-not (Test-Path -LiteralPath $ndkBin -PathType Container)) {
    throw 'Android NDK 27.0.12077973 was not found under -SdkRoot.'
}

function Invoke-Checked {
    param([string]$Command, [string[]]$Arguments)
    # When the output is redirected, Windows PowerShell turns every line a native command writes to
    # its error output, such as Cargo's warnings, into an error record that 'Stop' would throw.
    # The exit code decides instead.
    $ErrorActionPreference = 'Continue'
    & $Command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Command failed with exit code $LASTEXITCODE." }
}

function Test-Git {
    param([string[]]$Arguments)
    # Windows PowerShell turns a native command's redirected error output into an error record,
    # which 'Stop' would throw. Here a failure is an answer, not an error.
    $ErrorActionPreference = 'Continue'
    & git @Arguments 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}

function Install-Patch {
    param([string]$Checkout, [string]$Patch)
    if (Test-Git @('-C', $Checkout, 'apply', '--reverse', '--check', '--ignore-space-change', $Patch)) {
        return $false
    }
    # An older version of the patch may be applied: return to the pinned revision first.
    # Cargo marks a finished checkout with .cargo-ok, which must stay.
    Invoke-Checked git @('-C', $Checkout, 'checkout', '--', '.') | Out-Null
    Invoke-Checked git @('-C', $Checkout, 'clean', '-fdq', '-e', '.cargo-ok') | Out-Null
    Invoke-Checked git @('-C', $Checkout, 'apply', $Patch) | Out-Null
    return $true
}

function Get-CargoCheckout {
    param([string]$Name, [string]$Revision)
    $checkout = Get-ChildItem -Path (Join-Path $env:CARGO_HOME "git/checkouts/$Name-*") -Directory |
        ForEach-Object { Get-ChildItem -LiteralPath $_.FullName -Directory } |
        Where-Object { $_.Name -eq $Revision.Substring(0, 7) } |
        Select-Object -First 1
    if (-not $checkout -or (& git -C $checkout.FullName rev-parse HEAD) -ne $Revision) {
        throw "The pinned $Name checkout was not found in the Walk In Cargo cache."
    }
    return $checkout.FullName
}

if (-not (Test-Path -LiteralPath (Join-Path $source '.git'))) {
    Invoke-Checked git @('init', $source)
    Invoke-Checked git @('-C', $source, 'config', 'core.autocrlf', 'false')
}
if (-not (Test-Git @('-C', $source, 'cat-file', '-e', "${revision}^{commit}"))) {
    Invoke-Checked git @('-C', $source, 'fetch', '--depth=1', 'https://github.com/ArthurBrussee/brush.git', $revision)
}
$head = & git -C $source rev-parse --verify --quiet HEAD
if ($head -ne $revision) {
    Invoke-Checked git @('-C', $source, 'checkout', '--detach', $revision)
}
Install-Patch $source (Join-Path $PSScriptRoot 'brush-android.patch') | Out-Null

# Keep the compatibility patch away from Cargo's shared dependency cache.
$env:CARGO_HOME = Join-Path $build 'cargo'
$env:CARGO_TARGET_DIR = Join-Path $build 'target'
$env:CARGO_NET_GIT_FETCH_WITH_CLI = 'true'
$targets = @{
    'arm64-v8a' = 'aarch64-linux-android'
    'x86_64' = 'x86_64-linux-android'
}
Push-Location -LiteralPath $source
try {
    # Fetch for every platform: build scripts and proc macros are built for the Windows host and
    # need its own dependencies, which a fetch for an Android target leaves out.
    Invoke-Checked cargo @('fetch', '--locked')
    # Cargo does not notice edits inside a Git dependency's checkout, so a crate whose patch
    # changed is rebuilt from scratch.
    $changed = @()
    if (Install-Patch (Get-CargoCheckout 'wgpu' $wgpuRevision) (Join-Path $PSScriptRoot 'wgpu-vulkan.patch')) {
        $changed += 'wgpu-hal'
    }
    if (Install-Patch (Get-CargoCheckout 'cubecl' $cubeclRevision) (Join-Path $PSScriptRoot 'cubecl-workgroup.patch')) {
        $changed += 'cubecl-reduce', 'cubecl-wgpu'
    }
    # eframe's background hook lets Walk In keep training while its activity is in the background.
    if (Install-Patch (Get-CargoCheckout 'egui' $eguiRevision) (Join-Path $PSScriptRoot 'eframe-background.patch')) {
        $changed += 'eframe'
    }
    foreach ($target in $targets.Values) {
        foreach ($crate in $changed) {
            Invoke-Checked cargo @('clean', '--offline', '--release', '--target', $target, '-p', $crate)
        }
    }

    foreach ($architecture in $Abi) {
        $target = $targets[$architecture]
        $tag = $target.Replace('-', '_')
        $clang = Join-Path $ndkBin "${target}33-clang.cmd"
        [Environment]::SetEnvironmentVariable("CARGO_TARGET_$($tag.ToUpperInvariant())_LINKER", $clang)
        [Environment]::SetEnvironmentVariable("CC_$tag", $clang)
        [Environment]::SetEnvironmentVariable("CXX_$tag", (Join-Path $ndkBin "${target}33-clang++.cmd"))
        [Environment]::SetEnvironmentVariable("AR_$tag", (Join-Path $ndkBin 'llvm-ar.exe'))

        Invoke-Checked cargo @(
            'rustc', '--offline', '--locked', '--release', '--target', $target, '-p', 'brush-app',
            '--lib', '--jobs', '6', '--', '-C', 'link-arg=-Wl,-z,max-page-size=16384', '-C', 'strip=symbols'
        )
        $destination = Join-Path $code "app/src/main/jniLibs/$architecture"
        New-Item -ItemType Directory -Path $destination -Force | Out-Null
        Copy-Item -LiteralPath (Join-Path $env:CARGO_TARGET_DIR "$target/release/libmain.so") -Destination $destination
    }
} finally {
    Pop-Location
}
