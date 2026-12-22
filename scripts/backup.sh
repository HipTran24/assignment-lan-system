#!/usr/bin/env bash
# Sao luu MySQL 8.0 (assignment_lan) va thu muc data/storage vao data/backups/ (giu 7 ban gan nhat).
# Ho tro macOS & Linux.
# Su dung: ./scripts/backup.sh [--keep 7]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
ENV_FILE="$ROOT_DIR/.env"
KEEP_COUNT=7

while [[ $# -gt 0 ]]; do
    case "$1" in
        --keep)
            KEEP_COUNT="$2"
            shift 2
            ;;
        -h|--help)
            echo "Usage: ./scripts/backup.sh [--keep 7]"
            exit 0
            ;;
        *)
            echo "Unknown option: $1" >&2
            exit 1
            ;;
    esac
done

# 1. Nap bien moi truong tu .env (khong ghi de bien da dat)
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
DB_NAME="${DB_NAME:-assignment_lan}"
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

STORAGE_DIR="$BASE_DATA_DIR/storage"
BACKUPS_ROOT="$BASE_DATA_DIR/backups"
mkdir -p "$STORAGE_DIR" "$BACKUPS_ROOT"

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

MYSQLDUMP="$(resolve_mysql_tool mysqldump)"

TIMESTAMP="$(date -u +%Y%m%d_%H%M%S)"
BACKUP_DIR="$BACKUPS_ROOT/backup_$TIMESTAMP"
mkdir -p "$BACKUP_DIR"

SQL_FILE="$BACKUP_DIR/database.sql"
STORAGE_TAR="$BACKUP_DIR/storage.tar.gz"
CHECKSUM_FILE="$BACKUP_DIR/storage-sha256.txt"
MANIFEST_FILE="$BACKUP_DIR/manifest.json"

echo "==> [1/4] Dang sao luu CSDL '$DB_NAME' ($DB_HOST:$DB_PORT) bang mysqldump..."
MYSQL_PWD="$DB_PASS" "$MYSQLDUMP" \
    --host="$DB_HOST" \
    --port="$DB_PORT" \
    --user="$DB_USER" \
    --single-transaction \
    --routines \
    --triggers \
    --events \
    --default-character-set=utf8mb4 \
    --set-gtid-purged=OFF \
    --result-file="$SQL_FILE" \
    "$DB_NAME"

SQL_HASH="$(sha256_file "$SQL_FILE")"

echo "==> [2/4] Dang tinh SHA-256 va nen thu muc '$STORAGE_DIR'..."
: > "$CHECKSUM_FILE"
FILE_COUNT=0
while IFS= read -r -d '' file; do
    rel_path="${file#"$STORAGE_DIR/"}"
    hash="$(sha256_file "$file")"
    printf '%s  %s\n' "$hash" "$rel_path" >> "$CHECKSUM_FILE"
    FILE_COUNT=$((FILE_COUNT + 1))
done < <(find "$STORAGE_DIR" -type f -print0 | LC_ALL=C sort -z)

tar -czf "$STORAGE_TAR" -C "$STORAGE_DIR" .

echo "==> [3/4] Dang ghi manifest.json..."
CREATED_UTC="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
cat > "$MANIFEST_FILE" <<EOF
{
  "createdAtUtc": "$CREATED_UTC",
  "dbHost": "$DB_HOST",
  "dbPort": $DB_PORT,
  "dbName": "$DB_NAME",
  "sqlFile": "database.sql",
  "sqlSha256": "$SQL_HASH",
  "archiveFile": "storage.tar.gz",
  "storageFiles": $FILE_COUNT
}
EOF

echo "==> [4/4] Dang don dep ban sao luu cu (giu toi da $KEEP_COUNT ban gan nhat)..."
if [[ "$KEEP_COUNT" -gt 0 ]]; then
    idx=0
    while IFS= read -r old_dir; do
        [[ -z "$old_dir" ]] && continue
        idx=$((idx + 1))
        if [[ "$idx" -gt "$KEEP_COUNT" ]]; then
            rm -rf "$BACKUPS_ROOT/$old_dir"
            echo "    Da xoa ban cu: $old_dir"
        fi
    done < <(ls -1 "$BACKUPS_ROOT" | grep '^backup_' | sort -r)
fi

echo ""
echo "SAO LUU THANH CONG!"
echo "  Thu muc backup : $BACKUP_DIR"
echo "  CSDL SQL SHA256: $SQL_HASH"
echo "  So tep storage : $FILE_COUNT"
