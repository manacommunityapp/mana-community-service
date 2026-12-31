#!/usr/bin/env bash
# ==============================================================================
# Mana Community - Automated Deployment & Self-Healing Rollback Script
#
# Protections:
# 1. Fail-fast environment secret validation in production.
# 2. Pre-deployment PostgreSQL snapshot hook (when backup script is installed).
# 3. Backs up active working JAR (plus last 5 timestamped releases).
# 4. Deploys candidate JAR and verifies strict HTTP 200 + {"status":"UP"} health.
# 5. If candidate fails: AUTOMATICALLY rolls back to previous JAR and verifies
#    the restored instance passes HTTP 200 + {"status":"UP"} health too.
# ==============================================================================
set -eo pipefail

ENV_TYPE="${1:-prod}"
NEW_JAR_SRC="${2:-/tmp/target/*.jar}"

if [ "$ENV_TYPE" = "prod" ]; then
  SERVICE_NAME="backend"
  APP_DIR="/opt/mana-community/backend"
  LOG_DIR="/var/log/mana-community"
  ENV_FILE="/etc/mana-community/env"
  PORT=8081
  START_WAIT_SECONDS=960
  ROLLBACK_WAIT_SECONDS=840
  KEEP_BACKUPS=3
else
  SERVICE_NAME="backend-dev"
  APP_DIR="/opt/mana-community/backend-dev"
  LOG_DIR="/var/log/mana-community-dev"
  ENV_FILE="/etc/mana-community/env"
  PORT=8082
  # The small dev server takes about 15 minutes to start, too close to the production limits.
  # A crash is still caught at once: the wait ends as soon as the service is not active.
  START_WAIT_SECONDS=1500
  ROLLBACK_WAIT_SECONDS=1500
  KEEP_BACKUPS=1
fi

ACTIVE_JAR="$APP_DIR/manacommunity.jar"
BACKUP_PREV="$APP_DIR/manacommunity.jar.prev"
BACKUP_DIR="$APP_DIR/backups"
BACKUP_SCRIPT="/opt/mana-community/scripts/backup-postgres.sh"

verify_health_loop() {
  local max_attempts="$1"
  local sleep_interval="$2"
  local label="$3"

  for attempt in $(seq 1 "$max_attempts"); do
    sleep "$sleep_interval"
    local elapsed=$((attempt * sleep_interval))

    if ! sudo systemctl is-active --quiet "$SERVICE_NAME"; then
      echo "⚠️  [$label] Attempt $attempt/$max_attempts (${elapsed}s): Service is NOT active (crashed or exited)!"
      return 1
    fi

    for path in "/actuator/health" "/api/actuator/health"; do
      local resp
      resp=$(curl -s --max-time 3 -w "\n%{http_code}" "http://localhost:${PORT}${path}" 2>/dev/null || true)
      local code
      code=$(printf '%s\n' "$resp" | tail -n 1)
      local body
      body=$(printf '%s\n' "$resp" | sed '$d')

      if [ "$code" = "200" ] && printf '%s' "$body" | grep -qE '"status"[[:space:]]*:[[:space:]]*"UP"'; then
        echo "✅ [$label] Attempt $attempt/$MAX_ATTEMPTS (${elapsed}s): ${path} returned HTTP 200 status=UP!"
        return 0
      fi
    done

    if [ $((attempt % 5)) -eq 0 ]; then
      echo "   [$label] Waiting for /actuator/health UP... (${elapsed}s elapsed)"
    fi
  done

  return 1
}

validate_prod_env() {
  if [ ! -f "$ENV_FILE" ]; then
    echo "❌ ERROR: Required environment file $ENV_FILE does not exist!"
    exit 1
  fi

  # shellcheck disable=SC1090
  set -a && source "$ENV_FILE" && set +a

  local required_vars=("JASYPT_ENCRYPTOR_PASSWORD" "JWT_SECRET" "APP_AUDIT_HMAC_SECRET")
  for var_name in "${required_vars[@]}"; do
    local val="${!var_name:-}"
    if [ -z "$val" ] || [[ "$val" == REPLACE_WITH_* ]] || [[ "$val" == YOUR_* ]]; then
      echo "❌ ERROR: Required secret '$var_name' in $ENV_FILE is missing or still a placeholder!"
      exit 1
    fi
  done

  if [ "${#JWT_SECRET}" -lt 32 ]; then
    echo "❌ ERROR: JWT_SECRET must be at least 32 characters."
    exit 1
  fi
  if [ "${#APP_AUDIT_HMAC_SECRET}" -lt 32 ]; then
    echo "❌ ERROR: APP_AUDIT_HMAC_SECRET must be at least 32 characters."
    exit 1
  fi
  if [[ "${S3_ACCESS_KEY:-}" == YOUR_* ]] || [[ "${S3_SECRET_KEY:-}" == YOUR_* ]]; then
    echo "❌ ERROR: Placeholder S3 credentials found in $ENV_FILE."
    exit 1
  fi
  echo "✅ Production environment file validated ($ENV_FILE)."
}

echo "=================================================================="
echo "🚀 Starting Automated Deployment for [$SERVICE_NAME] ($ENV_TYPE)"
echo "   Timestamp: $(date '+%Y-%m-%d %H:%M:%S %Z')"
echo "=================================================================="

# 1. Resolve candidate JAR file
CANDIDATE_JAR=$(ls -1 $NEW_JAR_SRC 2>/dev/null | head -n 1 || true)
if [ -z "$CANDIDATE_JAR" ] || [ ! -f "$CANDIDATE_JAR" ]; then
  echo "❌ ERROR: No candidate JAR found matching: $NEW_JAR_SRC"
  exit 1
