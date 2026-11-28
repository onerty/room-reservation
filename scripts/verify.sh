#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

if [[ -f .env ]]; then
  supplied=()
  for name in DB_URL DB_USERNAME DB_PASSWORD DB_NAME MIGRATION_DB_USERNAME MIGRATION_DB_PASSWORD MYSQL_CONTAINER VERIFY_DB_NAME COVERAGE_BASE; do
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

stage_spring() (
  : "${DB_URL:?Set DB_URL to a MySQL JDBC URL}"
  : "${DB_USERNAME:?Set DB_USERNAME}"
  export DB_PASSWORD=${DB_PASSWORD-}
  local_url_regex='^(jdbc:mysql://[A-Za-z0-9.-]+(:[0-9]+)?/)([A-Za-z0-9_-]+)(\?.*)?$'
  if [[ ! $DB_URL =~ $local_url_regex ]]; then
    echo "DB_URL must name a MySQL host and schema" >&2
    exit 2
  fi
  endpoint=${BASH_REMATCH[1]}
  original_schema=${BASH_REMATCH[3]}
  query=${BASH_REMATCH[4]}
  export VERIFY_DB_NAME=${VERIFY_DB_NAME:-yeogi_verify}
  hibernate_schema="${VERIFY_DB_NAME}_hib"
  if [[ ! $VERIFY_DB_NAME =~ ^yeogi_verify([_][A-Za-z0-9_]+)?$ || ${#VERIFY_DB_NAME} -gt 50 ]]; then
    echo "VERIFY_DB_NAME must be yeogi_verify or start with yeogi_verify_" >&2
    exit 2
  fi
  for schema in "$VERIFY_DB_NAME" "$hibernate_schema"; do
    if [[ $(printf %s "$schema" | tr '[:upper:]' '[:lower:]') == "$(printf %s "$original_schema" | tr '[:upper:]' '[:lower:]')" ||
          $(printf %s "$schema" | tr '[:upper:]' '[:lower:]') == "$(printf %s "${DB_NAME:-}" | tr '[:upper:]' '[:lower:]')" ]]; then
      echo "Refusing to use the development schema for verification" >&2
      exit 2
    fi
  done
  export DB_URL="$endpoint$VERIFY_DB_NAME$query"
  export P6SPY_DB_URL="${DB_URL/jdbc:mysql:/jdbc:p6spy:mysql:}"
  export SPRING_DOCKER_COMPOSE_ENABLED=false
  source scripts/migration/mysql-cli.sh

  hibernate_pid=
  drop_schemas() {
    mysql_cli --execute "DROP DATABASE IF EXISTS \`$VERIFY_DB_NAME\`; DROP DATABASE IF EXISTS \`$hibernate_schema\`;"
  }
  cleanup() {
    status=$?
    if [[ -n $hibernate_pid ]]; then
      kill "$hibernate_pid" 2>/dev/null || true
      wait "$hibernate_pid" 2>/dev/null || true
    fi
    drop_schemas || status=1
    exit "$status"
  }
  trap cleanup EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  drop_schemas
  mysql_cli --execute "CREATE DATABASE \`$VERIFY_DB_NAME\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
    CREATE DATABASE \`$hibernate_schema\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"

  bash scripts/migration/check-destructive.sh yeogi-migration/src/main/resources/db/migration/*.sql
  bash scripts/migration/test-check-destructive.sh
  ./gradlew :yeogi-migration:bootRun
  ./gradlew :yeogi-customer:bootJar
  mkdir -p build/verify
  log=build/verify/hibernate.log
  DB_URL="$endpoint$hibernate_schema$query" java -jar yeogi-customer/build/libs/yeogi-customer-0.0.1-SNAPSHOT.jar \
    --server.port=0 --spring.jpa.hibernate.ddl-auto=update >"$log" 2>&1 &
  hibernate_pid=$!
  for ((attempt=0; attempt<90; attempt++)); do
    grep -q 'Started YeogiCustomerApplication' "$log" && break
    kill -0 "$hibernate_pid" 2>/dev/null || break
    sleep 1
  done
  if ! grep -q 'Started YeogiCustomerApplication' "$log"; then
    echo "Hibernate reference app failed to start. See $log" >&2
    exit 1
  fi
  kill "$hibernate_pid"
  wait "$hibernate_pid" 2>/dev/null || true
  hibernate_pid=
  bash scripts/migration/compare-schema.sh "$VERIFY_DB_NAME" "$hibernate_schema"
  ./gradlew test jacocoTestReport :yeogi-common:testKst
  bash scripts/coverage/test-diff-coverage.sh
  python3 scripts/coverage/diff-coverage.py --base "${COVERAGE_BASE:-origin/feature-try-ai-dlc}" --threshold 80
)

stage_python() {
  echo "Python 검증 단계 건너뜀"
}

stage_e2e() {
  echo "끝단 간 검증 단계 건너뜀"
}

stage_spring
stage_python
stage_e2e
