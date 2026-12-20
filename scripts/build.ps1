$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot

Write-Host "==> [1/3] Build frontend (React 19 + Vite)"
Set-Location "$RootDir\apps\frontend"
npm ci
$env:VITE_USE_MOCK = "false"
npm run build

Write-Host "==> [2/3] Copy static assets vao backend\src\main\resources\static"
$StaticDir = "$RootDir\apps\backend\src\main\resources\static"
Get-ChildItem -Path $StaticDir -Exclude ".gitkeep" | Remove-Item -Recurse -Force
Copy-Item -Path "$RootDir\apps\frontend\dist\*" -Destination $StaticDir -Recurse -Force

Write-Host "==> [3/3] Package Spring Boot 4 JAR (Java 25 LTS)"
Set-Location "$RootDir\apps\backend"
if (Test-Path ".\mvnw.cmd") {
    .\mvnw.cmd clean package -DskipTests
} else {
    mvn clean package -DskipTests
}

Write-Host "Done! JAR: apps\backend\target\assignment-lan.jar"
