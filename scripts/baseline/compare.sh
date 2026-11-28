#!/usr/bin/env bash
# 두 결과 파일(results.tsv)을 항목 ID로 비교해 판정이 바뀐 항목을 출력합니다.
#   bash scripts/baseline/compare.sh [이전 결과] [현재 결과]
#   기본값: build/baseline/results.prev.tsv(run-scenarios.sh가 직전 결과를 옮겨 둔 파일), build/baseline/results.tsv
# 다른 브랜치나 문서의 기준선과 비교하려면 그 results.tsv 경로를 첫 인자로 줍니다.
# 종료 코드: 회귀(PASS→다른 판정)가 있으면 1, 없으면 0, 파일이 없으면 2. 이전 결과에 없던 항목은 "신규", 사라진 항목은 "삭제"로 표시하고 회귀로 세지 않습니다.
set -uo pipefail
OUT="${BASELINE_OUT:-$(cd "$(dirname "$0")/../.." && pwd)/build/baseline}"
PREV="${1:-$OUT/results.prev.tsv}"
CUR="${2:-$OUT/results.tsv}"
for f in "$PREV" "$CUR"; do
  [ -s "$f" ] || { echo "결과 파일이 없습니다: $f" >&2; exit 2; }
done
echo "이전: $PREV"
echo "현재: $CUR"
awk -F'\t' '
  FNR == 1 { next }                      # 헤더
  NR == FNR { prev[$1] = $5; feat[$1] = $3; order[++n] = $1; next }
  { cur[$1] = $5; if (!($1 in prev)) order[++n] = $1; feat[$1] = $3 }
  END {
    for (i = 1; i <= n; i++) {
      id = order[i]; p = (id in prev) ? prev[id] : "-"; c = (id in cur) ? cur[id] : "-"
      if (p == c) continue
      if (p == "-") kind = "신규"
      else if (c == "-") kind = "삭제"
      else if (p == "PASS") { kind = "회귀"; reg++ }
      else if (c == "PASS") { kind = "개선"; fixed++ }
      else kind = "변경"
      printf "[%s] %-6s %s → %s  %s\n", kind, id, p, c, feat[id]
      changed++
    }
    if (!changed) print "판정이 바뀐 항목이 없습니다."
    printf "개선(→PASS) %d건, 회귀(PASS→) %d건\n", fixed, reg
    exit (reg > 0 ? 1 : 0)
  }' "$PREV" "$CUR"
