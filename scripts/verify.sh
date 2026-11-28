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
  echo "Fresh Flyway schema matches the existing business schema"
  DB_URL="$endpoint$hibernate_schema$query" ./gradlew :yeogi-migration:bootRun
  bash scripts/migration/compare-schema.sh --all-tables "$VERIFY_DB_NAME" "$hibernate_schema"
  fresh_history="$(mysql_cli --batch --skip-column-names "$VERIFY_DB_NAME" --execute \
    "SELECT CONCAT_WS(':', version, type, success) FROM flyway_schema_history ORDER BY installed_rank")"
  existing_history="$(mysql_cli --batch --skip-column-names "$hibernate_schema" --execute \
    "SELECT CONCAT_WS(':', version, type, success) FROM flyway_schema_history ORDER BY installed_rank")"
  if [[ $fresh_history != $'1:SQL:1\n1.1:SQL:1\n2:SQL:1\n3:SQL:1' ||
        $existing_history != $'1:BASELINE:1\n1.1:SQL:1\n2:SQL:1\n3:SQL:1' ]]; then
    echo "Unexpected Flyway migration history" >&2
    exit 1
  fi
  echo "Fresh installation and existing database baseline produce equivalent schemas"
  ./gradlew test --rerun jacocoTestReport :yeogi-common:testKst --rerun
  bash scripts/coverage/test-diff-coverage.sh
  python3 scripts/coverage/diff-coverage.py --base "${COVERAGE_BASE:-origin/feature-try-ai-dlc}" --threshold 80
)

stage_python() {
  bash scripts/verify-settlement.sh
}

stage_e2e() {
  echo "끝단 간 검증 단계 건너뜀"
}

stage_spring
stage_python
stage_e2e
