param(
    [ValidateSet('arm64-v8a', 'x86_64')]
    [string[]]$Abi = @('arm64-v8a', 'x86_64'),
    [string]$SdkRoot = $env:ANDROID_HOME,
    [int]$Jobs = [Environment]::ProcessorCount
)

# Builds COLMAP and its dependencies with the Android NDK for Walk In: libwalkin_colmap.so (the JNI entry point
# VideoDataset calls) and the NDK's libomp.so it links for each ABI, and walkin_colmap_test, a command-line runner
# for adb. Downloads and build trees stay under code/.walk-in/colmap-android, and running it again only rebuilds
# what changed.

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$code = Split-Path -Parent $PSScriptRoot
if (-not $SdkRoot) { $SdkRoot = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$ndk = Join-Path $SdkRoot 'ndk/27.0.12077973'
if (-not (Test-Path -LiteralPath (Join-Path $ndk 'build/cmake/android.toolchain.cmake'))) {
    throw 'Android NDK 27.0.12077973 was not found under -SdkRoot.'
}
$ninja = Join-Path $SdkRoot 'cmake/3.22.1/bin/ninja.exe'
if (-not (Test-Path -LiteralPath $ninja)) { throw 'CMake 3.22.1 (for its Ninja) was not found under -SdkRoot.' }

function Get-ShortPath {
    # Several of the builds below break on spaces in paths, so they get the 8.3 short name where there is one.
    param([string]$Path)
    New-Item -ItemType Directory -Path $Path -Force | Out-Null
    $short = (New-Object -ComObject Scripting.FileSystemObject).GetFolder($Path).ShortPath
    return $short.Replace('\', '/')
}

function Invoke-Checked {
    param([string]$Command, [string[]]$Arguments)
    # Windows PowerShell turns a native command's error output into error records, which 'Stop' would throw.
    # The exit code decides instead.
    $ErrorActionPreference = 'Continue'
    & $Command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Command failed with exit code $LASTEXITCODE." }
}

function Test-Git {
    param([string[]]$Arguments)
    $ErrorActionPreference = 'Continue'
    & git @Arguments 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}

$work = Join-Path $code '.walk-in/colmap-android'
$workShort = Get-ShortPath $work
$ndkShort = Get-ShortPath $ndk
$ninjaShort = (Get-ShortPath (Split-Path -Parent $ninja)) + '/ninja.exe'
$downloads = "$workShort/downloads"
$sources = "$workShort/src"
New-Item -ItemType Directory -Path $downloads, $sources -Force | Out-Null

$packages = @(
    @{ Name = 'cmake'; Dir = 'cmake-3.31.6-windows-x86_64'
       Url = 'https://github.com/Kitware/CMake/releases/download/v3.31.6/cmake-3.31.6-windows-x86_64.zip'
       Sha = 'd163cd3ab4959b0a53fa8988f2ddbd2e6c501658201e6a154386bad9dbe4f836' },
    @{ Name = 'eigen'; Dir = 'eigen-3.4.0'
       Url = 'https://gitlab.com/libeigen/eigen/-/archive/3.4.0/eigen-3.4.0.tar.gz'
       Sha = '8586084f71f9bde545ee7fa6d00288b264a2b7ac3607b974e54d13e7162c1c72' },
    @{ Name = 'glog'; Dir = 'glog-0.7.1'
       Url = 'https://github.com/google/glog/archive/refs/tags/v0.7.1.tar.gz'
       Sha = '00e4a87e87b7e7612f519a41e491f16623b12423620006f59f5688bfd8d13b08' },
    @{ Name = 'ceres'; Dir = 'ceres-solver-2.2.0'
       Url = 'https://github.com/ceres-solver/ceres-solver/archive/refs/tags/2.2.0.tar.gz'
       Sha = '12efacfadbfdc1bbfa203c236e96f4d3c210bed96994288b3ff0c8e7c6f350d4' },
    @{ Name = 'openblas'; Dir = 'OpenBLAS-0.3.30'
       Url = 'https://github.com/OpenMathLib/OpenBLAS/releases/download/v0.3.30/OpenBLAS-0.3.30.tar.gz'
       Sha = '27342cff518646afb4c2b976d809102e368957974c250a25ccc965e53063c95d' },
    @{ Name = 'sqlite'; Dir = 'sqlite-amalgamation-3500400'
       Url = 'https://www.sqlite.org/2025/sqlite-amalgamation-3500400.zip'
       Sha = '1d3049dd0f830a025a53105fc79fd2ab9431aea99e137809d064d8ee8356b032' },
    # Only Boost's headers are used.
    @{ Name = 'boost'; Dir = 'boost_1_87_0'; Only = 'boost_1_87_0/boost'
       Url = 'https://archives.boost.io/release/1.87.0/source/boost_1_87_0.tar.gz'
       Sha = 'f55c340aa49763b1925ccf02b2e83f35fdcf634c9d5164a2acb87540173c741d' }
)
$stbRevision = '904aa67e1e2d1dec92959df63e700b166d5c1022'
$colmapTag = '4.2.1'
$colmapRevision = 'bd1fcf654d2dd8fefa1466999c190a246f83f4b9'

function Get-Package {
    param([hashtable]$Package)
    $target = "$sources/$($Package.Dir)"
    if (Test-Path -LiteralPath "$target/.unpacked") { return $target }
    $file = "$downloads/$($Package.Dir)$([IO.Path]::GetExtension($Package.Url) -replace '^\.gz$', '.tar.gz')"
    if (-not (Test-Path -LiteralPath $file) -or (Get-FileHash -Algorithm SHA256 $file).Hash -ne $Package.Sha) {
        Write-Host "Downloading $($Package.Url)"
        Invoke-Checked curl.exe @('-fsSL', '-o', "$file.part", $Package.Url)
        if ((Get-FileHash -Algorithm SHA256 "$file.part").Hash -ne $Package.Sha) {
            throw "$($Package.Url) does not match its SHA-256."
        }
        Move-Item -LiteralPath "$file.part" -Destination $file -Force
    }
    if (Test-Path -LiteralPath $target) { Remove-Item -LiteralPath $target -Recurse -Force }
    $arguments = @('-xf', $file, '-C', $sources)
    if ($Package.Only) { $arguments += $Package.Only }
    Invoke-Checked tar.exe $arguments
    Set-Content -LiteralPath "$target/.unpacked" -Value $Package.Sha
    return $target
}

$paths = @{}
foreach ($package in $packages) { $paths[$package.Name] = Get-Package $package }
$cmake = "$($paths.cmake)/bin/cmake.exe"

# stb decodes and encodes the frames inside COLMAP, in place of OpenImageIO.
$stb = "$sources/stb-$stbRevision"
New-Item -ItemType Directory -Path $stb -Force | Out-Null
foreach ($header in 'stb_image.h', 'stb_image_write.h', 'stb_image_resize2.h') {
    if (-not (Test-Path -LiteralPath "$stb/$header")) {
        Invoke-Checked curl.exe @('-fsSL', '-o', "$stb/$header.part",
            "https://raw.githubusercontent.com/nothings/stb/$stbRevision/$header")
        Move-Item -LiteralPath "$stb/$header.part" -Destination "$stb/$header" -Force
    }
}

# COLMAP's vocabulary tree for loop detection, which closes a walk that comes back to its start. VideoDataset copies
# it from the app's assets to a file on first use.
$vocabTree = "$downloads/vocab_tree_faiss_flickr100K_words32K.bin"
$vocabTreeSha = '921E894B7D81F5CF223DF824A02B9932660CDDF00A815C93FC7C0BD690FC639E'
if (-not (Test-Path -LiteralPath $vocabTree) -or (Get-FileHash -Algorithm SHA256 $vocabTree).Hash -ne $vocabTreeSha) {
    Invoke-Checked curl.exe @('-fsSL', '-o', "$vocabTree.part",
        'https://github.com/colmap/colmap/releases/download/3.11.1/vocab_tree_faiss_flickr100K_words32K.bin')
    if ((Get-FileHash -Algorithm SHA256 "$vocabTree.part").Hash -ne $vocabTreeSha) {
        throw 'The vocabulary tree does not match its SHA-256.'
    }
    Move-Item -LiteralPath "$vocabTree.part" -Destination $vocabTree -Force
}
$assets = Join-Path $code 'app/src/main/assets/walkin'
New-Item -ItemType Directory -Path $assets -Force | Out-Null
Copy-Item -LiteralPath $vocabTree -Destination (Join-Path $assets 'vocab_tree_flickr100K_words32K.bin') -Force

# COLMAP at a pinned release, with the patch that builds it for Android.
$colmap = "$sources/colmap"
if (-not (Test-Path -LiteralPath "$colmap/.git")) {
    Invoke-Checked git @('init', '-q', $colmap)
}
Invoke-Checked git @('-C', $colmap, 'config', 'core.autocrlf', 'false')
# COLMAP's generated CUDA kernels have paths past 260 characters under a deep checkout.
Invoke-Checked git @('-C', $colmap, 'config', 'core.longpaths', 'true')
if (-not (Test-Git @('-C', $colmap, 'cat-file', '-e', "${colmapRevision}^{commit}"))) {
    Invoke-Checked git @('-C', $colmap, 'fetch', '-q', '--depth=1', 'https://github.com/colmap/colmap.git', "refs/tags/$colmapTag")
}
$patch = Join-Path $PSScriptRoot 'colmap-android.patch'
if (((& git -C $colmap rev-parse --verify --quiet HEAD) -ne $colmapRevision) -or
        -not (Test-Git @('-C', $colmap, 'apply', '--reverse', '--check', $patch))) {
    Invoke-Checked git @('-C', $colmap, 'checkout', '-q', '-f', '--detach', $colmapRevision)
    Invoke-Checked git @('-C', $colmap, 'clean', '-fdq')
    Invoke-Checked git @('-C', $colmap, 'apply', $patch)
}

$targets = @{ 'arm64-v8a' = 'ARMV8'; 'x86_64' = 'HASWELL' }
$ompArch = @{ 'arm64-v8a' = 'aarch64'; 'x86_64' = 'x86_64' }
$project = (Get-ShortPath (Join-Path $PSScriptRoot 'colmap'))

function Invoke-CMakeProject {
    param([string]$Name, [string]$Source, [string]$Architecture, [string[]]$Options, [string[]]$Targets = @())
    $build = "$workShort/build/$Architecture/$Name"
    $install = "$workShort/build/$Architecture/install"
    $common = @(
        '-G', 'Ninja', "-DCMAKE_MAKE_PROGRAM=$ninjaShort",
        "-DCMAKE_TOOLCHAIN_FILE=$ndkShort/build/cmake/android.toolchain.cmake",
        "-DANDROID_ABI=$Architecture", '-DANDROID_PLATFORM=android-29', '-DANDROID_STL=c++_static',
        '-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON', '-DCMAKE_BUILD_TYPE=Release',
        "-DCMAKE_INSTALL_PREFIX=$install", "-DCMAKE_PREFIX_PATH=$install", "-DCMAKE_FIND_ROOT_PATH=$install",
        '-DBUILD_SHARED_LIBS=OFF', '-DCMAKE_POSITION_INDEPENDENT_CODE=ON', '-DBUILD_TESTING=OFF',
        '-Wno-dev', '--log-level=WARNING'
    )
    # The tools' output goes to the console, so the function returns only the build folder.
    Invoke-Checked $cmake (@('-S', $Source, '-B', $build) + $common + $Options) | Out-Host
    if ($Targets.Count -gt 0) {
        Invoke-Checked $cmake (@('--build', $build, '--parallel', "$Jobs", '--target') + $Targets) | Out-Host
    } else {
        Invoke-Checked $cmake @('--build', $build, '--parallel', "$Jobs") | Out-Host
        Invoke-Checked $cmake @('--install', $build) | Out-Host
    }
    return $build
}

foreach ($architecture in $Abi) {
    Write-Host "Building COLMAP for $architecture"
    $install = "$workShort/build/$architecture/install"
    $stamp = "$install/.deps"
    if (-not (Test-Path -LiteralPath $stamp)) {
        Invoke-CMakeProject 'eigen' $paths.eigen $architecture @('-DEIGEN_BUILD_DOC=OFF', '-DEIGEN_BUILD_PKGCONFIG=OFF') |
            Out-Null
        Invoke-CMakeProject 'glog' $paths.glog $architecture @(
            '-DWITH_GFLAGS=OFF', '-DWITH_GTEST=OFF', '-DWITH_UNWIND=OFF', '-DWITH_PKGCONFIG=OFF') | Out-Null
        Invoke-CMakeProject 'ceres' $paths.ceres $architecture @(
            '-DMINIGLOG=OFF', '-DGFLAGS=OFF', '-DSUITESPARSE=OFF', '-DLAPACK=OFF', '-DUSE_CUDA=OFF',
            '-DEIGENSPARSE=ON', '-DBUILD_EXAMPLES=OFF', '-DBUILD_BENCHMARKS=OFF', '-DBUILD_DOCUMENTATION=OFF',
            '-DPROVIDE_UNINSTALL_TARGET=OFF') | Out-Null
        # faiss needs BLAS and LAPACK. OpenBLAS's LAPACK is built from its C translation, so no Fortran is needed.
        Invoke-CMakeProject 'openblas' $paths.openblas $architecture @(
            "-DTARGET=$($targets[$architecture])", '-DNOFORTRAN=ON', '-DC_LAPACK=ON', '-DUSE_THREAD=OFF',
            '-DUSE_OPENMP=OFF', '-DDYNAMIC_ARCH=OFF', '-DBUILD_STATIC_LIBS=ON', '-DBUILD_LAPACK_DEPRECATED=OFF',
            '-DBUILD_RELAPACK=OFF') | Out-Null
        Invoke-CMakeProject 'sqlite' "$project/sqlite" $architecture @("-DSQLITE_SOURCE=$($paths.sqlite)") | Out-Null
        Set-Content -LiteralPath $stamp -Value 'done'
    }
    $build = Invoke-CMakeProject 'walkin' $project $architecture @(
        "-DCOLMAP_SOURCE=$colmap", "-DSTB_DIR=$stb", "-DBoost_INCLUDE_DIR=$($paths.boost)"
    ) @('walkin_colmap', 'walkin_colmap_test')
    $destination = Join-Path $code "app/src/main/jniLibs/$architecture"
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    Copy-Item -LiteralPath "$build/libwalkin_colmap.so" -Destination $destination -Force
    # libwalkin_colmap.so links the NDK's shared OpenMP runtime (see colmap/CMakeLists.txt), so it ships too.
    $libomp = Get-ChildItem -Path (Join-Path $ndk "toolchains/llvm/prebuilt/windows-x86_64/lib/clang/*/lib/linux/$($ompArch[$architecture])/libomp.so") |
        Select-Object -First 1
    if (-not $libomp) { throw "The NDK's libomp.so for $architecture was not found." }
    Copy-Item -LiteralPath $libomp.FullName -Destination $destination -Force
}
