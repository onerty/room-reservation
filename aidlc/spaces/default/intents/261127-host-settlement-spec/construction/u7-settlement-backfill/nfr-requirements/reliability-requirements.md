# U7 신뢰성 요구사항: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.80 | 켰는데 T가 없거나 T가 미래이면 사건 0건, 작업 FAILED입니다. 시계 차이를 감안해 절차에는 T에서 10분 이상 지난 뒤 실행하라고 적습니다 | 통합 시험, 문서 확인 | BR1.1, FD 리뷰 |
| NFR7.81 | functional-spec 4절 판정 표의 모든 줄과 사유가 겹치는 경우가 표대로입니다. 환불 합은 64비트 정수로 계산합니다(NFR2) | 순수 단위 시험 + 대표 통합 시험 | BR2, BR3, BR4.2 |
| NFR7.82 | T 경계가 정확합니다. 결제 시각 = T는 대상이 아니고, 환불 시각 = T는 합산하지 않습니다. 체크아웃이 운영 시작 월 1일이면 대상입니다. JVM이 KST여도 같습니다 | 통합 시험 | BR1.2, BR3.5, ADR-015 |
| NFR7.83 | 사건 기록 실패가 그 건만 되돌리고, 작업은 FAILED이며, 다시 실행하면 기록됩니다. 기록 뒤 롤백은 순번 빈틈 하나를 남깁니다 | 실패 주입 통합 시험(빈틈 기대값 포함) | BR5.1, BR5.2 |
| NFR7.84 | 사건 기록은 트랜잭션의 마지막 쓰기입니다. 그래서 검증·잠금 실패로는 순번 빈틈이 생기지 않습니다. 기록 자체나 커밋이 실패해 생긴 빈틈은 U9 절차(만료 빈틈의 관리자 확인)로 닫습니다 | 코드 리뷰, 실패 주입 시험(잠금 실패 시 순번 증가 없음) | 계약 1.1절, FD 리뷰 1차 |
| NFR7.85 | 결제 완료 사건이 있는 예약은 사건을 만들지 않고 건수로만 남깁니다 | 통합 시험 | BR1.2, 사람 결정 Q2 A |
| NFR7.86 | U9: EVENT 거래의 T 전 환불은 반영되고 BACKFILL·ADMIN 거래의 T 전 환불은 충돌입니다. 누적 초과 검사는 그대로입니다 | settlement-service DB 시험 | BR6.2 |
| NFR7.87 | U9 대사의 초기 반영 원천 수가 결제 완료 사건이 있는 결제를 빼고, 초기 반영 사건 수와 같습니다 | settlement-service DB 시험 + 끝단 간 시험 | BR6.1, NFR7 |
| NFR7.88 | 끝단 간: 시험용 T로 실제 배치 작업을 실행하고, 수집 뒤 대사가 일치합니다. 관리자 지정 기능으로 (a) 환불 0이면 원천 거래 1건 (b) 전액 환불이면 지급 0원 (c) T 이후 취소 건은 환불이 보류됐다가 환불 0 지정 뒤 반영되어 지급 0원이며, 확인 대기 수가 줄어듭니다. 다시 실행하고 다시 수집해도 늘지 않습니다 | `scripts/e2e/run-e2e.sh` 확장 | B7 완료 조건, Q3 A |
| NFR7.89 | 결제가 COMPLETED인 대상은 하나도 CONFIRMED가 되지 않습니다(Q3 A, U5 이전 취소는 저장되지 않아 구분할 수 없음: 갭 B1, PY2). 관리자가 지정하기 전에는 원천 거래도 정산 항목도 없어 지급되지 않습니다 | 단위·통합 시험(COMPLETED의 CONFIRMED 0건), 끝단 간 시험 | 사람 결정 Q3 A, BR3.3 |
| NFR8.25 | 기준선 키트 회귀 0건이고 기존 시험이 모두 통과합니다 | 기준선 키트, `scripts/verify.sh` | NFR8 |
