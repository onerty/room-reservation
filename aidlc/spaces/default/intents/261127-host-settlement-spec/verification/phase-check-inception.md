# INCEPTION → CONSTRUCTION 단계 경계 점검

**판정: PASS**

## 점검 대상

| 추적 파일 | 결과 | 비고 |
|-----------|------|------|
| `inception/user-stories/traceability.json` | 해당 없음 | User Stories 단계는 이번 계획에서 건너뜀. 요구사항(FR) 기준으로 추적함 |
| `inception/domain-design/traceability.json` | PASS | 하위 FR 63개 중 OK 62개, N/A 1개(FR10.1, 횡단 관심사로 ADR-009에 연결). GAP·ORPHAN·잘못된 대상·누락 ID 0건 |
| `inception/units-generation/traceability.json` | PASS | 하위 FR 63개 모두 OK이며 단위 U1~U11에 연결됨. GAP·ORPHAN·잘못된 대상·누락 ID 0건 |

Contract Design은 요구사항 커버리지가 아니라 계약을 다루므로 이 점검에 포함하지 않습니다.

## 일관성 점검

| 항목 | 결과 |
|------|------|
| requirements의 FR·NFR ID와 traceability.json의 ID 목록이 같음 | OK |
| 컴포넌트 카탈로그의 모든 컴포넌트가 단위 하나에 속함 | OK (SettlementStatement와 PayoutRecord는 함께 U10에 속함) |
| 단위 의존 DAG에 순환이 없음 | OK |
| Bolt 순서가 단위 의존 관계를 지킴 | OK (위상 순서에서 벗어난 곳 없음) |
| Contract Design 필수 결정 2건(아웃박스 누락 방지, 초기 반영 표시)이 확정됨 | OK (contract-summary 1.1~1.4절) |

## 남은 열린 항목 (구현 단계에서 결정)

- 확정 시 미반영 사건이 있을 때 확정을 막을지 여부와, 늦게 발견된 정산 대상 거래의 반영 규칙(requirements OQ7, Functional Design)
- 격리·보류 사건과 빈틈 상태의 저장 구조(Functional Design)
- 운영 시작 월의 구체 날짜(OQ6)
- 빈틈 대기 시간과 수집 주기의 실제 값(구현 중 검증)
