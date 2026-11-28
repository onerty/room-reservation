#!/usr/bin/env bash
set -euo pipefail

python3 - "$@" <<'PY'
from pathlib import Path
import re
import sys

if len(sys.argv) < 2:
    sys.exit("Usage: check-destructive.sh migration.sql [...]")

tokens = re.compile(r"""/\*![0-9]*\s*(?P<executable>.*?)\*/|/\*.*?\*/|--(?=\s).*?$|\#.*?$|'(?:''|\\.|[^'])*'|"(?:\x22\x22|\\.|[^"])*"|\x60(?:\x60\x60|[^\x60])*\x60""", re.S | re.M)
forbidden = re.compile(
    r"(?:^\s*|(?<=\))\s*)(?:DELETE|REPLACE)\b|"
    r"\b(?:DROP\s+(?:TABLE|DATABASE|SCHEMA|INDEX|COLUMN)|TRUNCATE|"
    r"RENAME\s+TABLE|ALTER\s+TABLE\b[^;]*\b(?:DROP|RENAME|MODIFY|CHANGE))\b",
    re.I,
)
failed = False
for filename in sys.argv[1:]:
    sql = tokens.sub(lambda token: token["executable"] or " ", Path(filename).read_text())
    for statement in sql.split(";"):
        if match := forbidden.search(statement):
            print(f"{filename}: {match[0].strip()}", file=sys.stderr)
            failed = True
sys.exit(failed)
PY
