#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="$ROOT_DIR/.env"
JAR="$ROOT_DIR/apps/backend/target/assignment-lan.jar"

MIGRATE_FLAG=false
CALLER_FLYWAY_ENABLED="${FLYWAY_ENABLED:-}"
EXTRA_ARGS=()

usage() {
  cat <<'EOF'
Usage: ./scripts/start.sh [OPTIONS] [--spring.key=value ...]

Options:
  --migrate     Enable Flyway database migrations on startup (uses DB_ADMIN_USER/DB_ADMIN_PASSWORD if set)
  -h, --help    Show this help message

Environment:
  Loads KEY=VALUE variables from .env in project root if present.
  Set FLYWAY_ENABLED=true as an alternative to passing --migrate.
EOF
}

for arg in "$@"; do
  case "$arg" in
    --migrate)
      MIGRATE_FLAG=true
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    --*=*)
      EXTRA_ARGS+=("$arg")
      ;;
    *)
      echo "Error: Unknown option '$arg'" >&2
      usage >&2
      exit 1
      ;;
  esac
done

load_dotenv() {
  local env_file="$1"
  [ -f "$env_file" ] || return 0
  echo "==> Loading environment variables from .env"
  local line key value
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    line="${line#"${line%%[![:space:]]*}"}"
    if [ -z "$line" ] || [[ "$line" == \#* ]]; then
      continue
    fi
    if [[ "$line" == export[[:space:]]* ]]; then
      line="${line#export}"
      line="${line#"${line%%[![:space:]]*}"}"
    fi
    if [[ "$line" != *=* ]]; then
      continue
    fi
    key="${line%%=*}"
    value="${line#*=}"
    key="${key%"${key##*[![:space:]]}"}"
    if [[ ! "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]]; then
      continue
    fi
    if [ -n "${!key:-}" ]; then
      continue
    fi
    if [[ "$value" =~ ^\"(.*)\"[[:space:]]*$ ]]; then
      value="${BASH_REMATCH[1]}"
    elif [[ "$value" =~ ^\'(.*)\'[[:space:]]*$ ]]; then
      value="${BASH_REMATCH[1]}"
    else
      if [[ "$value" =~ ^([^#]*[^[:space:]#])[[:space:]]+#.*$ ]]; then
        value="${BASH_REMATCH[1]}"
      elif [[ "$value" =~ ^[[:space:]]*#.*$ ]]; then
        value=""
      fi
      value="${value#"${value%%[![:space:]]*}"}"
      value="${value%"${value##*[![:space:]]}"}"
    fi
    export "$key=$value"
  done < "$env_file"
}

load_dotenv "$ENV_FILE"

if [ -n "$CALLER_FLYWAY_ENABLED" ]; then
  export FLYWAY_ENABLED="$CALLER_FLYWAY_ENABLED"
fi

ensure_java_home() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    export PATH="$JAVA_HOME/bin:$PATH"
    return 0
  fi
  if java -version >/dev/null 2>&1; then
    local ver
    ver="$(java -version 2>&1 | head -n 1)"
    if [[ "$ver" == *'"25'* ]]; then
      return 0
    fi
  fi
  if [ "$(uname -s)" = "Darwin" ]; then
    local candidate=""
    if [ -x /usr/libexec/java_home ]; then
      candidate="$(/usr/libexec/java_home -v 25 2>/dev/null || true)"
    fi
    if [ -z "$candidate" ] || [ ! -x "$candidate/bin/java" ]; then
      local dir
      for dir in \
        "$HOME"/Library/Java/JavaVirtualMachines/*25*/Contents/Home \
        /Library/Java/JavaVirtualMachines/*25*/Contents/Home \
        /opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home \
        /usr/local/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home \
        /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
        "$HOME"/.sdkman/candidates/java/25*; do
        if [ -x "$dir/bin/java" ]; then
          candidate="$dir"
          break
        fi
      done
    fi
    if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then
      export JAVA_HOME="$candidate"
      export PATH="$JAVA_HOME/bin:$PATH"
    fi
  fi
}

ensure_java_home

# Ensure required local runtime directories exist on the same partition
mkdir -p "$ROOT_DIR/data/tmp" "$ROOT_DIR/data/storage" "$ROOT_DIR/data/backups"

if [ -n "${STORAGE_BASE_DIR:-}" ]; then
  case "$STORAGE_BASE_DIR" in
    /*) RESOLVED_STORAGE_DIR="$STORAGE_BASE_DIR" ;;
    *)  RESOLVED_STORAGE_DIR="$ROOT_DIR/${STORAGE_BASE_DIR#./}" ;;
  esac
  mkdir -p "$RESOLVED_STORAGE_DIR/tmp" "$RESOLVED_STORAGE_DIR/storage" "$RESOLVED_STORAGE_DIR/backups"
fi

if [ ! -f "$JAR" ]; then
  echo "Error: JAR not found: $JAR — run ./scripts/build.sh first." >&2
  exit 1
fi

if ! command -v java >/dev/null 2>&1; then
  echo "Error: 'java' not found in PATH. Install JDK 25 LTS." >&2
  exit 1
fi

APP_ARGS=()

# Activate 'local' profile only if SPRING_PROFILES_ACTIVE is set or application-local.yml exists
if [ -n "${SPRING_PROFILES_ACTIVE:-}" ]; then
  APP_ARGS+=("--spring.profiles.active=${SPRING_PROFILES_ACTIVE}")
elif [ -f "$ROOT_DIR/apps/backend/src/main/resources/application-local.yml" ] || \
     [ -f "$ROOT_DIR/application-local.yml" ] || \
     [ -f "$ROOT_DIR/config/application-local.yml" ]; then
  APP_ARGS+=("--spring.profiles.active=local")
fi

# Handle --migrate or FLYWAY_ENABLED=true
FLYWAY_ENV_LOWER="$(printf '%s' "${FLYWAY_ENABLED:-false}" | tr '[:upper:]' '[:lower:]')"
if [ "$MIGRATE_FLAG" = true ] || [ "$FLYWAY_ENV_LOWER" = "true" ] || [ "$FLYWAY_ENV_LOWER" = "1" ]; then
  export FLYWAY_ENABLED="true"
  export SPRING_FLYWAY_ENABLED="true"
  APP_ARGS+=("--spring.flyway.enabled=true")
  if [ -n "${DB_ADMIN_USER:-}" ]; then
    export SPRING_FLYWAY_USER="$DB_ADMIN_USER"
    export SPRING_FLYWAY_PASSWORD="${DB_ADMIN_PASSWORD:-}"
    echo "==> Flyway migration enabled (using DB_ADMIN_USER=${DB_ADMIN_USER})"
  else
    echo "==> Flyway migration enabled (using default datasource)"
  fi
fi

if [ "${#EXTRA_ARGS[@]}" -gt 0 ]; then
  APP_ARGS+=("${EXTRA_ARGS[@]}")
fi

HTTP_PORT="${SERVER_PORT:-8080}"
UDP_PORT="${DISCOVERY_UDP_PORT:-8081}"

cd "$ROOT_DIR"
echo "==> Starting Assignment LAN System (HTTP :${HTTP_PORT}, UDP Discovery :${UDP_PORT})..."
exec java -Xms512m -Xmx1g -XX:+UseG1GC -jar "$JAR" ${APP_ARGS[@]+"${APP_ARGS[@]}"}
