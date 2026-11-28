#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
script="$PWD/scripts/coverage/diff-coverage.py"
mkdir -p build
work=$(mktemp -d build/diff-coverage.XXXXXX)
trap 'rm -rf "$work"' EXIT
(
  cd "$work"
  git init -q
  git -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false commit -q --allow-empty -m baseline
  python3 "$script" --base HEAD

  src=module/src/main/java/example
  report=module/build/reports/jacoco/test
  mkdir -p "$src" "$report"
  printf '%s\n' 'package example;' 'class Example {' '    int value = 1;' '}' >"$src/Example.java"
  git add "$src/Example.java"
  fixture() {
    printf '<report><package name="example"><sourcefile name="Example.java"><line nr="3" ci="%s" mi="%s"/></sourcefile></package></report>\n' "$1" "$2" >"$report/jacocoTestReport.xml"
  }
  fixture 1 0
  python3 "$script" --base HEAD
  fixture 0 1
  if python3 "$script" --base HEAD; then
    echo "Uncovered fixture unexpectedly passed" >&2
    exit 1
  fi

  # An interface without executable code has no JaCoCo sourcefile entry.
  printf '%s\n' 'package example;' 'interface Port {' '    int LIMIT = 500;' '}' >"$src/Port.java"
  git add "$src/Port.java"
  fixture 1 0
  if python3 "$script" --base HEAD; then
    echo "Class missing from the build unexpectedly passed" >&2
    exit 1
  fi
  mkdir -p module/build/classes/java/main/example
  : >module/build/classes/java/main/example/Port.class
  python3 "$script" --base HEAD
)
echo "Changed-line coverage: five fixtures passed"
