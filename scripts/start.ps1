$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
$Jar = "$RootDir\apps\backend\target\assignment-lan.jar"

if (-not (Test-Path $Jar)) {
    throw "JAR not found: $Jar — hay chay .\scripts\build.ps1 truoc."
}

Write-Host "Starting Assignment LAN System (HTTP :8080, UDP Discovery :8081)..."
java -Xms512m -Xmx1g -XX:+UseG1GC -jar $Jar --spring.profiles.active=local
