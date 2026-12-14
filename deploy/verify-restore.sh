#!/usr/bin/env bash
# ==============================================================================
# Mana Community - Automated PostgreSQL Backup Restore Drill Verification
#
# Creates an isolated scratch database, restores the latest (or supplied) .dump,
# validates schema history + core table readability, and drops the scratch DB.
# Usage:
#   verify-restore.sh [/path/to/backup.dump]
# ==============================================================================
set -euo pipefail

ENV_FILE="${ENV_FILE:-/etc/mana-community/env}"
if [ -f "$ENV_FILE" ]; then
  # shellcheck disable=SC1090
  set -a && source "$ENV_FILE" && set +a
fi

BACKUP_DIR="${BACKUP_DIR:-/var/backups/mana-community/postgres}"
DUMP_FILE="${1:-$(ls -1t "${BACKUP_DIR}"/mana-*.dump 2>/dev/null | head -n 1 || true)}"
SCRATCH_DB="manacommunity_restore_verify_$(date '+%s')"

if [ -z "$DUMP_FILE" ] || [ ! -f "$DUMP_FILE" ]; then
  echo "❌ ERROR: No backup dump file found to verify in ${BACKUP_DIR}."
  exit 1
fi

cleanup() {
  sudo -u postgres psql -v ON_ERROR_STOP=0 -c "DROP DATABASE IF EXISTS ${SCRATCH_DB};" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "🔍 Verifying restore drill using dump: $DUMP_FILE"
sudo -u postgres createdb "$SCRATCH_DB"
sudo -u postgres pg_restore --no-owner --no-privileges -d "$SCRATCH_DB" "$DUMP_FILE"

SCHEMA_COUNT=$(sudo -u postgres psql -tAc "SELECT COUNT(*) FROM manacommunity.flyway_schema_history WHERE success = true;" "$SCRATCH_DB")
COMMUNITY_COUNT=$(sudo -u postgres psql -tAc "SELECT COUNT(*) FROM manacommunity.community;" "$SCRATCH_DB")

echo "✅ RESTORE DRILL PASSED: flyway_migrations=${SCHEMA_COUNT}, communities=${COMMUNITY_COUNT}"
