#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 2 || ! $1 =~ ^[A-Za-z0-9_-]+$ || ! $2 =~ ^[A-Za-z0-9_-]+$ ]]; then
  echo "Usage: compare-schema.sh SCHEMA_A SCHEMA_B" >&2
  exit 2
fi

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
source "$script_dir/mysql-cli.sh"

snapshot() {
  local schema=$1 excluded="'flyway_schema_history'"
  local table
  while IFS= read -r table; do
    [[ -z $table || $table == '#'* ]] && continue
    [[ $table =~ ^[A-Za-z0-9_]+$ ]] || return 2
    excluded+=",'$table'"
  done < "$script_dir/migration-only-tables.txt"

  mysql_cli --batch --skip-column-names --execute "
    SELECT 'TABLE', TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
      WHERE TABLE_SCHEMA='$schema' AND TABLE_TYPE='BASE TABLE' AND TABLE_NAME NOT IN ($excluded) AND LEFT(TABLE_NAME,6)<>'BATCH_'
      ORDER BY TABLE_NAME;
    SELECT 'COLUMN', TABLE_NAME, COLUMN_NAME, ORDINAL_POSITION, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, CHARACTER_SET_NAME, COLLATION_NAME
      FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME NOT IN ($excluded) AND LEFT(TABLE_NAME,6)<>'BATCH_'
      ORDER BY TABLE_NAME, ORDINAL_POSITION;
    SELECT 'INDEX', TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME, COLLATION, SUB_PART, INDEX_TYPE, IS_VISIBLE, EXPRESSION
      FROM information_schema.STATISTICS
      WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME NOT IN ($excluded) AND LEFT(TABLE_NAME,6)<>'BATCH_'
      ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
    SELECT 'KEY', TABLE_NAME, CONSTRAINT_NAME, COLUMN_NAME, ORDINAL_POSITION, POSITION_IN_UNIQUE_CONSTRAINT,
      IF(REFERENCED_TABLE_SCHEMA=TABLE_SCHEMA, '<self>', REFERENCED_TABLE_SCHEMA), REFERENCED_TABLE_NAME, REFERENCED_COLUMN_NAME
      FROM information_schema.KEY_COLUMN_USAGE
      WHERE TABLE_SCHEMA='$schema' AND TABLE_NAME NOT IN ($excluded) AND LEFT(TABLE_NAME,6)<>'BATCH_'
      ORDER BY TABLE_NAME, CONSTRAINT_NAME, ORDINAL_POSITION;
    SELECT 'FK', TABLE_NAME, CONSTRAINT_NAME, UNIQUE_CONSTRAINT_NAME, UPDATE_RULE, DELETE_RULE, REFERENCED_TABLE_NAME
      FROM information_schema.REFERENTIAL_CONSTRAINTS
      WHERE CONSTRAINT_SCHEMA='$schema' AND TABLE_NAME NOT IN ($excluded) AND LEFT(TABLE_NAME,6)<>'BATCH_'
      ORDER BY TABLE_NAME, CONSTRAINT_NAME;"
}

left="$(snapshot "$1")"
right="$(snapshot "$2")"
if [[ -z $left || -z $right ]]; then
  echo "Cannot compare empty schema metadata" >&2
  exit 1
fi
diff -u --label "$1" --label "$2" <(printf '%s\n' "$left") <(printf '%s\n' "$right")
