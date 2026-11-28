#!/usr/bin/env bash
# 기존 기능 기준선 검증 공통 환경. 다른 스크립트가 source 합니다.
# - 접속 정보는 저장소 루트의 .env에서 읽고, 값을 출력하지 않습니다. git worktree에 .env가 없으면
#   메인 체크아웃의 .env를 씁니다.
# - 여러 브랜치(worktree)를 동시에 검증할 수 있도록 실행 자원을 분리합니다.
#   · DB: 브랜치별 격리 스키마 BASELINE_DB (기본 yeogi_baseline_<브랜치 요약>)
#   · 앱 포트: BASELINE_PORT_OFFSET 만큼 네 앱(8082·8083·8084·8085)의 포트를 함께 옮김 (SERVER_PORT로 전달)
#   · 테스트 전화번호·이메일: 실행마다 새로 만듦(run-scenarios.sh)
#   · Redis DB 번호: BASELINE_REDIS_DB (기본값은 스키마 이름에서 정한 1~15. 개발용 DB 0은 쓰지 않음)
# - Redis: 앱(customer)은 .env의 REDIS_HOST/REDIS_PORT와 SPRING_DATA_REDIS_DATABASE를 씁니다(#14).
#   토큰 블랙리스트·SMS 인증번호·예약 잠금이 모두 그 DB에 저장됩니다. 키트는 기록해 둔 테스트 키만
#   reset.sh에서 지우고, 다른 키는 건드리지 않습니다.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="${BASELINE_OUT:-$ROOT/build/baseline}"   # 같은 작업 디렉터리에서 두 실행을 함께 돌릴 때만 바꿉니다
mkdir -p "$OUT"

ENV_FILE="$ROOT/.env"
if [ ! -f "$ENV_FILE" ]; then
  # git worktree면 메인 체크아웃의 .env를 씁니다.
  common_dir="$(git -C "$ROOT" rev-parse --path-format=absolute --git-common-dir 2>/dev/null || true)"
  [ -n "$common_dir" ] && [ -f "$(dirname "$common_dir")/.env" ] && ENV_FILE="$(dirname "$common_dir")/.env"
fi
if [ ! -f "$ENV_FILE" ]; then
  echo "저장소 루트에 .env가 없습니다. .env.sample을 참고해 만드세요." >&2
  exit 1
fi
set -a; . "$ENV_FILE"; set +a
# U3: 사람이 .env에 둔 시드 계정 변수는 검증용 격리 스키마(없는 Host)에 적용되지 않게 지웁니다.
unset IDENTITY_SEED_HOST_ID IDENTITY_SEED_HOST_LOGIN_ID IDENTITY_SEED_HOST_PASSWORD IDENTITY_SEED_ADMIN_LOGIN_ID IDENTITY_SEED_ADMIN_PASSWORD

