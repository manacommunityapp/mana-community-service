#!/usr/bin/env bash
# Prints the long pauses of a running backend, and how much of it sits in swap. Changes nothing.
#
#   sudo bash show-pauses.sh backend-dev /var/log/mana-community-dev
#
# In a "gc,cpu" line, Real far above User+Sys means the program waited for the disk (swap).
SERVICE="${1:-backend-dev}"
LOG_DIR="${2:-/var/log/mana-community-dev}"
LONG_MS="${LONG_MS:-1000}"

echo "── Memory (MB) ──"
free -m
PID="$(systemctl show -p MainPID --value "$SERVICE" 2>/dev/null)"
if [ -n "$PID" ] && [ -r "/proc/$PID/status" ]; then
  echo "── $SERVICE: running since $(ps -o lstart= -p "$PID") ──"
  grep -E '^(VmRSS|VmSwap):' "/proc/$PID/status"
fi

LOGS="$(ls -tr "$LOG_DIR"/gc.log* 2>/dev/null)"
if [ -z "$LOGS" ]; then
  echo "No gc.log in $LOG_DIR yet."
  exit 0
fi

echo "── Pauses of ${LONG_MS} ms or more (last 60 lines) ──"
# shellcheck disable=SC2086 # one name per word
cat $LOGS | awk -v long="$LONG_MS" '
  / Pause / && $NF ~ /ms$/ { ms = $NF + 0; pauses++; if (ms >= long) { slow++; if (ms > max) max = ms; print; cpu = 1 } else cpu = 0; next }
  /\[gc,cpu/ { if (cpu) print; cpu = 0; next }
  # Stops that are not garbage collection. Times are in nanoseconds.
  /\[safepoint/ && !/Collect/ { for (i = 1; i < NF; i++) if ($i == "Total:" && $(i + 1) / 1e6 >= long) { other++; print } }
  END { printf "Collections: %d, long: %d, longest: %.1f s, long stops for other reasons: %d\n", pauses, slow, max / 1000, other }
' | tail -n 60
