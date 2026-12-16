#!/usr/bin/env bash
# Each live viewer holds a WebSocket, which costs nginx two connections. Ubuntu's default of 768
# per worker runs out at a few hundred viewers. Raises it once; never fails the deploy, and puts
# the previous config back if nginx rejects the change.
#
# Usage: ensure-nginx-capacity.sh [worker-connections]
set -u

WANTED="${1:-4096}"
MIN_BODY_MB="${2:-25}"
CONF="${NGINX_CONF:-/etc/nginx/nginx.conf}"
SITES_DIR="${SITES_DIR:-/etc/nginx/sites-enabled}"
BACKUP=/tmp/nginx.conf.bak
NEW=/tmp/nginx.conf.new

changed=0

current=$(grep -E '^[[:space:]]*worker_connections[[:space:]]+[0-9]+' "$CONF" | grep -oE '[0-9]+' | head -1)
if [ -z "$current" ]; then
  echo "WARNING: no worker_connections line in $CONF - skipping worker_connections check"
elif [ "$current" -lt "$WANTED" ]; then
  cp "$CONF" "$BACKUP"
  {
    # Every connection is an open file, so the file limit has to rise with it.
    grep -qE '^[[:space:]]*worker_rlimit_nofile' "$CONF" || printf 'worker_rlimit_nofile %s;\n' "$((WANTED * 2))"
    sed -E "s/^([[:space:]]*worker_connections[[:space:]]+)[0-9]+/\1${WANTED}/" "$CONF"
  } > "$NEW"
  cp "$NEW" "$CONF"
  if nginx -t; then
    changed=1
    echo "nginx worker_connections raised from $current to $WANTED"
  else
    echo "WARNING: nginx rejected worker_connections change - restoring $CONF"
    cp "$BACKUP" "$CONF"
  fi
else
  echo "nginx worker_connections already $current"
fi

# Ensure nginx allows media uploads (>1 MB default, e.g. up to 5 MB profile/family photos
# and 20 MB media limit in application.yaml) instead of failing with HTTP 413 at nginx.
ensure_body_size_in_file() {
  local target="$1"
  local label="$2"
  local insert_in_http="$3"
  local tmp_bak="/tmp/nginx-body.bak"
  local tmp_new="/tmp/nginx-body.new"

  local existing_val
  existing_val=$(grep -iE '^[[:space:]]*client_max_body_size[[:space:]]+[0-9]+[mMgGkK]?' "$target" | grep -oE '[0-9]+[mMgGkK]?' | head -1)
  if [ -n "$existing_val" ]; then
    local num unit
    num=$(printf '%s' "$existing_val" | grep -oE '^[0-9]+')
    unit=$(printf '%s' "$existing_val" | grep -oE '[mMgGkK]$' | tr '[:upper:]' '[:lower:]')
    if [ "$num" -eq 0 ] || [ "$unit" = "g" ] || { [ "$unit" = "m" ] && [ "$num" -ge "$MIN_BODY_MB" ]; }; then
      return 0
    fi
    cp "$target" "$tmp_bak"
    sed -E "s/^([[:space:]]*client_max_body_size[[:space:]]+)[0-9]+[mMgGkK]?/\1${MIN_BODY_MB}m/g" "$target" > "$tmp_new"
  elif [ "$insert_in_http" = "yes" ] && grep -qE '^[[:space:]]*http[[:space:]]*\{' "$target"; then
    cp "$target" "$tmp_bak"
    BODY_LINE="    client_max_body_size ${MIN_BODY_MB}m;" awk '{ print } /^[[:space:]]*http[[:space:]]*\{/ { print ENVIRON["BODY_LINE"] }' "$target" > "$tmp_new"
  else
    return 0
  fi

  cp "$tmp_new" "$target"
  if nginx -t; then
    changed=1
    echo "nginx client_max_body_size ensured >= ${MIN_BODY_MB}m in $label"
  else
    echo "WARNING: nginx rejected client_max_body_size change in $label - restoring"
    cp "$tmp_bak" "$target"
  fi
}

ensure_body_size_in_file "$CONF" "$CONF" "yes"
if [ -d "$SITES_DIR" ]; then
  for site in "$SITES_DIR"/*; do
    [ -f "$site" ] || continue
    ensure_body_size_in_file "$site" "$site" "no"
  done
fi

if [ "$changed" -eq 1 ]; then
  systemctl reload nginx
fi
exit 0
