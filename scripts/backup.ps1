<#
.SYNOPSIS
    Sao luu MySQL 8.0 (assignment_lan) va thu muc data/storage vao data/backups/ (giu 7 ban gan nhat).
.EXAMPLE
    .\scripts\backup.ps1
    .\scripts\backup.ps1 -KeepCount 7
#>
[CmdletBinding()]
param(
    [int]$KeepCount = 7
)

$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $RootDir ".env"

# 1. Nap bien moi truong tu .env (khong ghi de bien da dat truoc)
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
$DbName = if ($env:DB_NAME) { $env:DB_NAME } else { "assignment_lan" }
$DbUser = if ($env:DB_ADMIN_USER) { $env:DB_ADMIN_USER } else { "migration_admin" }
$DbPass = if ($null -ne $env:DB_ADMIN_PASSWORD -and $env:DB_ADMIN_PASSWORD -ne "") { $env:DB_ADMIN_PASSWORD } else { "change_me_migration" }

$BaseDataDir = if ($env:STORAGE_BASE_DIR) {
    if ([System.IO.Path]::IsPathRooted($env:STORAGE_BASE_DIR)) { $env:STORAGE_BASE_DIR }
    else { Join-Path $RootDir ($env:STORAGE_BASE_DIR -replace '^\.[\\/]', '') }
} else {
    Join-Path $RootDir "data"
}

$StorageDir = Join-Path $BaseDataDir "storage"
$BackupsRoot = Join-Path $BaseDataDir "backups"

if (-not (Test-Path -LiteralPath $StorageDir)) { New-Item -ItemType Directory -Path $StorageDir -Force | Out-Null }
if (-not (Test-Path -LiteralPath $BackupsRoot)) { New-Item -ItemType Directory -Path $BackupsRoot -Force | Out-Null }

# 2. Tim mysqldump.exe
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

$MySqlDump = Resolve-MySqlTool -ToolName "mysqldump"

$Timestamp = (Get-Date).ToUniversalTime().ToString("yyyyMMdd_HHmmss")
$BackupDir = Join-Path $BackupsRoot "backup_$Timestamp"
New-Item -ItemType Directory -Path $BackupDir -Force | Out-Null

$SqlFile = Join-Path $BackupDir "database.sql"
$StorageZip = Join-Path $BackupDir "storage.zip"
$ChecksumFile = Join-Path $BackupDir "storage-sha256.txt"
$ManifestFile = Join-Path $BackupDir "manifest.json"

Write-Host "==> [1/4] Dang sao luu CSDL '$DbName' ($DbHost`:$DbPort) bang mysqldump..."
$PrevMysqlPwd = $env:MYSQL_PWD
$env:MYSQL_PWD = $DbPass
try {
    & $MySqlDump `
        "--host=$DbHost" `
        "--port=$DbPort" `
        "--user=$DbUser" `
        "--single-transaction" `
        "--routines" `
        "--triggers" `
        "--events" `
        "--default-character-set=utf8mb4" `
        "--set-gtid-purged=OFF" `
        "--result-file=$SqlFile" `
        $DbName

    if ($LASTEXITCODE -ne 0) {
        throw "mysqldump that bai voi ma loi $LASTEXITCODE."
    }
} finally {
    $env:MYSQL_PWD = $PrevMysqlPwd
}

$SqlHash = (Get-FileHash -LiteralPath $SqlFile -Algorithm SHA256).Hash.ToLowerInvariant()

Write-Host "==> [2/4] Dang tinh SHA-256 va nen thu muc '$StorageDir'..."
$StorageFiles = Get-ChildItem -LiteralPath $StorageDir -Recurse -File -ErrorAction SilentlyContinue
$StorageRootFull = (Resolve-Path -LiteralPath $StorageDir).Path.TrimEnd('\', '/')

$ChecksumLines = New-Object System.Collections.Generic.List[string]
foreach ($File in $StorageFiles) {
    $RelPath = $File.FullName.Substring($StorageRootFull.Length).TrimStart('\', '/').Replace('\', '/')
    $Hash = (Get-FileHash -LiteralPath $File.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $ChecksumLines.Add("$Hash  $RelPath")
}
[System.IO.File]::WriteAllLines($ChecksumFile, $ChecksumLines, (New-Object System.Text.UTF8Encoding($false)))

if ($StorageFiles.Count -gt 0) {
    $ItemsToZip = Get-ChildItem -LiteralPath $StorageDir
    Compress-Archive -Path ($ItemsToZip | ForEach-Object { $_.FullName }) -DestinationPath $StorageZip -CompressionLevel Optimal -Force
} else {
    # Tao file zip rong hop le khi data/storage chua co tep nao
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $Zip = [System.IO.Compression.ZipFile]::Open($StorageZip, [System.IO.Compression.ZipArchiveMode]::Create)
    $Zip.Dispose()
}

Write-Host "==> [3/4] Dang ghi manifest.json..."
$Manifest = [ordered]@{
    createdAtUtc = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    dbHost       = $DbHost
    dbPort       = [int]$DbPort
    dbName       = $DbName
    sqlFile      = "database.sql"
    sqlSha256    = $SqlHash
    archiveFile  = "storage.zip"
    storageFiles = $StorageFiles.Count
}
$ManifestJson = $Manifest | ConvertTo-Json -Depth 4
[System.IO.File]::WriteAllText($ManifestFile, $ManifestJson, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "==> [4/4] Dang don dep ban sao luu cu (giu toi da $KeepCount ban gan nhat)..."
if ($KeepCount -gt 0) {
    $AllBackups = Get-ChildItem -LiteralPath $BackupsRoot -Directory -Filter "backup_*" |
        Sort-Object Name -Descending
    if ($AllBackups.Count -gt $KeepCount) {
        $ToDelete = $AllBackups | Select-Object -Skip $KeepCount
        foreach ($OldDir in $ToDelete) {
            Remove-Item -LiteralPath $OldDir.FullName -Recurse -Force
            Write-Host "    Da xoa ban cu: $($OldDir.Name)"
        }
    }
}

Write-Host ""
Write-Host "SAO LUU THANH CONG!"
Write-Host "  Thu muc backup : $BackupDir"
Write-Host "  CSDL SQL SHA256: $SqlHash"
Write-Host "  So tep storage : $($StorageFiles.Count)"
