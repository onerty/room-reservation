#!/usr/bin/env bash
# 정산 서비스(Python) 검증: 린트·형식, Alembic 마이그레이션, pytest와 커버리지 80% 하한.
# 단계는 U8 infrastructure-design/cicd-pipeline.md 1절을 따릅니다. scripts/verify.sh의 stage_python이 호출하고,
# 혼자 실행해도 됩니다. 접속 정보는 환경 변수나 저장소 루트의 .env(DB_URL, DB_USERNAME, DB_PASSWORD,
# 선택: MIGRATION_DB_USERNAME, MIGRATION_DB_PASSWORD, VERIFY_DB_NAME, DB_NAME, MYSQL_CONTAINER)에서 읽고, 값은 출력하지 않습니다.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

if [[ -f .env ]]; then
  supplied=()
  for name in DB_URL DB_USERNAME DB_PASSWORD DB_NAME MIGRATION_DB_USERNAME MIGRATION_DB_PASSWORD MYSQL_CONTAINER VERIFY_DB_NAME; do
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

# 1. 정산 서비스가 없으면 건너뜁니다.
if [[ ! -f settlement-service/pyproject.toml ]]; then
  echo "Python 검증 단계 건너뜀"
  exit 0
fi

# 2. uv 확인
if ! command -v uv >/dev/null; then
  echo "uv가 없습니다. https://docs.astral.sh/uv/getting-started/installation/ 을 보고 설치하세요" >&2
  exit 2
fi

# 3. DB_URL에서 호스트·포트·질의 문자열을 읽습니다(stage_spring과 같은 정규식).
: "${DB_URL:?Set DB_URL to a MySQL JDBC URL}"
: "${DB_USERNAME:?Set DB_USERNAME}"
export DB_PASSWORD=${DB_PASSWORD-}
local_url_regex='^(jdbc:mysql://[A-Za-z0-9.-]+(:[0-9]+)?/)([A-Za-z0-9_-]+)(\?.*)?$'
if [[ ! $DB_URL =~ $local_url_regex ]]; then
  echo "DB_URL must name a MySQL host and schema" >&2
  exit 2
fi
original_schema=${BASH_REMATCH[3]}
authority=${DB_URL#jdbc:mysql://}
authority=${authority%%/*}
db_host=${authority%%:*}
db_port=3306
if [[ $authority == *:* ]]; then
  db_port=${authority##*:}
fi

# 4. 정산 격리 스키마 이름
VERIFY_DB_NAME=${VERIFY_DB_NAME:-yeogi_verify}
if [[ ! $VERIFY_DB_NAME =~ ^yeogi_verify([_][A-Za-z0-9_]+)?$ || ${#VERIFY_DB_NAME} -gt 50 ]]; then
  echo "VERIFY_DB_NAME must be yeogi_verify or start with yeogi_verify_" >&2
  exit 2
fi
settlement_schema="${VERIFY_DB_NAME}_stl"
lower() { printf %s "$1" | tr '[:upper:]' '[:lower:]'; }
for protected in "$original_schema" "${DB_NAME:-}" yeogi_settlement; do
  if [[ -n $protected && $(lower "$settlement_schema") == "$(lower "$protected")" ]]; then
    echo "Refusing to use a development or production schema for settlement verification" >&2
    exit 2
  fi
done

# 5. 정산 격리 스키마를 새로 만들고, 끝나거나 중단되면 지웁니다.
source scripts/migration/mysql-cli.sh
drop_schema() {
  mysql_cli --execute "DROP DATABASE IF EXISTS \`$settlement_schema\`;"
}
cleanup() {
  status=$?
  drop_schema || status=1
  exit "$status"
}
drop_schema
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
mysql_cli --execute "CREATE DATABASE \`$settlement_schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"

# 6. 정산 서비스 접속 URL(이 스크립트 안에서만 내보냄). 앱·마이그레이션 모두 MIGRATION_DB_* 계정을 우선합니다.
url_user=${MIGRATION_DB_USERNAME:-$DB_USERNAME}
url_password=${MIGRATION_DB_PASSWORD-$DB_PASSWORD}
encode() {
  VALUE="$1" python3 -c 'import os, urllib.parse; print(urllib.parse.quote(os.environ["VALUE"], safe=""))'
}
settlement_url="mysql+pymysql://$(encode "$url_user"):$(encode "$url_password")@${db_host}:${db_port}/${settlement_schema}"
export SETTLEMENT_DB_URL="$settlement_url"
export SETTLEMENT_MIGRATION_DB_URL="$settlement_url"

# 7~10. 의존성, 린트·형식, 마이그레이션, 테스트와 커버리지
# U3 교차 검증: Java 발급기가 만든 토큰을 정산 서비스 검증기로 확인합니다. 지난 토큰(30분 유효)이 남지 않게 매번 새로 만듭니다.
rm -rf build/identity-token-fixture
# 별도 Gradle 작업(identityTokenFixture)으로 만들어 common `test`의 결과 XML·커버리지 기록을 덮어쓰지 않습니다(#58).
./gradlew -q :yeogi-common:identityTokenFixture --rerun
export IDENTITY_TOKEN_FIXTURE_DIR="$PWD/build/identity-token-fixture"

cd settlement-service
uv sync --locked
uv run ruff check .
uv run ruff format --check .
uv run alembic upgrade head
uv run pytest --cov=settlement --cov-report=term-missing --cov-fail-under=80
# 11. 정리는 trap(cleanup)이 합니다.
