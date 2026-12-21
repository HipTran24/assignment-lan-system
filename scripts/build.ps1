$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$FrontendDir = Join-Path $RootDir "apps\frontend"
$BackendDir = Join-Path $RootDir "apps\backend"
$StaticDir = Join-Path $BackendDir "src\main\resources\static"
$JarFile = Join-Path $BackendDir "target\assignment-lan.jar"

$SkipFrontend = $false
$RunTests = $false

function Show-Usage {
    Write-Host "Usage: .\scripts\build.ps1 [OPTIONS]"
    Write-Host ""
    Write-Host "Options:"
    Write-Host "  --skip-frontend   Skip building React frontend and keep existing static assets"
    Write-Host "  --run-tests       Run backend Maven unit/integration tests (default: -DskipTests)"
    Write-Host "  -h, --help        Show this help message"
}

function Ensure-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        $env:PATH = "$(Join-Path $env:JAVA_HOME 'bin');$env:PATH"
        return
    }
    $SearchPatterns = @(
        "$env:USERPROFILE\.jdks\*25*",
        "$env:ProgramFiles\Java\jdk-25*",
        "$env:ProgramFiles\Eclipse Adoptium\jdk-25*",
        "$env:ProgramFiles\Amazon Corretto\jdk25*",
        "$env:ProgramFiles\Microsoft\jdk-25*"
    )
    foreach ($Pattern in $SearchPatterns) {
        $Found = Get-Item -Path $Pattern -ErrorAction SilentlyContinue |
            Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName "bin\java.exe") } |
            Select-Object -First 1
        if ($Found) {
            [System.Environment]::SetEnvironmentVariable("JAVA_HOME", $Found.FullName, "Process")
            $env:PATH = "$(Join-Path $Found.FullName 'bin');$env:PATH"
            return
        }
    }
}

foreach ($arg in $args) {
    switch ($arg.ToLowerInvariant()) {
        "--skip-frontend" { $SkipFrontend = $true }
        "-skipfrontend"   { $SkipFrontend = $true }
        "--run-tests"     { $RunTests = $true }
        "-runtests"       { $RunTests = $true }
        "--help"          { Show-Usage; exit 0 }
        "-help"           { Show-Usage; exit 0 }
        "-h"              { Show-Usage; exit 0 }
        "-?"              { Show-Usage; exit 0 }
        default {
            throw "Unknown option '$arg'. Run '.\scripts\build.ps1 --help' for usage."
        }
    }
}

if (-not (Test-Path -LiteralPath $StaticDir)) {
    New-Item -ItemType Directory -Path $StaticDir -Force | Out-Null
}
$GitKeepFile = Join-Path $StaticDir ".gitkeep"
if (-not (Test-Path -LiteralPath $GitKeepFile)) {
    New-Item -ItemType File -Path $GitKeepFile -Force | Out-Null
}

Push-Location $RootDir
try {
    if ($SkipFrontend) {
        Write-Host "==> [1/3] Skipping frontend build (--skip-frontend)"
        Write-Host "==> [2/3] Keeping existing assets in apps\backend\src\main\resources\static"
    } else {
        Write-Host "==> [1/3] Build frontend (React 19 + Vite, VITE_USE_MOCK=false)"
        if (-not (Get-Command npm -ErrorAction SilentlyContinue)) {
            throw "'npm' not found in PATH. Install Node.js 22+ LTS or pass --skip-frontend."
        }

        Set-Location $FrontendDir
        $NodeModulesDir = Join-Path $FrontendDir "node_modules"
        $PackageLockFile = Join-Path $FrontendDir "package-lock.json"

        if (-not (Test-Path -LiteralPath $NodeModulesDir)) {
            if (Test-Path -LiteralPath $PackageLockFile) {
                & npm ci
            } else {
                & npm install
            }
        } else {
            & npm install --prefer-offline --no-audit --no-fund
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Frontend dependency installation failed with exit code $LASTEXITCODE."
        }

        $PrevUseMock = $env:VITE_USE_MOCK
        try {
            $env:VITE_USE_MOCK = "false"
            & npm run build
            if ($LASTEXITCODE -ne 0) {
                throw "Frontend build failed with exit code $LASTEXITCODE."
            }
        } finally {
            $env:VITE_USE_MOCK = $PrevUseMock
        }

        $DistDir = Join-Path $FrontendDir "dist"
        if (-not (Test-Path -LiteralPath $DistDir)) {
            throw "Frontend build output directory not found: $DistDir"
        }

        Write-Host "==> [2/3] Clean & copy static assets into apps\backend\src\main\resources\static"
        Get-ChildItem -LiteralPath $StaticDir -Force |
            Where-Object { $_.Name -ne ".gitkeep" } |
            Remove-Item -Recurse -Force
        Get-ChildItem -LiteralPath $DistDir -Force |
            ForEach-Object {
                Copy-Item -LiteralPath $_.FullName -Destination $StaticDir -Recurse -Force
            }
    }

    Write-Host "==> [3/3] Package Spring Boot 4 fat JAR (Java 25 LTS)"
    Ensure-JavaHome
    Set-Location $BackendDir

    $MvnArgs = @("clean", "package")
    if (-not $RunTests) {
        $MvnArgs += "-DskipTests"
    }

    $MvnwCmd = Join-Path $BackendDir "mvnw.cmd"
    if (Test-Path -LiteralPath $MvnwCmd) {
        & $MvnwCmd @MvnArgs
    } elseif (Get-Command mvn -ErrorAction SilentlyContinue) {
        & mvn @MvnArgs
    } else {
        throw "Neither apps\backend\mvnw.cmd nor system 'mvn' is available."
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Maven packaging failed with exit code $LASTEXITCODE."
    }

    if (-not (Test-Path -LiteralPath $JarFile)) {
        throw "Expected JAR was not produced at $JarFile"
    }

    $JarItem = Get-Item -LiteralPath $JarFile
    $JarBytes = $JarItem.Length
    $JarMiB = ("{0:N2}" -f ($JarBytes / 1MB))
    $JarSha256 = (Get-FileHash -LiteralPath $JarFile -Algorithm SHA256).Hash.ToLowerInvariant()

    Write-Host ""
    Write-Host "Build complete!"
    Write-Host "  JAR    : apps\backend\target\assignment-lan.jar"
    Write-Host "  Size   : $JarMiB MiB ($JarBytes bytes)"
    Write-Host "  SHA256 : $JarSha256"
} finally {
    Pop-Location
}