# 브랜치 요약: 브랜치 이름의 첫 '/' 앞부분(bugfix-13/x → bugfix_13). 소문자·숫자·_만 남기고 30자로 자릅니다.
BRANCH="$(git -C "$ROOT" rev-parse --abbrev-ref HEAD 2>/dev/null || echo local)"
[ "$BRANCH" = HEAD ] && BRANCH=detached
BRANCH_SLUG="$(printf '%s' "${BRANCH%%/*}" | tr 'A-Z' 'a-z' | tr -c 'a-z0-9' '_' | cut -c1-30)"
BRANCH_SLUG="${BRANCH_SLUG%_}"

BASELINE_DB="${BASELINE_DB:-yeogi_baseline_${BRANCH_SLUG:-local}}"
MYSQL_CONTAINER="${MYSQL_CONTAINER:-room-reservation-fork-mysql-1}"
APP_REDIS_HOST="${REDIS_HOST:-127.0.0.1}"  # 앱이 쓰는 Redis (.env의 REDIS_HOST/REDIS_PORT)
APP_REDIS_PORT="${REDIS_PORT:-6379}"
# 브랜치(스키마)마다 다른 DB 번호 1~15. 두 브랜치가 같은 번호를 받으면 BASELINE_REDIS_DB로 직접 지정합니다.
BASELINE_REDIS_DB="${BASELINE_REDIS_DB:-$(( $(printf '%s' "$BASELINE_DB" | cksum | cut -d' ' -f1) % 15 + 1 ))}"
BASELINE_PORT_OFFSET="${BASELINE_PORT_OFFSET:-0}"
REDIS_KEYS="$OUT/redis-keys"               # 이 키트가 만든 Redis 키 목록

case "$BASELINE_DB" in
  yeogi-v2|"${DB_NAME:-__none__}") echo "BASELINE_DB가 개발 스키마와 같습니다. 중단합니다." >&2; exit 1 ;;
esac
case "$BASELINE_DB" in
  *[!A-Za-z0-9_]*) echo "BASELINE_DB에는 영문·숫자·_만 쓸 수 있습니다: $BASELINE_DB" >&2; exit 1 ;;
esac
case "$BASELINE_PORT_OFFSET" in
  ''|*[!0-9]*) echo "BASELINE_PORT_OFFSET은 0 이상의 정수여야 합니다." >&2; exit 1 ;;
esac
case "$BASELINE_REDIS_DB" in
  ''|*[!0-9]*) echo "BASELINE_REDIS_DB는 0 이상의 정수여야 합니다." >&2; exit 1 ;;
esac

# DB_URL의 스키마 이름만 격리 스키마로 바꿉니다.
BASE_DB_URL="$(printf '%s' "$DB_URL" | sed -E "s#(jdbc:mysql://[^/]+/)[^?]*#\1${BASELINE_DB}#")"
export DB_URL="$BASE_DB_URL"
export P6SPY_DB_URL="${BASE_DB_URL/jdbc:mysql:/jdbc:p6spy:mysql:}"
export SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=never
export SPRING_DATA_REDIS_DATABASE="$BASELINE_REDIS_DB"   # 앱(customer)이 읽는 Redis DB 번호
# U3: 앱(admin·customer·host)은 서명 키 없이 시작하지 않으므로 시험용 키를 만들어 내보냅니다.
while IFS= read -r identity_line; do export "$identity_line"; done < <(bash "$ROOT/scripts/identity/dev-keys.sh" "$OUT/identity-keys")

ADMIN_PORT=$((8082 + BASELINE_PORT_OFFSET))
CUSTOMER_PORT=$((8083 + BASELINE_PORT_OFFSET))
HOST_PORT=$((8084 + BASELINE_PORT_OFFSET))
BATCH_PORT=$((8085 + BASELINE_PORT_OFFSET))
CUSTOMER=http://localhost:$CUSTOMER_PORT
HOST_API=http://localhost:$HOST_PORT
ADMIN=http://localhost:$ADMIN_PORT

app_port() {  # app_port admin|customer|host|batch
  case "$1" in admin) echo "$ADMIN_PORT" ;; customer) echo "$CUSTOMER_PORT" ;; host) echo "$HOST_PORT" ;; batch) echo "$BATCH_PORT" ;; esac
}
port_busy() { lsof -nP -iTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1; }

sql() {  # sql "<SQL>"  격리 스키마에 실행, 결과는 탭 구분
  docker exec -e MYSQL_PWD="$DB_ROOT_PASSWORD" "$MYSQL_CONTAINER" \
    mysql --default-character-set=utf8mb4 -uroot -N -B "$BASELINE_DB" -e "$1" 2>&1 | grep -v "Using a password" || true
}
sql_root() {
  docker exec -e MYSQL_PWD="$DB_ROOT_PASSWORD" "$MYSQL_CONTAINER" \
    mysql --default-character-set=utf8mb4 -uroot -N -B -e "$1" 2>&1 | grep -v "Using a password" || true
}
redis() {  # redis <args...>  앱이 쓰는 Redis($APP_REDIS_HOST:$APP_REDIS_PORT, DB $BASELINE_REDIS_DB)에 실행
  redis-cli -h "$APP_REDIS_HOST" -p "$APP_REDIS_PORT" -n "$BASELINE_REDIS_DB" "$@"
}
track_key() { printf '%s\n' "$1" >>"$REDIS_KEYS"; }  # 정리 대상 키 기록
