#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

if [[ -f .env ]]; then
  supplied=()
  for name in DB_URL DB_USERNAME DB_PASSWORD DB_NAME MIGRATION_DB_USERNAME MIGRATION_DB_PASSWORD MYSQL_CONTAINER VERIFY_DB_NAME COVERAGE_BASE \
              VERIFY_REDIS_DB SPRING_DATA_REDIS_DATABASE; do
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
# #51: 검증이 쓰는 Redis DB 번호(1~15). Gradle 테스트, 기준 스키마용 customer 앱, 끝단 간 단계가 모두
# SPRING_DATA_REDIS_DATABASE로 받습니다. 개발용 DB 0은 쓰지 않습니다. 정하는 순서:
#   VERIFY_REDIS_DB → (없으면) 이미 주어진 SPRING_DATA_REDIS_DATABASE → (둘 다 없으면) 기준선 키트와 같은 규칙으로
#   격리 스키마 이름에서 정한 1~15(cksum % 15 + 1). 둘 다 주어졌는데 다르면 멈춥니다. 검증은 Redis 키를 지우지 않습니다.
verify_redis_db=${VERIFY_REDIS_DB:-${SPRING_DATA_REDIS_DATABASE:-}}
if [[ -n ${VERIFY_REDIS_DB:-} && -n ${SPRING_DATA_REDIS_DATABASE:-} && $VERIFY_REDIS_DB != "$SPRING_DATA_REDIS_DATABASE" ]]; then
  echo "VERIFY_REDIS_DB and SPRING_DATA_REDIS_DATABASE differ; set only one" >&2
  exit 2
fi
if [[ -z $verify_redis_db ]]; then
  verify_redis_db=$(( $(printf '%s' "${VERIFY_DB_NAME:-yeogi_verify}" | cksum | cut -d' ' -f1) % 15 + 1 ))
fi
if [[ ! $verify_redis_db =~ ^([1-9]|1[0-5])$ ]]; then
  echo "VERIFY_REDIS_DB must be 1-15 (DB 0 is the development database)" >&2
  exit 2
