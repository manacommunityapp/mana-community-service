#!/usr/bin/env bash
# Starts the packaged server with the production settings against an empty PostgreSQL database,
# and fails unless it comes up. This catches what unit tests cannot: two endpoints on the same
# address, two beans with the same name, a missing bean or a setting that cannot be resolved.
#
# It does not run the Flyway migrations: Hibernate creates the tables.
#
# Needs: a built jar in target/, an empty database, Redis on localhost:6379, psql, openssl, python.
# Database connection: PGHOST, PGPORT, PGUSER, PGPASSWORD, PGDATABASE.
set -euo pipefail

root=$(cd "$(dirname "$0")/../.." && pwd)
work=${BOOT_CHECK_DIR:-$(mktemp -d)}
mkdir -p "$work"
log="$work/server.log"
jar=$(ls "$root"/target/*.jar | head -n 1)

export PGHOST=${PGHOST:-127.0.0.1} PGPORT=${PGPORT:-5432} PGUSER=${PGUSER:-postgres} PGDATABASE=${PGDATABASE:-boot}
export PGPASSWORD=${PGPASSWORD:-postgres}

"${PYTHON:-python3}" "$root/scripts/boot-check/prepare.py" "$root" "$work"
psql -q -v ON_ERROR_STOP=1 -f "$work/prepare.sql"

# Throwaway values, made up on each run. None of them is used anywhere else.
# Hex, because Git Bash on Windows rewrites a value that starts with "/" into a file path.
export JWT_SECRET=$(openssl rand -hex 48 | tr -d '\r\n')
export APP_AUDIT_HMAC_SECRET=$(openssl rand -hex 32 | tr -d '\r\n')
export MANA_ENCRYPTION_FIELD_KEY=$(openssl rand -hex 16 | tr -d '\r\n')
# The production settings have no default S3 keys, and the S3 clients refuse blank ones at startup.
# Nothing here calls S3.
export S3_ACCESS_KEY=$(openssl rand -hex 10 | tr -d '\r\n')
export S3_SECRET_KEY=$(openssl rand -hex 20 | tr -d '\r\n')
export DB_HOST="$PGHOST" DB_PORT="$PGPORT" DB_NAME="$PGDATABASE" DB_USERNAME="$PGUSER" DB_PASSWORD="$PGPASSWORD"
export LOG_DIR="$work/logs" SERVER_PORT=${SERVER_PORT:-8099} APP_MAIL_ENABLED=false APP_STORAGE_TYPE=postgres
export APP_REQUIRE_HTTPS=false APP_COOKIE_SECURE=false APP_FLYWAY_REPAIR_ON_STARTUP=false

cd "$work"
java -Djasypt.encryptor.password=boot-check -jar "$jar" \
  --spring.profiles.active=local \
  --spring.datasource.url="jdbc:postgresql://$PGHOST:$PGPORT/$PGDATABASE" \
  --spring.datasource.username="$PGUSER" \
  --spring.datasource.password="$PGPASSWORD" \
  --spring.flyway.enabled=false \
  --spring.jpa.hibernate.ddl-auto=update \
  --spring.jpa.properties.hibernate.default_schema=manacommunity > "$log" 2>&1 &
server=$!
trap 'kill "$server" 2>/dev/null || true' EXIT

started="Started ManaCommunityServiceApplication"
failed="APPLICATION FAILED TO START|Application run failed"
deadline=$((SECONDS + ${BOOT_CHECK_TIMEOUT:-600}))
while [ "$SECONDS" -lt "$deadline" ]; do
  if grep -qE "$started" "$log"; then
    grep -E "$started" "$log" | head -n 1
    exit 0
  fi
  if grep -qE "$failed" "$log" || ! kill -0 "$server" 2>/dev/null; then
    break
  fi
  sleep 3
done

echo "The server did not start. Causes, innermost last:"
grep -E "^Caused by:|$failed|^Description:|^Action:" "$log" | cut -c1-600 | awk '!seen[$0]++' | tail -n 15
echo "---- last lines of the log"
tail -n 40 "$log" | cut -c1-400
exit 1
