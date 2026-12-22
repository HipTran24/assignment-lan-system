$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $RootDir ".env"
$Jar = Join-Path $RootDir "apps\backend\target\assignment-lan.jar"

$MigrateFlag = $false
$CallerFlywayEnabled = $env:FLYWAY_ENABLED
$ExtraArgs = @()

function Show-Usage {
    Write-Host "Usage: .\scripts\start.ps1 [OPTIONS] [--spring.key=value ...]"
    Write-Host ""
    Write-Host "Options:"
    Write-Host "  --migrate     Enable Flyway database migrations on startup (uses DB_ADMIN_USER/DB_ADMIN_PASSWORD if set)"
    Write-Host "  -h, --help    Show this help message"
    Write-Host ""
    Write-Host "Environment:"
    Write-Host "  Loads KEY=VALUE variables from .env in project root if present."
    Write-Host "  Set FLYWAY_ENABLED=true as an alternative to passing --migrate."
}

foreach ($rawArg in $args) {
    $arg = "$rawArg"
    $lower = $arg.ToLowerInvariant()
    if ($lower -eq "--migrate" -or $lower -eq "-migrate") {
        $MigrateFlag = $true
    } elseif ($lower -eq "--help" -or $lower -eq "-help" -or $lower -eq "-h" -or $lower -eq "-?") {
        Show-Usage
        exit 0
    } elseif ($arg.StartsWith("--") -and $arg.Contains("=")) {
        $ExtraArgs += $arg
    } else {
        throw "Unknown option '$arg'. Run '.\scripts\start.ps1 --help' for usage."
    }
}

if (Test-Path -LiteralPath $EnvFile) {
    Write-Host "==> Loading environment variables from .env"
    foreach ($RawLine in Get-Content -LiteralPath $EnvFile -Encoding UTF8) {
        $Line = $RawLine.Trim()
        if ([string]::IsNullOrWhiteSpace($Line) -or $Line.StartsWith("#")) {
            continue
        }
        if ($Line -match '^export\s+(.*)$') {
            $Line = $Matches[1].Trim()
        }
        $EqIndex = $Line.IndexOf('=')
        if ($EqIndex -lt 1) {
            continue
        }
        $Key = $Line.Substring(0, $EqIndex).Trim()
        $Val = $Line.Substring($EqIndex + 1)
        if ($Key -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
            continue
        }
        if (-not [string]::IsNullOrEmpty([System.Environment]::GetEnvironmentVariable($Key, "Process"))) {
            continue
        }
        $TrimmedVal = $Val.Trim()
        if (($TrimmedVal.Length -ge 2) -and (
            ($TrimmedVal.StartsWith('"') -and $TrimmedVal.EndsWith('"')) -or
            ($TrimmedVal.StartsWith("'") -and $TrimmedVal.EndsWith("'"))
        )) {
            $Val = $TrimmedVal.Substring(1, $TrimmedVal.Length - 2)
        } else {
            $Val = ($Val -replace '\s+#.*$', '').Trim()
        }
        [System.Environment]::SetEnvironmentVariable($Key, $Val, "Process")
    }
}

if (-not [string]::IsNullOrWhiteSpace($CallerFlywayEnabled)) {
    [System.Environment]::SetEnvironmentVariable("FLYWAY_ENABLED", $CallerFlywayEnabled, "Process")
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

Ensure-JavaHome

# Ensure required local runtime directories exist on the same partition
$DataDirs = @(
    (Join-Path $RootDir "data\tmp"),
    (Join-Path $RootDir "data\storage"),
    (Join-Path $RootDir "data\backups")
)

if (-not [string]::IsNullOrWhiteSpace($env:STORAGE_BASE_DIR)) {
    if ([System.IO.Path]::IsPathRooted($env:STORAGE_BASE_DIR)) {
        $ResolvedStorageDir = $env:STORAGE_BASE_DIR
    } else {
        $CleanRel = $env:STORAGE_BASE_DIR -replace '^\.[\\/]', ''
        $ResolvedStorageDir = Join-Path $RootDir $CleanRel
    }
    $DataDirs += @(
        (Join-Path $ResolvedStorageDir "tmp"),
        (Join-Path $ResolvedStorageDir "storage"),
        (Join-Path $ResolvedStorageDir "backups")
    )
}

foreach ($Dir in $DataDirs) {
    if (-not (Test-Path -LiteralPath $Dir)) {
        New-Item -ItemType Directory -Path $Dir -Force | Out-Null
    }
}

if (-not (Test-Path -LiteralPath $Jar)) {
    throw "JAR not found: $Jar - run .\scripts\build.ps1 first."
}

if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    throw "'java' not found in PATH. Install JDK 25 LTS."
}

$AppArgs = @()

$LocalProfileCandidates = @(
    (Join-Path $RootDir "apps\backend\src\main\resources\application-local.yml"),
    (Join-Path $RootDir "application-local.yml"),
    (Join-Path $RootDir "config\application-local.yml")
)
$HasLocalProfileFile = $false
foreach ($Candidate in $LocalProfileCandidates) {
    if (Test-Path -LiteralPath $Candidate) {
        $HasLocalProfileFile = $true
        break
    }
}

if (-not [string]::IsNullOrWhiteSpace($env:SPRING_PROFILES_ACTIVE)) {
    $AppArgs += "--spring.profiles.active=$($env:SPRING_PROFILES_ACTIVE)"
} elseif ($HasLocalProfileFile) {
    $AppArgs += "--spring.profiles.active=local"
}

$FlywayEnv = if ($env:FLYWAY_ENABLED) { $env:FLYWAY_ENABLED.Trim().ToLowerInvariant() } else { "false" }
if ($MigrateFlag -or $FlywayEnv -eq "true" -or $FlywayEnv -eq "1") {
    [System.Environment]::SetEnvironmentVariable("FLYWAY_ENABLED", "true", "Process")
    [System.Environment]::SetEnvironmentVariable("SPRING_FLYWAY_ENABLED", "true", "Process")
    $AppArgs += "--spring.flyway.enabled=true"

    if (-not [string]::IsNullOrWhiteSpace($env:DB_ADMIN_USER)) {
        [System.Environment]::SetEnvironmentVariable("SPRING_FLYWAY_USER", $env:DB_ADMIN_USER, "Process")
        $AdminPwd = if ($null -ne $env:DB_ADMIN_PASSWORD) { $env:DB_ADMIN_PASSWORD } else { "" }
        [System.Environment]::SetEnvironmentVariable("SPRING_FLYWAY_PASSWORD", $AdminPwd, "Process")
        Write-Host "==> Flyway migration enabled (using DB_ADMIN_USER=$($env:DB_ADMIN_USER))"
    } else {
        Write-Host "==> Flyway migration enabled (using default datasource)"
    }
}

if ($ExtraArgs.Count -gt 0) {
    $AppArgs += $ExtraArgs
}

$HttpPort = if (-not [string]::IsNullOrWhiteSpace($env:SERVER_PORT)) { $env:SERVER_PORT } else { "8080" }
$UdpPort = if (-not [string]::IsNullOrWhiteSpace($env:DISCOVERY_UDP_PORT)) { $env:DISCOVERY_UDP_PORT } else { "8081" }

Push-Location $RootDir
try {
    Write-Host "==> Starting Assignment LAN System (HTTP :$HttpPort, UDP Discovery :$UdpPort)..."
    & java -Xms512m -Xmx1g -XX:+UseG1GC -jar $Jar @AppArgs
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
} finally {
    Pop-Location
}
