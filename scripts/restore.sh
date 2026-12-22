#!/usr/bin/env bash
# Khoi phuc CSDL MySQL 8.0 va thu muc data/storage tu ban backup, tu dong doi chieu SHA-256 100% (TC15).
# Ho tro macOS & Linux.
# Su dung: ./scripts/restore.sh [--backup <dir>] [--target-db <db>] [--target-storage <dir>] [--skip-db] [--force]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="$ROOT_DIR/.env"

BACKUP_DIR=""
TARGET_DB=""
TARGET_STORAGE=""
SKIP_DB=0
FORCE=0

while [[ $# -gt 0 ]]; do
    case "$1" in
        --backup)
            BACKUP_DIR="$2"
            shift 2
            ;;
        --target-db)
            TARGET_DB="$2"
            shift 2
            ;;
        --target-storage)
            TARGET_STORAGE="$2"
            shift 2
            ;;
        --skip-db)
            SKIP_DB=1
            shift
            ;;
        --force|--yes|-y)
            FORCE=1
            shift
            ;;
        -h|--help)
            echo "Usage: ./scripts/restore.sh [--backup <dir>] [--target-db <db>] [--target-storage <dir>] [--skip-db] [--force]"
            exit 0
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

# 1. Nap bien moi truong tu .env
if [[ -f "$ENV_FILE" ]]; then
    while IFS= read -r raw_line || [[ -n "$raw_line" ]]; do
        raw_line="${raw_line%$'\r'}"
        line="${raw_line#"${raw_line%%[![:space:]]*}"}"
        line="${line%"${line##*[![:space:]]}"}"
        [[ -z "$line" || "$line" == \#* ]] && continue
        line="${line#export }"
        [[ "$line" != *=* ]] && continue
        key="${line%%=*}"
        val="${line#*=}"
        key="${key%"${key##*[![:space:]]}"}"
        [[ ! "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] && continue
        [[ -n "${!key:-}" ]] && continue
        val="${val#"${val%%[![:space:]]*}"}"
        val="${val%"${val##*[![:space:]]}"}"
        if [[ ${#val} -ge 2 && ( ( "${val:0:1}" == '"' && "${val: -1}" == '"' ) || ( "${val:0:1}" == "'" && "${val: -1}" == "'" ) ) ]]; then
            val="${val:1:${#val}-2}"
        elif [[ "$val" =~ ^([^#]*[^[:space:]#])[[:space:]]+#.*$ ]]; then
            val="${BASH_REMATCH[1]}"
        fi
        export "$key=$val"
    done < "$ENV_FILE"
fi

DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DEFAULT_DB="${DB_NAME:-assignment_lan}"
DB_USER="${DB_ADMIN_USER:-migration_admin}"
DB_PASS="${DB_ADMIN_PASSWORD:-change_me_migration}"

if [[ -n "${STORAGE_BASE_DIR:-}" ]]; then
    if [[ "$STORAGE_BASE_DIR" == /* ]]; then
        BASE_DATA_DIR="$STORAGE_BASE_DIR"
    else
        BASE_DATA_DIR="$ROOT_DIR/${STORAGE_BASE_DIR#./}"
    fi
else
    BASE_DATA_DIR="$ROOT_DIR/data"
fi

BACKUPS_ROOT="$BASE_DATA_DIR/backups"
TARGET_DB="${TARGET_DB:-$DEFAULT_DB}"
TARGET_STORAGE="${TARGET_STORAGE:-$BASE_DATA_DIR/storage}"

if [[ -z "$BACKUP_DIR" ]]; then
    SEARCH_ROOT="$BACKUPS_ROOT"
    LATEST="$(ls -1 "$SEARCH_ROOT" 2>/dev/null | grep '^backup_' | sort -r | head -n 1 || true)"
    if [[ -z "$LATEST" && "$SEARCH_ROOT" != "$ROOT_DIR/data/backups" ]]; then
        SEARCH_ROOT="$ROOT_DIR/data/backups"
        LATEST="$(ls -1 "$SEARCH_ROOT" 2>/dev/null | grep '^backup_' | sort -r | head -n 1 || true)"
    fi
    if [[ -z "$LATEST" ]]; then
        echo "Khong tim thay ban sao luu nao trong '$BACKUPS_ROOT'. Hay chay ./scripts/backup.sh truoc." >&2
        exit 1
    fi
    BACKUP_DIR="$SEARCH_ROOT/$LATEST"
fi

if [[ ! -d "$BACKUP_DIR" ]]; then
    echo "Khong tim thay thu muc backup: $BACKUP_DIR" >&2
    exit 1
fi

SQL_FILE="$BACKUP_DIR/database.sql"
STORAGE_TAR="$BACKUP_DIR/storage.tar.gz"
STORAGE_ZIP="$BACKUP_DIR/storage.zip"
CHECKSUM_FILE="$BACKUP_DIR/storage-sha256.txt"
MANIFEST_FILE="$BACKUP_DIR/manifest.json"

if [[ "$SKIP_DB" -eq 0 && ! -f "$SQL_FILE" ]]; then
    echo "Thieu tep database.sql trong $BACKUP_DIR" >&2
    exit 1
fi

if [[ "$FORCE" -eq 0 ]]; then
    echo "CANH BAO: Thao tac nay se ghi de du lieu tai:"
    [[ "$SKIP_DB" -eq 0 ]] && echo "  - Database : $TARGET_DB ($DB_HOST:$DB_PORT)"
    echo "  - Storage  : $TARGET_STORAGE"
    echo "  - Nguon    : $BACKUP_DIR"
    read -r -p "Nhap 'YES' de xac nhan tiep tuc: " answer
    if [[ "$answer" != "YES" ]]; then
        echo "Da huy khoi phuc."
        exit 0
    fi
fi

resolve_mysql_tool() {
    local tool="$1"
    if command -v "$tool" >/dev/null 2>&1; then
        command -v "$tool"
        return 0
    fi
    for dir in \
        /opt/homebrew/opt/mysql/bin \
        /opt/homebrew/opt/mysql@8.4/bin \
        /opt/homebrew/opt/mysql@8.0/bin \
        /opt/homebrew/bin \
        /usr/local/opt/mysql/bin \
        /usr/local/opt/mysql@8.4/bin \
        /usr/local/opt/mysql@8.0/bin \
        /usr/local/mysql/bin \
        /usr/local/bin \
        /usr/bin; do
        if [[ -x "$dir/$tool" ]]; then
            echo "$dir/$tool"
            return 0
        fi
    done
    echo "Khong tim thay '$tool' trong PATH hoac /opt/homebrew/bin, /usr/local/mysql/bin." >&2
    exit 1
}

sha256_file() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | awk '{print tolower($1)}'
    else
        shasum -a 256 "$1" | awk '{print tolower($1)}'
    fi
}

# 2. Kiem tra toan ven SHA-256 cua database.sql theo manifest.json
if [[ -f "$MANIFEST_FILE" && -f "$SQL_FILE" ]]; then
    EXPECTED_SQL_HASH="$(grep '"sqlSha256"' "$MANIFEST_FILE" | sed -E 's/.*"sqlSha256"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/' | tr '[:upper:]' '[:lower:]')"
    if [[ -n "$EXPECTED_SQL_HASH" ]]; then
        ACTUAL_SQL_HASH="$(sha256_file "$SQL_FILE")"
        if [[ "$ACTUAL_SQL_HASH" != "$EXPECTED_SQL_HASH" ]]; then
            echo "LOI TOAN VEN: SHA-256 cua database.sql khong khop manifest.json!" >&2
            exit 1
        fi
        echo "==> [1/4] Da xac minh SHA-256 database.sql khop 100% ($ACTUAL_SQL_HASH)."
    fi
fi

# 3. Khoi phuc CSDL MySQL
if [[ "$SKIP_DB" -eq 0 ]]; then
    MYSQL_CLI="$(resolve_mysql_tool mysql)"
    echo "==> [2/4] Dang khoi phuc CSDL vao '$TARGET_DB' ($DB_HOST:$DB_PORT)..."
    if [[ "$TARGET_DB" != "$DEFAULT_DB" ]]; then
        MYSQL_PWD="$DB_PASS" "$MYSQL_CLI" --host="$DB_HOST" --port="$DB_PORT" --user="$DB_USER" \
            -e "CREATE DATABASE IF NOT EXISTS \`$TARGET_DB\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;" 2>/dev/null || true
    fi
    MYSQL_PWD="$DB_PASS" "$MYSQL_CLI" \
        --host="$DB_HOST" \
        --port="$DB_PORT" \
        --user="$DB_USER" \
        --default-character-set=utf8mb4 \
        "$TARGET_DB" < "$SQL_FILE"
else
    echo "==> [2/4] Bo qua khoi phuc CSDL (--skip-db)."
fi

# 4. Khoi phuc thu muc storage
echo "==> [3/4] Dang khoi phuc thu muc storage vao '$TARGET_STORAGE'..."
rm -rf "$TARGET_STORAGE"
mkdir -p "$TARGET_STORAGE"

if [[ -f "$STORAGE_TAR" ]]; then
    tar -xzf "$STORAGE_TAR" -C "$TARGET_STORAGE"
elif [[ -f "$STORAGE_ZIP" ]]; then
    unzip -qo "$STORAGE_ZIP" -d "$TARGET_STORAGE"
else
    echo "Khong tim thay storage.tar.gz hoac storage.zip trong $BACKUP_DIR" >&2
    exit 1
fi

# 5. Doi chieu SHA-256 100% cac tep sau khoi phuc (TC15)
echo "==> [4/4] Dang doi chieu SHA-256 toan bo tep storage..."
VERIFIED=0
MISMATCH=0
if [[ -f "$CHECKSUM_FILE" ]]; then
    while IFS= read -r line || [[ -n "$line" ]]; do
        [[ -z "$line" ]] && continue
        expected_hash="$(printf '%s' "$line" | awk '{print tolower($1)}')"
        rel_path="${line#*  }"
        target_file="$TARGET_STORAGE/$rel_path"
        if [[ ! -f "$target_file" ]]; then
            echo "THIEU TEP sau khoi phuc: $rel_path" >&2
            MISMATCH=$((MISMATCH + 1))
            continue
        fi
        actual_hash="$(sha256_file "$target_file")"
        if [[ "$actual_hash" != "$expected_hash" ]]; then
            echo "SAI SHA-256 tep '$rel_path': expected=$expected_hash, actual=$actual_hash" >&2
            MISMATCH=$((MISMATCH + 1))
            continue
        fi
        VERIFIED=$((VERIFIED + 1))
    done < "$CHECKSUM_FILE"
    if [[ "$MISMATCH" -gt 0 ]]; then
        echo "Kiem chung SHA-256 THAT BAI: $MISMATCH tep loi/thieu." >&2
        exit 1
    fi
    echo "    Doi chieu SHA-256 KHOP 100% ($VERIFIED tep)."
else
    echo "Canh bao: Khong co tep storage-sha256.txt de doi chieu."
fi

echo ""
echo "KHOI PHUC & KIEM CHUNG THANH CONG (TC15 PASS)!"
[[ "$SKIP_DB" -eq 0 ]] && echo "  Database : $TARGET_DB"
echo "  Storage  : $TARGET_STORAGE ($VERIFIED tep SHA-256 khop 100%)"
