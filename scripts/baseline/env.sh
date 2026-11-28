#!/usr/bin/env bash
# 기존 기능 기준선 검증 공통 환경. 다른 스크립트가 source 합니다.
# - 접속 정보는 저장소 루트의 .env에서 읽고, 값을 출력하지 않습니다.
# - DB는 기존 개발 스키마 대신 격리된 스키마 BASELINE_DB(기본 yeogi_baseline)를 씁니다.
# - Redis: 앱은 .env의 REDIS_HOST/REDIS_PORT를 쓰지 않습니다. RedissonConfig가 redis://localhost:6379를
#   고정하고, Redisson 스타터가 Spring Data Redis 연결까지 대신하므로 토큰 블랙리스트·SMS 인증번호·예약 잠금이
#   모두 localhost:6379 DB 0에 저장됩니다(코드 수정 없이 격리 불가). 그래서 이 키트는 테스트용 키
#   (전화번호 01099990001, 테스트 중 발급한 토큰)만 만들고, 기록해 둔 키만 reset.sh에서 지웁니다.
#   다른 키는 건드리지 않습니다.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="$ROOT/build/baseline"
mkdir -p "$OUT"

if [ ! -f "$ROOT/.env" ]; then
  echo "저장소 루트에 .env가 없습니다. .env.sample을 참고해 만드세요." >&2
  exit 1
fi
set -a; . "$ROOT/.env"; set +a

BASELINE_DB="${BASELINE_DB:-yeogi_baseline}"
MYSQL_CONTAINER="${MYSQL_CONTAINER:-room-reservation-fork-mysql-1}"
APP_REDIS_PORT="${APP_REDIS_PORT:-6379}"   # 앱이 실제로 쓰는 Redis (코드에 고정)
REDIS_KEYS="$OUT/redis-keys"               # 이 키트가 만든 Redis 키 목록

case "$BASELINE_DB" in
  yeogi-v2|"${DB_NAME:-__none__}") echo "BASELINE_DB가 개발 스키마와 같습니다. 중단합니다." >&2; exit 1 ;;
esac

# DB_URL의 스키마 이름만 격리 스키마로 바꿉니다.
BASE_DB_URL="$(printf '%s' "$DB_URL" | sed -E "s#(jdbc:mysql://[^/]+/)[^?]*#\1${BASELINE_DB}#")"
export DB_URL="$BASE_DB_URL"
export P6SPY_DB_URL="${BASE_DB_URL/jdbc:mysql:/jdbc:p6spy:mysql:}"
export SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=always

CUSTOMER=http://localhost:8083
HOST_API=http://localhost:8084
ADMIN=http://localhost:8082

sql() {  # sql "<SQL>"  격리 스키마에 실행, 결과는 탭 구분
  docker exec -e MYSQL_PWD="$DB_ROOT_PASSWORD" "$MYSQL_CONTAINER" \
    mysql --default-character-set=utf8mb4 -uroot -N -B "$BASELINE_DB" -e "$1" 2>&1 | grep -v "Using a password" || true
}
sql_root() {
  docker exec -e MYSQL_PWD="$DB_ROOT_PASSWORD" "$MYSQL_CONTAINER" \
    mysql --default-character-set=utf8mb4 -uroot -N -B -e "$1" 2>&1 | grep -v "Using a password" || true
}
redis() {  # redis <args...>  앱이 쓰는 Redis(localhost:$APP_REDIS_PORT, DB 0)에 실행
  redis-cli -h 127.0.0.1 -p "$APP_REDIS_PORT" -n 0 "$@"
}
track_key() { printf '%s\n' "$1" >>"$REDIS_KEYS"; }  # 정리 대상 키 기록
