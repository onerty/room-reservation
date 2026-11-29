#!/usr/bin/env bash
# 끝단 간 워킹 스켈레톤 검증(U9 cicd-pipeline 2절·2.1절, NFR7.35). scripts/verify.sh 단계 3이 부르고, 혼자 실행할 수도 있습니다.
#   Spring 트랜잭션(실제 예약 API, U2 기록 기능) → MySQL 아웃박스 → Python 수집 → 원천 거래(U8 수수료율 고정)
# 전용 격리 스키마 ${VERIFY_DB_NAME}_e2e(기존 서비스)와 ${VERIFY_DB_NAME}_e2e_stl(정산)만 쓰고, 끝나거나 실패·중단되면 지웁니다.
# 접속 정보는 환경 변수나 저장소 루트의 .env(DB_URL, DB_USERNAME, DB_PASSWORD, 선택: MIGRATION_DB_*, DB_NAME, VERIFY_DB_NAME)에서 읽고,
# 값은 출력하지 않습니다.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
root=$PWD

if [[ -f .env ]]; then
  supplied=()
  for name in DB_URL DB_USERNAME DB_PASSWORD DB_NAME MIGRATION_DB_USERNAME MIGRATION_DB_PASSWORD MYSQL_CONTAINER VERIFY_DB_NAME \
              SPRING_DATA_REDIS_DATABASE; do
    if [[ ${!name+x} ]]; then
      supplied+=("$name=${!name}")
    fi
  done
  set -a
  source ./.env
  set +a
  if (( ${#supplied[@]} )); then
    export "${supplied[@]}"
  fi
fi
unset IDENTITY_SEED_HOST_ID IDENTITY_SEED_HOST_LOGIN_ID IDENTITY_SEED_HOST_PASSWORD IDENTITY_SEED_ADMIN_LOGIN_ID IDENTITY_SEED_ADMIN_PASSWORD

# 1. 이름 검사
: "${DB_URL:?Set DB_URL to a MySQL JDBC URL}"
: "${DB_USERNAME:?Set DB_USERNAME}"
export DB_PASSWORD=${DB_PASSWORD-}
url_regex='^(jdbc:mysql://[A-Za-z0-9.-]+(:[0-9]+)?/)([A-Za-z0-9_-]+)(\?.*)?$'
if [[ ! $DB_URL =~ $url_regex ]]; then
  echo "DB_URL must name a MySQL host and schema" >&2
  exit 2
fi
endpoint=${BASH_REMATCH[1]}
original_schema=${BASH_REMATCH[3]}
query=${BASH_REMATCH[4]}
VERIFY_DB_NAME=${VERIFY_DB_NAME:-yeogi_verify}
if [[ ! $VERIFY_DB_NAME =~ ^yeogi_verify([_][A-Za-z0-9_]+)?$ || ${#VERIFY_DB_NAME} -gt 50 ]]; then
  echo "VERIFY_DB_NAME must be yeogi_verify or start with yeogi_verify_ (50 chars max)" >&2
  exit 2
fi
source_schema="${VERIFY_DB_NAME}_e2e"
settlement_schema="${VERIFY_DB_NAME}_e2e_stl"
lower() { printf %s "$1" | tr '[:upper:]' '[:lower:]'; }
for schema in "$source_schema" "$settlement_schema"; do
  for protected in "$original_schema" "${DB_NAME:-}" yeogi_settlement; do
    if [[ -n $protected && $(lower "$schema") == "$(lower "$protected")" ]]; then
      echo "Refusing to use a development or production schema for end-to-end verification" >&2
      exit 2
    fi
  done
done
work="$root/build/e2e"

# 2. 정리
source scripts/migration/mysql-cli.sh
producer_pid=
drop_schemas() {
  local failed=0
  for schema in "$source_schema" "$settlement_schema"; do
    if ! mysql_cli --execute "SET SESSION lock_wait_timeout = 10; DROP DATABASE IF EXISTS \`$schema\`;"; then
      echo "끝단 간 스키마를 지우지 못했습니다: $schema" >&2
      failed=1
    fi
  done
  return "$failed"
}
stop_producer() {
  if [[ -n $producer_pid ]] && kill -0 "$producer_pid" 2>/dev/null; then
    kill -TERM -- "-$producer_pid" 2>/dev/null || true
    for _ in 1 2 3 4 5; do
      kill -0 "$producer_pid" 2>/dev/null || break
      sleep 1
    done
    kill -KILL -- "-$producer_pid" 2>/dev/null || true
    wait "$producer_pid" 2>/dev/null || true
  fi
  producer_pid=
}
cleanup() {
  status=$?
  stop_producer
  drop_schemas || status=1
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# 3. 준비
drop_schemas
mysql_cli --execute "CREATE DATABASE \`$source_schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
  CREATE DATABASE \`$settlement_schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
rm -rf "$work"
mkdir -p "$work"
export SPRING_DOCKER_COMPOSE_ENABLED=false
DB_URL="$endpoint$source_schema$query" ./gradlew -q --no-daemon :yeogi-migration:bootRun >"$work/flyway.log" 2>&1 ||
  { echo "Flyway 적용 실패. $work/flyway.log 참고" >&2; tail -40 "$work/flyway.log" >&2; exit 1; }

authority=${DB_URL#jdbc:mysql://}
authority=${authority%%/*}
db_host=${authority%%:*}
db_port=3306
if [[ $authority == *:* ]]; then
  db_port=${authority##*:}
fi
encode() {
  VALUE="$1" python3 -c 'import os, urllib.parse; print(urllib.parse.quote(os.environ["VALUE"], safe=""))'
}
url_user=${MIGRATION_DB_USERNAME:-$DB_USERNAME}
url_password=${MIGRATION_DB_PASSWORD-$DB_PASSWORD}
settlement_url="mysql+pymysql://$(encode "$url_user"):$(encode "$url_password")@${db_host}:${db_port}/${settlement_schema}"
(
  cd settlement-service
  SETTLEMENT_DB_URL="$settlement_url" SETTLEMENT_MIGRATION_DB_URL="$settlement_url" uv run alembic upgrade head
) >"$work/alembic.log" 2>&1 || { echo "Alembic 적용 실패. $work/alembic.log 참고" >&2; tail -40 "$work/alembic.log" >&2; exit 1; }

# 4. Spring 생산자를 새 프로세스 그룹으로 백그라운드 실행(macOS에는 setsid가 없어 작업 제어를 씁니다)
set -m
DB_URL="$endpoint$source_schema$query" P6SPY_DB_URL="jdbc:p6spy:mysql://${authority}/${source_schema}${query}" \
  SETTLEMENT_E2E_DIR="$work" \
  ./gradlew --no-daemon :yeogi-customer:test --rerun --tests 'com.onerty.yeogi.customer.reservation.SettlementE2eProducerTest' \
  >"$work/producer.log" 2>&1 &
producer_pid=$!
set +m
echo "$producer_pid" >"$work/producer.pid"

# 5. Python 수집과 검증
pytest_status=0
(
  cd settlement-service
  SETTLEMENT_DB_URL="$settlement_url" SETTLEMENT_SOURCE_SCHEMA="$source_schema" SETTLEMENT_E2E_DIR="$work" \
    SETTLEMENT_INGESTION_ENABLED=false \
    uv run pytest tests/e2e -m e2e --no-cov -p no:cacheprovider -s --junitxml="$work/pytest-e2e.xml"
) || pytest_status=$?

# 6. 결과 확인
producer_status=0
for ((waited = 0; waited < 60; waited++)); do
  kill -0 "$producer_pid" 2>/dev/null || break
  sleep 1
done
if kill -0 "$producer_pid" 2>/dev/null; then
  echo "Spring 생산자가 60초 안에 끝나지 않았습니다" >&2
  stop_producer
  producer_status=1
else
  wait "$producer_pid" || producer_status=$?
  producer_pid=
fi
if (( producer_status != 0 )); then
  echo "Spring 생산자 실패(종료 코드 $producer_status). 로그 끝:" >&2
  tail -40 "$work/producer.log" >&2
fi

check_junit() {
  python3 - "$1" "$2" "$3" <<'PY'
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

path, label, minimum = sys.argv[1], sys.argv[2], int(sys.argv[3])
if not Path(path).is_file():
    sys.exit(f"{label}: 결과 파일이 없습니다 ({path})")
root = ET.parse(path).getroot()
suites = [root] if root.tag == "testsuite" else list(root.iter("testsuite"))
totals = {key: sum(int(s.get(key, 0)) for s in suites) for key in ("tests", "skipped", "failures", "errors")}
print(f"{label}: tests={totals['tests']} skipped={totals['skipped']} failures={totals['failures']} errors={totals['errors']}")
if totals["tests"] < minimum or totals["skipped"] or totals["failures"] or totals["errors"]:
    sys.exit(f"{label}: 실행 {minimum}건 이상, 건너뜀·실패·오류 0건이어야 합니다")
PY
}
junit_status=0
check_junit "yeogi-customer/build/test-results/test/TEST-com.onerty.yeogi.customer.reservation.SettlementE2eProducerTest.xml" \
  "Spring 생산자" 1 || junit_status=1
check_junit "$work/pytest-e2e.xml" "Python 끝단 간" 9 || junit_status=1  # U9 6건 + U5 2건 + U6 1건

if (( pytest_status != 0 || producer_status != 0 || junit_status != 0 )); then
  echo "끝단 간 검증 실패" >&2
  exit 1
fi

# 7. 2단계: 초기 반영(U7 cicd-pipeline 2절, NFR7.88). 앞 단계가 모두 통과했을 때만 같은 격리 스키마에서 이어서 실행합니다.
#    T(운영 시작 시각)는 여기서 한 번 정해 배치와 정산 서비스에 같은 값으로 넘깁니다. 앞 단계의 실제 결제는 모두 T보다 앞입니다.
sleep 2
started_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)
backfill_status=0
DB_URL="$endpoint$source_schema$query" P6SPY_DB_URL="jdbc:p6spy:mysql://${authority}/${source_schema}${query}" \
  SETTLEMENT_E2E_DIR="$work" SETTLEMENT_BACKFILL_E2E_STARTED_AT="$started_at" \
  ./gradlew --no-daemon :yeogi-batch:test --rerun --tests 'com.onerty.yeogi.batch.backfill.SettlementBackfillE2eProducerTest' \
  >"$work/backfill-producer.log" 2>&1 || backfill_status=$?
if (( backfill_status != 0 )); then
  echo "초기 반영 생산자 실패(종료 코드 $backfill_status). 로그 끝:" >&2
  tail -40 "$work/backfill-producer.log" >&2
else
  (
    cd settlement-service
    SETTLEMENT_DB_URL="$settlement_url" SETTLEMENT_SOURCE_SCHEMA="$source_schema" SETTLEMENT_E2E_DIR="$work" \
      SETTLEMENT_INGESTION_ENABLED=false SETTLEMENT_OPERATION_STARTED_AT="$started_at" \
      uv run pytest tests/backfill_e2e -m e2e --no-cov -p no:cacheprovider -s --junitxml="$work/pytest-backfill-e2e.xml"
  ) || backfill_status=$?
fi
check_junit "yeogi-batch/build/test-results/test/TEST-com.onerty.yeogi.batch.backfill.SettlementBackfillE2eProducerTest.xml" \
  "초기 반영 생산자" 1 || backfill_status=1
check_junit "$work/pytest-backfill-e2e.xml" "초기 반영 Python 끝단 간" 4 || backfill_status=1
if (( backfill_status != 0 )); then
  echo "끝단 간 검증 실패" >&2
  exit 1
fi
echo "끝단 간 검증 통과"
