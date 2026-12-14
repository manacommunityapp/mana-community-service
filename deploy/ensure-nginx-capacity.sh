#!/usr/bin/env bash
# Each live viewer holds a WebSocket, which costs nginx two connections. Ubuntu's default of 768
# per worker runs out at a few hundred viewers. Raises it once; never fails the deploy, and puts
# the previous config back if nginx rejects the change.
#
# Usage: ensure-nginx-capacity.sh [worker-connections]
set -u

WANTED="${1:-4096}"
CONF="${NGINX_CONF:-/etc/nginx/nginx.conf}"
BACKUP=/tmp/nginx.conf.bak
NEW=/tmp/nginx.conf.new

current=$(grep -E '^[[:space:]]*worker_connections[[:space:]]+[0-9]+' "$CONF" | grep -oE '[0-9]+' | head -1)
if [ -z "$current" ]; then
  echo "WARNING: no worker_connections line in $CONF - set it by hand"
  exit 0
fi
if [ "$current" -ge "$WANTED" ]; then
  echo "nginx worker_connections already $current"
  exit 0
fi

cp "$CONF" "$BACKUP"
{
  # Every connection is an open file, so the file limit has to rise with it.
  grep -qE '^[[:space:]]*worker_rlimit_nofile' "$CONF" || printf 'worker_rlimit_nofile %s;\n' "$((WANTED * 2))"
  sed -E "s/^([[:space:]]*worker_connections[[:space:]]+)[0-9]+/\1${WANTED}/" "$CONF"
} > "$NEW"
cp "$NEW" "$CONF"

if nginx -t; then
  systemctl reload nginx
  echo "nginx worker_connections raised from $current to $WANTED"
else
  echo "WARNING: nginx rejected the change - restoring $CONF"
  cp "$BACKUP" "$CONF"
fi
exit 0
