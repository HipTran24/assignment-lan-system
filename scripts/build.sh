#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
echo "==> [1/3] Build frontend (React 19 + Vite)"
cd "$ROOT_DIR/apps/frontend"
npm ci
VITE_USE_MOCK=false npm run build

echo "==> [2/3] Copy static assets vao backend/src/main/resources/static"
STATIC_DIR="$ROOT_DIR/apps/backend/src/main/resources/static"
rm -rf "$STATIC_DIR"/*
cp -R "$ROOT_DIR/apps/frontend/dist/"* "$STATIC_DIR/"

echo "==> [3/3] Package Spring Boot 4 JAR (Java 25 LTS)"
cd "$ROOT_DIR/apps/backend"
if [ -x "./mvnw" ]; then
  ./mvnw clean package -DskipTests
else
  mvn clean package -DskipTests
fi

echo "Done! JAR: apps/backend/target/assignment-lan.jar"
