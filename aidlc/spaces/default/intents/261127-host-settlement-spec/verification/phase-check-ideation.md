# IDEATION → INCEPTION 단계 경계 점검

## 일관성 점검: Intent → Scope → Intent Backlog

| 점검 항목 | 결과 | 비고 |
|-----------|------|------|
| intent-statement의 포함 기능이 모두 scope-document에 있음 | OK | 포함 4개 항목과 선행 보완 1개 항목이 모두 반영되어 있습니다. |
| intent-statement의 제외 기능이 모두 scope-document에 있음 | OK | 제외 4개 항목이 모두 반영되어 있고, Q2 기준에 따른 1개 항목이 추가되었습니다. |
| scope-document의 포함 기능이 모두 intent-backlog에 있음 | OK | 7개 항목이 IB-01~IB-07에 1:1로 대응합니다. |
| intent-backlog에 범위 밖 항목이 없음 | OK | 범위 밖 항목은 없습니다. |
| 의존 관계에 순환이 없음 | OK | IB-01, IB-02 → IB-03 → IB-04, IB-05, IB-06 → IB-07 순서로 순환이 없습니다. |

## 실현 가능성 근거

| 점검 항목 | 결과 | 비고 |
|-----------|------|------|
| 모든 범위 항목에 실현 가능성 근거가 있음 | Deferred | 실현 가능성 검토 단계는 사람의 결정(approval-handoff Q2)에 따라 건너뛰었습니다. 기술 대안은 Domain Design에서, 입력 데이터의 신뢰성은 Reverse Engineering에서 확인합니다. |

## 경고

- 정산 정책 여섯 가지가 미정입니다(R4). Requirements Analysis에서 확정해야 합니다.
- 선행 보완(IB-01)의 구체 항목은 코드 분석 전이라 아직 비어 있습니다.

## 결론

- IDEATION 단계의 산출물 사이에 모순은 없습니다.
- 미뤄 둔 항목은 모두 다룰 단계가 정해져 있습니다.
- 사람의 승인은 이 단계의 승인 질문에서 받습니다.
