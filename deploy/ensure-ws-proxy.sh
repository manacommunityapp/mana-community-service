#!/usr/bin/env bash
# The web app connects to /ws. Without this block nginx answers it with the web page and nothing
# updates live. Adds it to the site that serves the domain, once. It never fails the deploy: a
# config nginx rejects is put back as it was.
#
# Usage: ensure-ws-proxy.sh <domain> <backend-port>
set -u

DOMAIN="$1"
PORT="$2"
SITES_DIR="${SITES_DIR:-/etc/nginx/sites-enabled}"
BACKUP=/tmp/nginx-site.bak
NEW=/tmp/nginx-site.new
API_LOCATION='location[[:space:]]+(\^~[[:space:]]+)?/api/?[[:space:]]*\{'

# The file whose server_name is the domain itself (not dev.<domain>) and that proxies the API.
SITE=""
for file in "$SITES_DIR"/*; do
  [ -e "$file" ] || continue
  if grep -qE "server_name([^;]*[[:space:]])?${DOMAIN//./\\.}([[:space:]][^;]*)?;" "$file" \
    && grep -qE "$API_LOCATION" "$file"; then
    SITE="$file"
    break
  fi
done

if [ -z "$SITE" ]; then
  echo "WARNING: no nginx site for $DOMAIN with an /api location in $SITES_DIR - add 'location /ws' by hand"
  exit 0
fi
if grep -qE 'location[[:space:]]+/ws[[:space:]]*\{' "$SITE"; then
  echo "nginx /ws block already present in $SITE"
  exit 0
fi

BLOCK="    location /ws {
        proxy_pass http://127.0.0.1:${PORT};
        proxy_http_version 1.1;
        proxy_set_header Upgrade \$http_upgrade;
        proxy_set_header Connection \"upgrade\";
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_read_timeout 3600s;
    }
"

cp "$SITE" "$BACKUP"
# Through the environment: awk -v would eat the backslashes in the pattern.
BLOCK="$BLOCK" API="$API_LOCATION" awk '$0 ~ ENVIRON["API"] { print ENVIRON["BLOCK"] } { print }' "$SITE" > "$NEW"
# cp writes through a symlink, so a link into sites-available stays a link.
cp "$NEW" "$SITE"

if nginx -t; then
  systemctl reload nginx
  echo "Added the /ws block to $SITE"
else
  echo "WARNING: nginx rejected the /ws block - restoring $SITE"
  cp "$BACKUP" "$SITE"
fi
exit 0
