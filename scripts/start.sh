#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
JAR="$ROOT_DIR/apps/backend/target/assignment-lan.jar"

if [ ! -f "$JAR" ]; then
  echo "JAR not found: $JAR — hay chay ./scripts/build.sh truoc."
  exit 1
fi

echo "Starting Assignment LAN System (HTTP :8080, UDP Discovery :8081)..."
exec java -Xms512m -Xmx1g -XX:+UseG1GC -jar "$JAR" --spring.profiles.active=local
