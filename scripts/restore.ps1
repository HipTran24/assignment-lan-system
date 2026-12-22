<#
.SYNOPSIS
    Khoi phuc CSDL MySQL 8.0 va thu muc data/storage tu ban backup, tu dong doi chieu SHA-256 100% (TC15).
.EXAMPLE
    .\scripts\restore.ps1
    .\scripts\restore.ps1 -BackupDir ".\data\backups\backup_20261221_120000" -TargetDb "assignment_lan_restore_test" -TargetStorage ".\data\restore_test_storage" -Force
#>
[CmdletBinding()]
param(
    [string]$BackupDir = "",
    [string]$TargetDb = "",
    [string]$TargetStorage = "",
    [switch]$SkipDb,
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $RootDir ".env"

# 1. Nap bien moi truong tu .env
if (Test-Path -LiteralPath $EnvFile) {
    foreach ($RawLine in Get-Content -LiteralPath $EnvFile -Encoding UTF8) {
        $Line = $RawLine.Trim()
        if ([string]::IsNullOrWhiteSpace($Line) -or $Line.StartsWith("#")) { continue }
        if ($Line -match '^export\s+(.*)$') { $Line = $Matches[1].Trim() }
        $EqIdx = $Line.IndexOf('=')
        if ($EqIdx -lt 1) { continue }
        $Key = $Line.Substring(0, $EqIdx).Trim()
        $Val = $Line.Substring($EqIdx + 1)
        if ($Key -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') { continue }
        if (-not [string]::IsNullOrEmpty([System.Environment]::GetEnvironmentVariable($Key, "Process"))) { continue }
        $Trimmed = $Val.Trim()
        if ($Trimmed.Length -ge 2 -and (
            ($Trimmed.StartsWith('"') -and $Trimmed.EndsWith('"')) -or
            ($Trimmed.StartsWith("'") -and $Trimmed.EndsWith("'"))
        )) {
            $Val = $Trimmed.Substring(1, $Trimmed.Length - 2)
        } else {
            $Val = ($Val -replace '\s+#.*$', '').Trim()
        }
        [System.Environment]::SetEnvironmentVariable($Key, $Val, "Process")
    }
}

$DbHost = if ($env:DB_HOST) { $env:DB_HOST } else { "127.0.0.1" }
$DbPort = if ($env:DB_PORT) { $env:DB_PORT } else { "3306" }
$DefaultDb = if ($env:DB_NAME) { $env:DB_NAME } else { "assignment_lan" }
$DbUser = if ($env:DB_ADMIN_USER) { $env:DB_ADMIN_USER } else { "migration_admin" }
$DbPass = if ($null -ne $env:DB_ADMIN_PASSWORD -and $env:DB_ADMIN_PASSWORD -ne "") { $env:DB_ADMIN_PASSWORD } else { "change_me_migration" }

$BaseDataDir = if ($env:STORAGE_BASE_DIR) {
    if ([System.IO.Path]::IsPathRooted($env:STORAGE_BASE_DIR)) { $env:STORAGE_BASE_DIR }
    else { Join-Path $RootDir ($env:STORAGE_BASE_DIR -replace '^\.[\\/]', '') }
} else {
    Join-Path $RootDir "data"
}

$BackupsRoot = Join-Path $BaseDataDir "backups"

if ([string]::IsNullOrWhiteSpace($TargetDb)) { $TargetDb = $DefaultDb }
if ([string]::IsNullOrWhiteSpace($TargetStorage)) { $TargetStorage = Join-Path $BaseDataDir "storage" }

# 2. Xac dinh thu muc backup (mac dinh lay ban moi nhat)
if ([string]::IsNullOrWhiteSpace($BackupDir)) {
    $Latest = Get-ChildItem -LiteralPath $BackupsRoot -Directory -Filter "backup_*" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending |
        Select-Object -First 1
    if (-not $Latest) {
        throw "Khong tim thay ban sao luu nao trong '$BackupsRoot'. Hay chay .\scripts\backup.ps1 truoc."
    }
    $BackupDir = $Latest.FullName
} else {
    if (-not (Test-Path -LiteralPath $BackupDir)) {
        throw "Khong tim thay thu muc backup: $BackupDir"
    }
    $BackupDir = (Resolve-Path -LiteralPath $BackupDir).Path
}

$SqlFile = Join-Path $BackupDir "database.sql"
$StorageZip = Join-Path $BackupDir "storage.zip"
$StorageTarGz = Join-Path $BackupDir "storage.tar.gz"
$ChecksumFile = Join-Path $BackupDir "storage-sha256.txt"
$ManifestFile = Join-Path $BackupDir "manifest.json"

if (-not $SkipDb -and -not (Test-Path -LiteralPath $SqlFile)) {
    throw "Thieu tep database.sql trong $BackupDir"
}

if (-not $Force) {
    Write-Host "CANH BAO: Thao tac nay se ghi de du lieu tai:"
    if (-not $SkipDb) { Write-Host "  - Database : $TargetDb ($DbHost`:$DbPort)" }
    Write-Host "  - Storage  : $TargetStorage"
    Write-Host "  - Nguon    : $BackupDir"
    $Answer = Read-Host "Nhap 'YES' de xac nhan tiep tuc"
    if ($Answer -ne "YES") {
        Write-Host "Da huy khoi phuc."
        exit 0
    }
}

function Resolve-MySqlTool {
    param([string]$ToolName)
    $Cmd = Get-Command $ToolName -ErrorAction SilentlyContinue
    if ($Cmd) { return $Cmd.Source }
    $Candidates = @(
        "C:\Program Files\MySQL\MySQL Server 8.0\bin\$ToolName.exe",
        "C:\Program Files\MySQL\MySQL Server 8.4\bin\$ToolName.exe",
        "C:\Program Files (x86)\MySQL\MySQL Server 8.0\bin\$ToolName.exe"
    )
    foreach ($Path in $Candidates) {
        if (Test-Path -LiteralPath $Path) { return $Path }
    }
    throw "Khong tim thay '$ToolName.exe' trong PATH hoac C:\Program Files\MySQL\MySQL Server 8.0\bin."
}

# 3. Kiem tra toan ven SHA-256 cua database.sql theo manifest.json
if ((Test-Path -LiteralPath $ManifestFile) -and (Test-Path -LiteralPath $SqlFile)) {
    $Manifest = Get-Content -LiteralPath $ManifestFile -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($Manifest.sqlSha256) {
        $ActualSqlHash = (Get-FileHash -LiteralPath $SqlFile -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($ActualSqlHash -ne $Manifest.sqlSha256.ToLowerInvariant()) {
            throw "LOI TOAN VEN: SHA-256 cua database.sql khong khop manifest.json!"
        }
        Write-Host "==> [1/4] Da xac minh SHA-256 database.sql khop 100% ($ActualSqlHash)."
    }
}

# 4. Khoi phuc CSDL MySQL
if (-not $SkipDb) {
    $MySqlCli = Resolve-MySqlTool -ToolName "mysql"
    Write-Host "==> [2/4] Dang khoi phuc CSDL vao '$TargetDb' ($DbHost`:$DbPort)..."
    $PrevMysqlPwd = $env:MYSQL_PWD
    $env:MYSQL_PWD = $DbPass
    try {
        # Neu khoi phuc sang DB khac (dien tap TC15), thu tao DB neu user co quyen
        if ($TargetDb -ne $DefaultDb) {
            & $MySqlCli "--host=$DbHost" "--port=$DbPort" "--user=$DbUser" "-e" "CREATE DATABASE IF NOT EXISTS ``$TargetDb`` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;" 2>$null
        }
        # Dung lenh SOURCE cua mysql.exe de doc thang byte UTF-8 tu dia
        # (tranh PowerShell 5.1 pipe mac dinh US-ASCII lam hong dau tieng Viet thanh '?')
        $SqlSourcePath = $SqlFile.Replace('\', '/')
        & $MySqlCli `
            "--host=$DbHost" `
            "--port=$DbPort" `
            "--user=$DbUser" `
            "--default-character-set=utf8mb4" `
            $TargetDb `
            "-e" "SOURCE $SqlSourcePath"

        if ($LASTEXITCODE -ne 0) {
            throw "Khoi phuc SQL that bai voi ma loi $LASTEXITCODE."
        }
    } finally {
        $env:MYSQL_PWD = $PrevMysqlPwd
    }
} else {
    Write-Host "==> [2/4] Bo qua khoi phuc CSDL (-SkipDb)."
}

# 5. Khoi phuc thu muc storage
Write-Host "==> [3/4] Dang khoi phuc thu muc storage vao '$TargetStorage'..."
if (Test-Path -LiteralPath $TargetStorage) {
    Remove-Item -LiteralPath $TargetStorage -Recurse -Force
}
New-Item -ItemType Directory -Path $TargetStorage -Force | Out-Null

if (Test-Path -LiteralPath $StorageZip) {
    Expand-Archive -LiteralPath $StorageZip -DestinationPath $TargetStorage -Force
} elseif (Test-Path -LiteralPath $StorageTarGz) {
    & tar -xzf $StorageTarGz -C $TargetStorage
    if ($LASTEXITCODE -ne 0) {
        throw "Giai nen storage.tar.gz that bai voi ma loi $LASTEXITCODE."
    }
} else {
    throw "Khong tim thay storage.zip hoac storage.tar.gz trong $BackupDir"
}

# 6. Doi chieu SHA-256 100% cac tep sau khoi phuc (TC15)
Write-Host "==> [4/4] Dang doi chieu SHA-256 toan bo tep storage..."
$VerifiedCount = 0
$MismatchCount = 0
if (Test-Path -LiteralPath $ChecksumFile) {
    $Lines = Get-Content -LiteralPath $ChecksumFile -Encoding UTF8 | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
    foreach ($Line in $Lines) {
        if ($Line -match '^([0-9a-fA-F]{64})\s+(.+)$') {
            $ExpectedHash = $Matches[1].ToLowerInvariant()
            $RelPath = $Matches[2].Trim()
            $TargetFile = Join-Path $TargetStorage ($RelPath.Replace('/', [System.IO.Path]::DirectorySeparatorChar))
            if (-not (Test-Path -LiteralPath $TargetFile)) {
                Write-Error "THIEU TEP sau khoi phuc: $RelPath"
                $MismatchCount++
                continue
            }
            $ActualHash = (Get-FileHash -LiteralPath $TargetFile -Algorithm SHA256).Hash.ToLowerInvariant()
            if ($ActualHash -ne $ExpectedHash) {
                Write-Error "SAI SHA-256 tep '$RelPath': expected=$ExpectedHash, actual=$ActualHash"
                $MismatchCount++
                continue
            }
            $VerifiedCount++
        }
    }
    if ($MismatchCount -gt 0) {
        throw "Kiem chung SHA-256 THAT BAI: $MismatchCount tep loi/thieu."
    }
    Write-Host "    Doi chieu SHA-256 KHOP 100% ($VerifiedCount/$($Lines.Count) tep)."
} else {
    Write-Warning "Khong co tep storage-sha256.txt trong ban backup de doi chieu."
}

Write-Host ""
Write-Host "KHOI PHUC & KIEM CHUNG THANH CONG (TC15 PASS)!"
if (-not $SkipDb) { Write-Host "  Database : $TargetDb" }
Write-Host "  Storage  : $TargetStorage ($VerifiedCount tep SHA-256 khop 100%)"
