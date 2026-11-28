#!/usr/bin/env bash
# 격리 스키마를 비우고, 이 작업 디렉터리의 이전 실행이 만든 Redis 테스트 키(build/baseline/redis-keys)만 지웁니다. 앱을 띄우기 전에 실행합니다.
. "$(dirname "$0")/env.sh"
sql_root "DROP DATABASE IF EXISTS \`$BASELINE_DB\`; CREATE DATABASE \`$BASELINE_DB\`; GRANT ALL PRIVILEGES ON \`$BASELINE_DB\`.* TO '$DB_USERNAME'@'%'; FLUSH PRIVILEGES;"
n=0
if [ -f "$REDIS_KEYS" ]; then
  while IFS= read -r k; do [ -n "$k" ] && redis DEL "$k" >/dev/null && n=$((n+1)); done <"$REDIS_KEYS"
  rm -f "$REDIS_KEYS"
fi
echo "reset: 스키마 $BASELINE_DB 를 비우고 Redis(DB $BASELINE_REDIS_DB) 테스트 키 ${n}개를 지웠습니다."
