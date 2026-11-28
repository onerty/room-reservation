#!/usr/bin/env bash
# start-apps.sh 로 띄운 앱을 내립니다.
. "$(dirname "$0")/env.sh"
for m in admin customer host batch; do
  if [ -f "$OUT/$m.pid" ]; then
    kill "$(cat "$OUT/$m.pid")" 2>/dev/null || true
    rm -f "$OUT/$m.pid"
    echo "stopped: $m"
  fi
done
