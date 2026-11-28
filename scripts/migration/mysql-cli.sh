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
    MYSQL_PWD="$password" mysql --no-defaults --protocol=tcp -h "$host" -P "$port" -u "$username" "$@"
  else
    if [[ $host != 127.0.0.1 && $host != localhost ]]; then
      echo "Install the MySQL client to access the JDBC host $host" >&2
      return 2
    fi
    local container=${MYSQL_CONTAINER:-} bindings binding
    if [[ -z $container ]]; then
      container=$(docker compose ps -q mysql) || return 2
    fi
    if [[ -z $container || $container == *$'\n'* ]] ||
       ! bindings=$(docker port "$container" 3306/tcp); then
      echo "Cannot resolve a single Docker MySQL container with a published port" >&2
      return 2
    fi
    while IFS= read -r binding; do
      case "$binding" in
        "127.0.0.1:$port"|"0.0.0.0:$port"|"[::]:$port"|":::$port"|"[::1]:$port")
          MYSQL_PWD="$password" docker exec -e MYSQL_PWD "$container" mysql --no-defaults --protocol=tcp -h 127.0.0.1 -P 3306 -u "$username" "$@"
          return
          ;;
      esac
    done <<< "$bindings"
    echo "Docker MySQL port does not match the JDBC endpoint $host:$port" >&2
    return 2
  fi
}
