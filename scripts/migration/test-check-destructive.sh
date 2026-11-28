#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
mkdir -p build
work=$(mktemp -d build/check-destructive.XXXXXX)
trap 'rm -f "$work/fixture.sql"; rmdir "$work"' EXIT

check() {
  local expected=$1 sql=$2 actual=0
  printf '%s\n' "$sql" >"$work/fixture.sql"
  bash scripts/migration/check-destructive.sh "$work/fixture.sql" || actual=$?
  [[ $actual == "$expected" ]]
}

check 0 'CREATE TABLE example (id INT);'
check 0 'UPDATE example SET id=id+1;'
check 1 $'DROP\nTABLE example;'
check 1 'ALTER TABLE example /* comment */ DROP COLUMN id;'
check 1 '/*!80000 TRUNCATE example */;'
check 0 $'-- DROP TABLE example;\nSELECT "DELETE FROM example";'
check 1 'DELETE LOW_PRIORITY example FROM example WHERE id = 1;'
check 1 'REPLACE LOW_PRIORITY INTO example VALUES (1);'
echo "Destructive SQL check: eight fixtures passed"
