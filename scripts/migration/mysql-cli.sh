#!/usr/bin/env bash

mysql_cli() {
  local authority=${DB_URL#jdbc:mysql://}
  authority=${authority%%/*}
  local host=${authority%%:*}
  local port=3306
  if [[ $authority == *:* ]]; then
    port=${authority##*:}
  fi
  local username=${MIGRATION_DB_USERNAME:-${DB_USERNAME:?Set DB_USERNAME}}
  local password=${MIGRATION_DB_PASSWORD-${DB_PASSWORD-}}
  if command -v mysql >/dev/null; then
    MYSQL_PWD="$password" mysql --protocol=tcp -h "$host" -P "$port" -u "$username" "$@"
  elif [[ $host != 127.0.0.1 && $host != localhost ]]; then
    echo "Install the MySQL client to access the JDBC host $host" >&2
    return 2
  elif [[ -n ${MYSQL_CONTAINER:-} ]]; then
    MYSQL_PWD="$password" docker exec -e MYSQL_PWD "$MYSQL_CONTAINER" mysql --protocol=tcp -h 127.0.0.1 -u "$username" "$@"
  else
    MYSQL_PWD="$password" docker compose exec -T -e MYSQL_PWD mysql mysql --protocol=tcp -h 127.0.0.1 -u "$username" "$@"
  fi
}
