#!/usr/bin/env bash
# ==============================================================================
# Mana Community - Automated PostgreSQL Backup & Off-Host S3 Sync
# Usage:
#   backup-postgres.sh [nightly|pre-deploy|manual]
# ==============================================================================
set -euo pipefail

TAG="${1:-nightly}"
ENV_FILE="${ENV_FILE:-/etc/mana-community/env}"

if [ -f "$ENV_FILE" ]; then
  # shellcheck disable=SC1090
  set -a && source "$ENV_FILE" && set +a
fi

DB_HOST="${DB_HOST:-localhost}"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="${DB_NAME:-manacommunity}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/mana-community/postgres}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-14}"
TIMESTAMP="$(date -u '+%Y%m%d_%H%M%SZ')"
DUMP_FILE="${BACKUP_DIR}/mana-${DB_NAME}-${TAG}-${TIMESTAMP}.dump"

mkdir -p "$BACKUP_DIR"
chmod 750 "$BACKUP_DIR"

echo "🗄️  Starting PostgreSQL backup ($TAG) for db=${DB_NAME} host=${DB_HOST}:${DB_PORT}..."

if ! command -v pg_dump >/dev/null 2>&1; then
  echo "❌ ERROR: pg_dump is not installed."
  exit 1
fi

# Prefer explicit non-ENC DB credentials; fall back to local postgres peer auth on localhost
if [ -n "${DB_PASSWORD:-}" ] && [[ "${DB_PASSWORD}" != ENC\(* ]] && [ -n "${DB_USERNAME:-}" ] && [[ "${DB_USERNAME}" != ENC\(* ]]; then
  PGPASSWORD="$DB_PASSWORD" pg_dump -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -Fc -Z 6 -f "$DUMP_FILE" "$DB_NAME"
elif [ "$DB_HOST" = "localhost" ] || [ "$DB_HOST" = "127.0.0.1" ]; then
  sudo -u postgres pg_dump -p "$DB_PORT" -Fc -Z 6 -f "$DUMP_FILE" "$DB_NAME"
else
  echo "❌ ERROR: Plaintext DB credentials or local postgres socket required for automated pg_dump."
  exit 1
fi

# Integrity verification: ensure archive table-of-contents reads cleanly
if ! pg_restore --list "$DUMP_FILE" >/dev/null 2>&1; then
  echo "❌ ERROR: Backup integrity check failed (pg_restore --list) on $DUMP_FILE!"
  rm -f "$DUMP_FILE"
  exit 1
fi

chmod 640 "$DUMP_FILE"
DUMP_SIZE="$(du -h "$DUMP_FILE" | cut -f1)"
echo "✅ Backup verified cleanly: $DUMP_FILE ($DUMP_SIZE)"

# Off-host encrypted sync to S3 if configured
if [ -n "${BACKUP_S3_BUCKET:-}" ] && command -v aws >/dev/null 2>&1; then
  S3_DEST="s3://${BACKUP_S3_BUCKET}/postgres/$(basename "$DUMP_FILE")"
  echo "☁️  Syncing backup off-host to ${S3_DEST}..."
  aws s3 cp "$DUMP_FILE" "$S3_DEST" --sse AES256 --only-show-errors
  echo "✅ Off-host S3 backup uploaded."
else
  echo "ℹ️  BACKUP_S3_BUCKET or aws CLI not configured — retained locally only."
fi

# Retain local backups for RETENTION_DAYS
find "$BACKUP_DIR" -maxdepth 1 -type f -name "mana-*.dump" -mtime "+${RETENTION_DAYS}" -delete
echo "🧹 Pruned local backups older than ${RETENTION_DAYS} days."
