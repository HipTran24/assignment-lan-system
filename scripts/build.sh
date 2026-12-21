#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
FRONTEND_DIR="$ROOT_DIR/apps/frontend"
BACKEND_DIR="$ROOT_DIR/apps/backend"
STATIC_DIR="$BACKEND_DIR/src/main/resources/static"
JAR_FILE="$BACKEND_DIR/target/assignment-lan.jar"

SKIP_FRONTEND=false
RUN_TESTS=false

usage() {
  cat <<'EOF'
Usage: ./scripts/build.sh [OPTIONS]

Options:
  --skip-frontend   Skip building React frontend and keep existing static assets
  --run-tests       Run backend Maven unit/integration tests (default: -DskipTests)
  -h, --help        Show this help message
EOF
}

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

for arg in "$@"; do
  case "$arg" in
    --skip-frontend)
      SKIP_FRONTEND=true
      ;;
    --run-tests)
      RUN_TESTS=true
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Error: Unknown option '$arg'" >&2
      usage >&2
      exit 1
      ;;
  esac
done

mkdir -p "$STATIC_DIR"
[ -f "$STATIC_DIR/.gitkeep" ] || : > "$STATIC_DIR/.gitkeep"

if [ "$SKIP_FRONTEND" = true ]; then
  echo "==> [1/3] Skipping frontend build (--skip-frontend)"
  echo "==> [2/3] Keeping existing assets in apps/backend/src/main/resources/static"
else
  echo "==> [1/3] Build frontend (React 19 + Vite, VITE_USE_MOCK=false)"
  if ! command -v npm >/dev/null 2>&1; then
    echo "Error: 'npm' not found in PATH. Install Node.js 22+ LTS or pass --skip-frontend." >&2
    exit 1
  fi

  cd "$FRONTEND_DIR"
  if [ ! -d "node_modules" ]; then
    if [ -f "package-lock.json" ]; then
      npm ci
    else
      npm install
    fi
  else
    npm install --prefer-offline --no-audit --no-fund
  fi
  VITE_USE_MOCK=false npm run build

  if [ ! -d "$FRONTEND_DIR/dist" ]; then
    echo "Error: Frontend build output directory not found: $FRONTEND_DIR/dist" >&2
    exit 1
  fi

  echo "==> [2/3] Clean & copy static assets into apps/backend/src/main/resources/static"
  find "$STATIC_DIR" -mindepth 1 ! -name '.gitkeep' -exec rm -rf {} +
  cp -R "$FRONTEND_DIR/dist/." "$STATIC_DIR/"
fi

echo "==> [3/3] Package Spring Boot 4 fat JAR (Java 25 LTS)"
ensure_java_home
cd "$BACKEND_DIR"

MVN_ARGS=(clean package)
if [ "$RUN_TESTS" = false ]; then
  MVN_ARGS+=(-DskipTests)
fi

if [ -x "./mvnw" ]; then
  ./mvnw "${MVN_ARGS[@]}"
elif [ -f "./mvnw" ]; then
  sh ./mvnw "${MVN_ARGS[@]}"
elif command -v mvn >/dev/null 2>&1; then
  mvn "${MVN_ARGS[@]}"
else
  echo "Error: Neither ./mvnw nor system 'mvn' is available." >&2
  exit 1
fi

if [ ! -f "$JAR_FILE" ]; then
  echo "Error: Expected JAR was not produced at $JAR_FILE" >&2
  exit 1
fi

JAR_BYTES="$(wc -c < "$JAR_FILE" | tr -d '[:space:]')"
JAR_MIB="$(awk -v b="$JAR_BYTES" 'BEGIN { printf "%.2f", b / 1048576 }')"

if command -v sha256sum >/dev/null 2>&1; then
  JAR_SHA256="$(sha256sum "$JAR_FILE" | awk '{print $1}')"
elif command -v shasum >/dev/null 2>&1; then
  JAR_SHA256="$(shasum -a 256 "$JAR_FILE" | awk '{print $1}')"
elif command -v openssl >/dev/null 2>&1; then
  JAR_SHA256="$(openssl dgst -sha256 "$JAR_FILE" | awk '{print $NF}')"
else
  JAR_SHA256="(sha256 tool unavailable)"
fi

echo ""
echo "Build complete!"
echo "  JAR    : apps/backend/target/assignment-lan.jar"
echo "  Size   : ${JAR_MIB} MiB (${JAR_BYTES} bytes)"
echo "  SHA256 : ${JAR_SHA256}"