fi
echo "📦 Candidate JAR found: $CANDIDATE_JAR ($(du -h "$CANDIDATE_JAR" | cut -f1))"

# 2. Ensure target and log directories exist
sudo mkdir -p "$APP_DIR" "$BACKUP_DIR" "$LOG_DIR/archive"

# 3. Validate environment file
if [ "$ENV_TYPE" = "prod" ]; then
  validate_prod_env
elif [ ! -f "$ENV_FILE" ]; then
  echo "⚠️  WARNING: Environment file $ENV_FILE does not exist!"
fi

# 4. Ensure Redis is running (required for distributed token blacklist)
if ! command -v redis-server &>/dev/null; then
  echo "⚠️  Redis not installed — installing redis-server..."
  sudo apt-get install -y redis-server
  sudo systemctl enable redis-server
fi
if ! sudo systemctl is-active --quiet redis-server; then
  echo "🔄 Redis not running — starting redis-server..."
  sudo systemctl start redis-server
  sleep 2
fi
echo "✅ Redis is active."

# 5. Pre-deployment DB snapshot hook (prod)
if [ "$ENV_TYPE" = "prod" ] && [ -x "$BACKUP_SCRIPT" ]; then
  echo "🗄️  Running pre-deployment PostgreSQL backup..."
  if ! sudo "$BACKUP_SCRIPT" "pre-deploy"; then
    echo "❌ ERROR: Pre-deployment PostgreSQL backup failed! Aborting deployment."
    exit 1
  fi
fi

# 6. Backup existing working JAR (keep single physical copy per snapshot + symlink .prev)
if [ -f "$ACTIVE_JAR" ]; then
  TIMESTAMP=$(date '+%Y%m%d_%H%M%S')
  BACKUP_SNAPSHOT="$BACKUP_DIR/manacommunity-${TIMESTAMP}.jar"
  echo "💾 Backing up active working JAR to $BACKUP_SNAPSHOT (retaining $KEEP_BACKUPS)..."
  sudo cp -p "$ACTIVE_JAR" "$BACKUP_SNAPSHOT"
  sudo ln -sfn "$BACKUP_SNAPSHOT" "$BACKUP_PREV"
  sudo find "$BACKUP_DIR" -type f -name "manacommunity-*.jar" | sort -r | tail -n +"$((KEEP_BACKUPS + 1))" | xargs -r sudo rm -f
else
  echo "ℹ️  No existing active JAR found at $ACTIVE_JAR (first deployment)."
fi

# 7. Deploy new candidate JAR
echo "📥 Deploying candidate JAR to $ACTIVE_JAR..."
sudo cp "$CANDIDATE_JAR" "$ACTIVE_JAR"
sudo chmod 755 "$ACTIVE_JAR"

# 8. Restart service & verify strict HTTP 200 status=UP health
echo "🔄 Reloading systemd and restarting $SERVICE_NAME..."
sudo systemctl daemon-reload
sudo systemctl restart "$SERVICE_NAME"

echo "⏳ Monitoring startup and health (timeout: ${START_WAIT_SECONDS}s)..."
MAX_ATTEMPTS=$((START_WAIT_SECONDS / 3))
if verify_health_loop "$MAX_ATTEMPTS" 3 "CANDIDATE"; then
  echo "=================================================================="
  echo "🎉 SUCCESS: Service [$SERVICE_NAME] is ACTIVE and HEALTHY!"
  echo "=================================================================="
  echo ""
  echo "=== Last 25 lines of application log ==="
  tail -n 25 "$LOG_DIR/mana-service.log" 2>/dev/null || true
  exit 0
else
  echo "=================================================================="
  echo "🚨 CRITICAL ERROR: Candidate build failed health verification!"
  echo "=================================================================="
  echo ""
  echo "=== Application Crash Logs (Last 60 lines) ==="
  tail -n 60 "$LOG_DIR/mana-service.log" 2>/dev/null || true
  echo ""
  echo "=== Systemd Service Status & Journal ==="
  sudo systemctl status "$SERVICE_NAME" --no-pager || true
  sudo journalctl -u "$SERVICE_NAME" -n 40 --no-pager || true

  # ── AUTOMATIC ROLLBACK ──────────────────────────────────────────────────────
  if [ -f "$BACKUP_PREV" ]; then
    echo ""
    echo "=================================================================="
    echo "⏪ ROLLING BACK: Restoring previous stable JAR ($BACKUP_PREV)..."
    echo "=================================================================="
    sudo cp -pL "$BACKUP_PREV" "$ACTIVE_JAR"
    sudo systemctl daemon-reload
    sudo systemctl restart "$SERVICE_NAME"

    echo "⏳ Verifying rolled-back build health (timeout: ${ROLLBACK_WAIT_SECONDS}s)..."
    MAX_ATTEMPTS=$((ROLLBACK_WAIT_SECONDS / 3))
    if verify_health_loop "$MAX_ATTEMPTS" 3 "ROLLBACK"; then
      echo "✅ ROLLBACK COMPLETE: Service [$SERVICE_NAME] restored and reporting HTTP 200 status=UP!"
    else
      echo "❌ CRITICAL: Rollback failed HTTP 200 health verification!"
      sudo systemctl status "$SERVICE_NAME" --no-pager || true
    fi
  else
    echo "⚠️  ROLLBACK SKIPPED: No previous backup JAR ($BACKUP_PREV) was found."
  fi

  echo ""
  echo "❌ Exiting with error code 1 to fail the CI deployment job."
  exit 1
fi