fi
export SPRING_DATA_REDIS_DATABASE=$verify_redis_db
echo "Redis DB for verification: $SPRING_DATA_REDIS_DATABASE"
# U3: 사람이 .env에 둔 시드 계정 변수는 검증용 격리 스키마(없는 Host)에 적용되지 않게 지웁니다.
unset IDENTITY_SEED_HOST_ID IDENTITY_SEED_HOST_LOGIN_ID IDENTITY_SEED_HOST_PASSWORD IDENTITY_SEED_ADMIN_LOGIN_ID IDENTITY_SEED_ADMIN_PASSWORD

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

  # Prove both connection paths reach the same server before installing cleanup
  # traps or sending any schema-changing statements.
  cli_server="$(mysql_cli --batch --skip-column-names --execute 'SELECT @@server_uuid')"
  ./gradlew :yeogi-migration:bootJar
  migration_jar=yeogi-migration/build/libs/yeogi-migration-0.0.1-SNAPSHOT.jar
  mkdir -p build/verify
  probe_dir="$(mktemp -d build/verify/jdbc.XXXXXX)"
  trap 'rm -f "$probe_dir/mysql-connector.jar"; rmdir "$probe_dir"' EXIT
  unzip -p "$migration_jar" 'BOOT-INF/lib/mysql-connector-j-*.jar' >"$probe_dir/mysql-connector.jar"
  jdbc_server="$(
    VERIFY_JDBC_URL="$endpoint$query" \
      VERIFY_JDBC_USERNAME="${MIGRATION_DB_USERNAME:-$DB_USERNAME}" \
      VERIFY_JDBC_PASSWORD="${MIGRATION_DB_PASSWORD-$DB_PASSWORD}" \
      java --class-path "$probe_dir/mysql-connector.jar" scripts/migration/JdbcServerIdentity.java
  )"
  app_jdbc_server="$(
    VERIFY_JDBC_URL="$endpoint$query" VERIFY_JDBC_USERNAME="$DB_USERNAME" VERIFY_JDBC_PASSWORD="$DB_PASSWORD" \
      java --class-path "$probe_dir/mysql-connector.jar" scripts/migration/JdbcServerIdentity.java
  )"
  if [[ -z $cli_server || $cli_server != "$jdbc_server" || $cli_server != "$app_jdbc_server" ]]; then
    echo "MySQL CLI and JDBC reached different servers; verification stopped before changing schemas" >&2
    exit 2
  fi
  rm -f "$probe_dir/mysql-connector.jar"
  rmdir "$probe_dir"
  trap - EXIT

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
  log=build/verify/hibernate.log
  # U3: customer는 서명 키 없이 시작하지 않으므로 시험용 키를 만들어 넘깁니다(scripts/identity/dev-keys.sh).
  identity_env=()
  while IFS= read -r line; do identity_env+=("$line"); done < <(bash scripts/identity/dev-keys.sh build/verify/identity-keys)
  env "${identity_env[@]}" DB_URL="$endpoint$hibernate_schema$query" java -jar yeogi-customer/build/libs/yeogi-customer-0.0.1-SNAPSHOT.jar \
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
  echo "Fresh Flyway schema matches the existing business schema"
  # U3: V1 이후 마이그레이션이 만드는 엔티티 표는 기존 DB(V1 기준선)에 없으므로, 기준선 경로에서는 지우고 Flyway가 만들게 합니다.
  while IFS= read -r table; do
    [[ -z $table || $table == \#* ]] && continue
    mysql_cli --execute "DROP TABLE \`$hibernate_schema\`.\`$table\`;"
  done < scripts/migration/post-baseline-entity-tables.txt
  # U4: V1 표에 나중에 더한 열은 기존 DB에 없으므로, 되돌림 SQL을 기준 스키마에서만 실행합니다.
  mysql_cli "$hibernate_schema" --execute "$(cat scripts/migration/post-baseline-entity-revert.sql)"
  DB_URL="$endpoint$hibernate_schema$query" ./gradlew :yeogi-migration:bootRun
  bash scripts/migration/compare-schema.sh --all-tables "$VERIFY_DB_NAME" "$hibernate_schema"
  fresh_history="$(mysql_cli --batch --skip-column-names "$VERIFY_DB_NAME" --execute \
    "SELECT CONCAT_WS(':', version, type, success) FROM flyway_schema_history ORDER BY installed_rank")"
  existing_history="$(mysql_cli --batch --skip-column-names "$hibernate_schema" --execute \
    "SELECT CONCAT_WS(':', version, type, success) FROM flyway_schema_history ORDER BY installed_rank")"
  if [[ $fresh_history != $'1:SQL:1\n1.1:SQL:1\n2:SQL:1\n3:SQL:1\n4:SQL:1\n5:SQL:1\n6:SQL:1\n7:SQL:1' ||
        $existing_history != $'1:BASELINE:1\n1.1:SQL:1\n2:SQL:1\n3:SQL:1\n4:SQL:1\n5:SQL:1\n6:SQL:1\n7:SQL:1' ]]; then
    echo "Unexpected Flyway migration history" >&2
    exit 1
  fi
  echo "Fresh installation and existing database baseline produce equivalent schemas"
  ./gradlew test --rerun jacocoTestReport :yeogi-common:testKst --rerun
  python3 scripts/coverage/test-results-summary.py
  bash scripts/coverage/test-diff-coverage.sh
  python3 scripts/coverage/diff-coverage.py --base "${COVERAGE_BASE:-origin/feature-try-ai-dlc}" --threshold 80
)

stage_python() {
  bash scripts/verify-settlement.sh
}

stage_e2e() {
  # U9: 끝단 간 워킹 스켈레톤(Spring 트랜잭션 → 아웃박스 → Python 수집 → 원천 거래). 전용 격리 스키마만 씁니다.
  bash scripts/e2e/run-e2e.sh
}

stage_spring
stage_python
stage_e2e
